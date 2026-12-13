package com.soundscape.app.navigation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.ConflictChoice
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.SyncOperationState
import java.util.UUID

/** Minimal editor and sync controls in the existing Settings navigation. */
@Composable
internal fun OfflineDataRoute(back: () -> Unit, diary: () -> Unit, offline: Boolean, pin: (UUID) -> Unit = {}) {
    val model: OfflineDataViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val loaded by model.state.collectAsStateWithLifecycle()
    val failed by model.error.collectAsStateWithLifecycle()
    val comparison by model.comparison.collectAsStateWithLifecycle()
    val scope = account.localScope()
    val state = loaded?.takeIf { it.scope == scope }

    LazyColumn(Modifier.padding(16.dp).testTag("offline-drafts-list"),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OfflineAction(R.string.offline_back, onClick = back)
            Text(stringResource(R.string.offline_drafts))
            if (offline) Text(stringResource(R.string.offline_network_unavailable))
            OfflineAction(R.string.offline_diary, onClick = diary)
        }
        if (failed == scope) item { Text(stringResource(R.string.offline_action_failed)) }
        if (state != null) {
            item {
                DraftKind.entries.forEach { kind ->
                    OfflineAction(kind.label) { model.create(scope, kind) }
                }
            }
            items(state.drafts, key = { "draft/${it.id}" }) { draft ->
                if (draft.input is LocalContentInput.Pin && scope is LocalAccountScope.Account) {
                    OfflineAction(com.soundscape.app.presentation.R.string.pin_open_draft) { pin(draft.id) }
                }
                DraftEditor(draft, model)
            }
            if (scope is LocalAccountScope.Account) item {
                OfflineAction(R.string.offline_sync_now) { model.sync(scope) }
                OfflineAction(R.string.offline_attachment_cleanup) { model.cleanup(scope) }
            }
            items(state.operations, key = { "sync/${it.identity.idempotencyKey}" }) { operation ->
                val opened = comparison?.takeIf { it.operation.identity == operation.identity }
                OperationRow(operation, opened, model)
            }
        }
    }
}

@Composable
private fun DraftEditor(draft: LocalContentDraft, model: OfflineDataViewModel) {
    val editable = draft.queuedOperation == null
    var title by rememberSaveable(draft.scope.toString(), draft.id.toString(), draft.revision) {
        mutableStateOf(draft.input.title())
    }
    var fields by rememberSaveable(draft.scope.toString(), draft.id.toString(), draft.revision) {
        mutableStateOf(draft.input.fieldText())
    }
    var invalid by rememberSaveable(draft.id.toString(), draft.revision) { mutableStateOf(false) }
    val testTag = "offline-draft-${draft.id}"
    OutlinedTextField(title, { title = it }, modifier = Modifier.testTag("$testTag-title"),
        enabled = editable, label = { Text(stringResource(R.string.offline_title)) })
    OutlinedTextField(fields, { fields = it }, modifier = Modifier.testTag("$testTag-fields"),
        enabled = editable, label = { Text(stringResource(draft.input.fieldLabel())) })
    if (invalid) Text(stringResource(R.string.offline_invalid_fields))
    Row {
        OfflineAction(R.string.offline_save, editable, Modifier.testTag("$testTag-save")) {
            val next = runCatching { draft.input.edited(title, fields) }.getOrNull()
            invalid = next == null
            next?.let { model.save(draft, it) }
        }
        if (draft.queuedOperation == null) {
            OfflineAction(R.string.offline_delete) { model.delete(draft) }
            if (draft.scope is LocalAccountScope.Account) {
                OfflineAction(R.string.offline_queue, enabled = title == draft.input.title() &&
                    fields == draft.input.fieldText()) { model.submit(draft) }
            }
        }
    }
    if (draft.input is LocalContentInput.Pin) PinDraftPhotoActions(draft, model, editable)
    if (draft.queuedOperation == null && draft.syncedLocalRevision == draft.revision) {
        Text(stringResource(R.string.offline_synced))
    }
}

