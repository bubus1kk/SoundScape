package com.soundscape.app.navigation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import com.soundscape.app.core.domain.model.DiaryDraftInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
    val local: Boolean = false,
    val error: DomainError? = null,
)

internal fun diaryEditorRoute(id: UUID) = "$DIARY_ROUTE/$id/edit"

internal fun NavGraphBuilder.installDiaryEditor(controller: NavHostController, loader: coil3.ImageLoader?) {
    composable(DIARY_EDITOR_ROUTE) { destination ->
        val id = destination.arguments?.getString("entryId")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val model: DiaryEntryViewModel = hiltViewModel()
        val finish: () -> Unit = {
            if (controller.currentBackStackEntry == destination) {
                controller.finishDiaryEdit(model.edit.value.local)
            }
        }
        DiarySavedEditor(id, model, loader, back = { controller.popBackStack() }, finish = finish)
    }
}

internal fun NavHostController.finishDiaryEdit(local: Boolean) {
    // SS17 displays the server version. A local edit is reopened from the draft card in SS16.
    if (local && popBackStack(DIARY_ROUTE, false)) return
    val previous = previousBackStackEntry
    if (!local && previous?.destination?.route == "$DIARY_ROUTE/{entryId}") {
        previous.savedStateHandle[DIARY_ENTRY_EDITED] = true
    }
    popBackStack()
}

@Composable
private fun DiarySavedEditor(
    id: UUID?, model: DiaryEntryViewModel, loader: coil3.ImageLoader?, back: () -> Unit, finish: () -> Unit,
) {
    val account by model.account.collectAsStateWithLifecycle()
    val identity by model.identity.collectAsStateWithLifecycle()
    val owner = diaryOwner(account, identity)
    val read by model.read.collectAsStateWithLifecycle()
    val offline by model.offline.collectAsStateWithLifecycle(initialValue = true)
    val status by model.edit.collectAsStateWithLifecycle()
    key(owner, id) {
        var loaded by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(owner, id) {
            loaded = false
            model.bind(owner)
            if (owner != null && id != null) model.loadEditor(owner, id)
            loaded = true
        }
        BackHandler(status.busy) {}
        BackHandler(status.finished, onBack = finish)
        val entry = read?.entry?.takeIf { owner != null && model.owns(owner) && it.id == id }

        when {
            owner == null || id == null -> DiaryEditorMessage(R.string.saved_diary_editor_unavailable, back)
            status.finished -> LaunchedEffect(Unit) { finish() }
            !loaded -> DiaryEditorMessage(R.string.saved_diary_editor_loading, back)
            entry == null -> DiaryEditorMessage(R.string.saved_diary_editor_unavailable, back)
            else -> key(entry.revision) {
                SavedForm(entry, owner, model, loader, back, offline, status)
            }
        }
    }
}

@Composable
private fun SavedForm(
    entry: DiaryEntry, owner: DiaryOwner, model: DiaryEntryViewModel, loader: coil3.ImageLoader?,
    back: () -> Unit, offline: Boolean, status: DiaryEditStatus,
) {
    val form = rememberDiaryForm(DiaryDraftInput(title = entry.title, eventDate = entry.date,
        locationName = entry.locationName, coordinates = entry.coordinates, body = entry.body.orEmpty(),
        trackIds = entry.trackIds, musicPinId = entry.musicPinId, visibility = entry.visibility))
    val conflict = status.error == DomainError.VersionConflict ||
        status.error is DomainError.RevisionMismatch
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) model.attachPhoto(owner, entry, form.editInput(entry), uri)
    }
    val actions = DiaryFormActions(back, save = { local ->
        model.saveEdit(owner, entry, form.editInput(entry), local)
    }, addPhoto = { picker.launch("image/*") })
    LaunchedEffect(entry.photos) { form.updatePhotos(entry.photos.map { it.value }) }
    DiaryForm(form, actions, DiaryFormStatus(status.busy, offline, status.error != null, true, conflict),
        entry.photos.size) { index ->
        val ref = entry.photos[index].value
        val prefix = "local-edit/${owner.account}/${entry.id}/"
        key(ref) {
            if (ref.startsWith(prefix)) {
                DiaryThumbnail(UUID.fromString(ref.removePrefix(prefix)), model.files)
            } else {
                EntryPhoto(loader, index, Modifier.fillMaxSize(), false, { model.owns(owner) }) {
                    model.photos(owner, entry.id)
                }
            }
        }
    }
}

internal fun DiaryFormState.editInput(entry: DiaryEntry) =
    entry.withEditedFields(title, date ?: entry.date, place, body).copy(
        coordinates = point, trackIds = tracks, musicPinId = pin, visibility = visibility,
        photos = entry.photos.filterIndexed { index, _ -> index !in removed },
    )

internal fun DiaryEntry.withEditedFields(title: String, date: LocalDate, place: String, text: String) =
    DiaryInput(title = title.trim(), date = date, trackIds = trackIds, visibility = visibility, photos = photos,
        locationName = place.trim().ifBlank { null }, coordinates = coordinates, musicPinId = musicPinId,
        body = text.ifBlank { null })
