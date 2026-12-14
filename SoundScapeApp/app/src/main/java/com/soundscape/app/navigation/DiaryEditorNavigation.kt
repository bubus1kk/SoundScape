package com.soundscape.app.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import java.time.LocalDate
import java.util.UUID

internal const val DIARY_EDITOR_ROUTE = "$DIARY_ROUTE/{entryId}/edit"
internal const val DIARY_ENTRY_EDITED = "diaryEntryEdited"

internal data class DiaryEditStatus(
    val busy: Boolean = false,
    val finished: Boolean = false,
    val queued: Boolean = false,
    val error: DomainError? = null,
)

internal fun diaryEditorRoute(id: UUID) = "$DIARY_ROUTE/$id/edit"

internal fun NavGraphBuilder.installDiaryEditor(controller: NavHostController) {
    composable(DIARY_EDITOR_ROUTE) { destination ->
        val id = destination.arguments?.getString("entryId")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val model: DiaryEntryViewModel = hiltViewModel()
        DiarySavedEditor(id, model, back = { controller.popBackStack() }) {
            if (controller.currentBackStackEntry == destination) {
                controller.previousBackStackEntry?.savedStateHandle?.set(DIARY_ENTRY_EDITED, true)
                controller.popBackStack()
            }
        }
    }
}

@Composable
private fun DiarySavedEditor(id: UUID?, model: DiaryEntryViewModel, back: () -> Unit, finish: () -> Unit) {
    val account by model.account.collectAsStateWithLifecycle()
    val identity by model.identity.collectAsStateWithLifecycle()
    val owner = diaryOwner(account, identity)
    val read by model.read.collectAsStateWithLifecycle()
    val offline by model.offline.collectAsStateWithLifecycle(initialValue = false)
    val operations by model.operations.collectAsStateWithLifecycle()
    val status by model.edit.collectAsStateWithLifecycle()
    key(owner, id) {
        var loaded by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(owner, id) {
            loaded = false
            model.bind(owner)
            if (owner != null && id != null) model.load(owner, id, null)
            loaded = true
        }
        BackHandler(status.busy) {}
        val entry = read?.entry?.takeIf { owner != null && model.owns(owner) && it.id == id }
        val pending = operations.any { it.accountId == owner?.account && it.identity.objectId == id }

        val available = owner != null && id != null
        DiaryEditorContent(entry, pending, loaded, status, available, back, finish) { saved, input ->
            if (owner != null) model.saveEdit(owner, saved, input, offline)
        }
    }
}

@Composable
private fun SavedDiaryFields(entry: DiaryEntry, status: DiaryEditStatus, back: () -> Unit, save: (DiaryInput) -> Unit) {
    var title by rememberSaveable(entry.revision) { mutableStateOf(entry.title) }
    var date by rememberSaveable(entry.revision) { mutableStateOf(entry.date.toString()) }
    var place by rememberSaveable(entry.revision) { mutableStateOf(entry.locationName.orEmpty()) }
    var body by rememberSaveable(entry.revision) { mutableStateOf(entry.body.orEmpty()) }
    val parsed = runCatching { LocalDate.parse(date.trim()) }.getOrNull()
    val enabled = !status.busy
    val conflict = status.error == DomainError.VersionConflict || status.error is DomainError.RevisionMismatch
    val dirty = title != entry.title || date != entry.date.toString() ||
        place != entry.locationName.orEmpty() || body != entry.body.orEmpty()
    SavedDiaryBack(enabled, dirty, back)
    DiaryEditField(title, R.string.offline_title, enabled) { title = it }
    DiaryEditField(date, R.string.offline_diary_date, enabled) { date = it }
    DiaryEditField(place, R.string.offline_diary_place, enabled) { place = it }
    DiaryEditField(body, R.string.offline_diary_body, enabled, singleLine = false) { body = it }
    if (status.error != null) Text(stringResource(if (conflict) R.string.saved_diary_editor_conflict
        else R.string.offline_action_failed))
    TextButton(onClick = {
        parsed?.let { save(entry.withEditedFields(title, it, place, body)) }
    }, enabled = enabled && !conflict && title.isNotBlank() && parsed != null) {
        Text(stringResource(R.string.offline_save))
    }
}

@Composable
private fun SavedDiaryBack(enabled: Boolean, dirty: Boolean, back: () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val requestBack = { if (enabled) { if (dirty) confirm = true else back() } }
    BackHandler(onBack = requestBack)
    TextButton(onClick = requestBack, enabled = enabled) { Text(stringResource(R.string.offline_back)) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.saved_diary_editor_leave)) },
        confirmButton = { TextButton(onClick = back) { Text(stringResource(R.string.saved_diary_editor_discard)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) {
            Text(stringResource(R.string.saved_diary_editor_continue))
        } },
    )
}

@Composable
private fun DiaryEditField(
    value: String, label: Int, enabled: Boolean, singleLine: Boolean = true, update: (String) -> Unit,
) {
    OutlinedTextField(value, update, Modifier.fillMaxWidth(), enabled = enabled, singleLine = singleLine,
        label = { Text(stringResource(label)) })
}

internal fun DiaryEntry.withEditedFields(title: String, date: LocalDate, place: String, text: String) =
    DiaryInput(title = title.trim(), date = date, trackIds = trackIds, visibility = visibility, photos = photos,
        locationName = place.trim().ifBlank { null }, coordinates = coordinates, musicPinId = musicPinId,
        body = text.ifBlank { null })

@Composable
private fun DiaryEditorContent(
    entry: DiaryEntry?, pending: Boolean, loaded: Boolean, status: DiaryEditStatus, available: Boolean,
    back: () -> Unit, finish: () -> Unit, save: (DiaryEntry, DiaryInput) -> Unit,
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val editable = canShowEditor(entry, pending, loaded)
        if (!editable || status.finished) {
            TextButton(onClick = back, enabled = !status.busy) { Text(stringResource(R.string.offline_back)) }
        }
        Text(stringResource(R.string.saved_diary_editor_title))
        when {
            !available -> Text(stringResource(R.string.saved_diary_editor_unavailable))
            status.finished && entry != null -> {
                Text(stringResource(if (status.queued) R.string.saved_diary_editor_queued
                    else R.string.saved_diary_editor_saved))
                TextButton(onClick = finish) { Text(stringResource(R.string.saved_diary_editor_done)) }
            }
            pending -> Text(stringResource(R.string.saved_diary_editor_pending))
            !loaded -> Text(stringResource(R.string.saved_diary_editor_loading))
            entry == null -> Text(stringResource(R.string.saved_diary_editor_unavailable))
            else -> SavedDiaryFields(entry, status, back) { input -> save(entry, input) }
        }
    }
}

private fun canShowEditor(entry: DiaryEntry?, pending: Boolean, loaded: Boolean) =
    entry != null && !pending && loaded