@Composable
private fun PinDraftPhotoActions(draft: LocalContentDraft, model: OfflineDataViewModel, editable: Boolean) {
    val pin = draft.input as LocalContentInput.Pin
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { model.attach(draft, it) }
    }
    OfflineAction(R.string.offline_diary_photo, enabled = editable) { picker.launch("image/*") }
    pin.photos.forEachIndexed { index, _ ->
        TextButton(onClick = { model.removePhoto(draft, index) }, enabled = editable) {
            Text(stringResource(R.string.offline_diary_remove_photo, index + 1))
        }
    }
}

@Composable
private fun OperationRow(operation: SyncOperation, opened: DisplayedConflict?, model: OfflineDataViewModel) {
    Text(operation.identity.objectId.toString())
    Text(stringResource(operation.state.label()))
    val conflict = operation.state as? SyncOperationState.Conflict ?: return
    OfflineAction(R.string.offline_compare) { model.compare(operation) }
    val remoteRevision = conflict.conflict.actual
    if (opened != null && remoteRevision != null) {
        Text(stringResource(R.string.offline_local_version, operation.identity.expectedRevision?.toString().orEmpty()))
        Text(operation.edit.toString())
        Text(stringResource(R.string.offline_server_version, remoteRevision.toString()))
        Text(opened.remote)
        OfflineAction(R.string.offline_keep_server) { model.resolve(operation, ConflictChoice.KeepRemote) }
        OfflineAction(R.string.offline_keep_local) {
            model.resolve(operation, ConflictChoice.KeepLocal(UUID.randomUUID(), remoteRevision))
        }
    }
}

@Composable
internal fun OfflineAction(
    @StringRes title: Int, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier) { Text(stringResource(title)) }
}

private val DraftKind.label get() = when (this) {
    DraftKind.PLAYLIST -> R.string.offline_draft_playlist
    DraftKind.PIN -> R.string.offline_draft_pin
    DraftKind.JOURNEY -> R.string.offline_draft_journey
}

private fun SyncOperationState.label() = when (this) {
    SyncOperationState.Pending -> R.string.offline_pending
    SyncOperationState.Running -> R.string.offline_syncing
    is SyncOperationState.Retryable -> R.string.offline_retry
    is SyncOperationState.Rejected -> R.string.offline_rejected
    is SyncOperationState.Conflict -> R.string.offline_conflict
}

private fun LocalContentInput.title() = when (this) {
    is LocalContentInput.Playlist -> input.title
    is LocalContentInput.Pin -> title
    is LocalContentInput.Journey -> input.title
}

private fun LocalContentInput.fieldLabel() = when (this) {
    is LocalContentInput.Playlist -> R.string.offline_tracks
    is LocalContentInput.Pin -> R.string.offline_coordinates
    is LocalContentInput.Journey -> R.string.offline_stops
}

private fun LocalContentInput.fieldText() = when (this) {
    is LocalContentInput.Playlist -> input.trackIds.joinToString(", ")
    is LocalContentInput.Pin -> coordinates?.let { "${it.latitude}, ${it.longitude}" }.orEmpty()
    is LocalContentInput.Journey -> input.stops.joinToString(", ") { "${it.kind}:${it.id}" }
}

private fun LocalContentInput.edited(title: String, fields: String): LocalContentInput {
    val parts = fields.takeIf { it.isNotBlank() }?.split(',')?.map(String::trim).orEmpty()
    return when (this) {
        is LocalContentInput.Playlist -> copy(input = input.copy(title = title, trackIds = parts.map(UUID::fromString)))
        is LocalContentInput.Pin -> copy(title = title, coordinates = parts.takeIf { it.isNotEmpty() }?.let {
            require(it.size == 2)
            (GeoPoint.create(it[0].toDouble(), it[1].toDouble()) as DomainResult.Success).value
        })
        is LocalContentInput.Journey -> copy(input = input.copy(title = title, stops = parts.map {
            val stop = it.split(':', limit = 2)
            JourneyStop(UUID.fromString(stop[1]), JourneyStopKind.valueOf(stop[0]))
        }))
    }
}
