package com.soundscape.app.navigation

import androidx.lifecycle.SavedStateHandle
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SyncOutbox
import com.soundscape.app.presentation.editor.EditorPhase
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal fun SavedStateHandle.claimPinEditor(owner: EditorSession): Boolean {
    val bound = get<String>("owner")
    if (bound != null) return bound == owner.account.toString()
    set("owner", owner.account.toString())
    return true
}

internal fun ProfileSession.ownsPinEditor(owner: EditorSession) =
    accountId.value == owner.account && signInIdentity.value == owner.identity

internal fun SavedStateHandle.initialPinInput(): LocalContentInput.Pin {
    val latitude = get<String>("lat")?.toDoubleOrNull()
    val longitude = get<String>("lon")?.toDoubleOrNull()
    val point = if (latitude != null && longitude != null) validatedPickerPoint(latitude, longitude) else null
    return LocalContentInput.Pin(coordinates = point)
}

internal fun CoroutineScope.watchPinDelivery(
    owner: EditorSession, id: UUID, drafts: LocalContentDrafts, outbox: SyncOutbox,
    current: MutableStateFlow<PinEditorState>, active: () -> Boolean,
) = launch {
    combine(drafts.observe(owner.scope), outbox.observe(owner.account)) { draftsForAccount, operations ->
        val draft = draftsForAccount.firstOrNull { it.id == id }
        draft to operations.firstOrNull { it.identity.idempotencyKey == draft?.queuedOperation }
    }.collect { (draft, operation) ->
        val before = current.value
        if (active() && before.owner == owner) current.value = before.delivery(draft, operation)
    }
}

internal fun PinEditorState.delivery(draft: LocalContentDraft?, operation: SyncOperation?): PinEditorState {
    if (operation != null) {
        val phase = when (operation.state) {
            is SyncOperationState.Conflict -> EditorPhase.Conflict
            is SyncOperationState.Rejected -> EditorPhase.SaveFailed
            else -> EditorPhase.Queued
        }
        val error = when (val status = operation.state) {
            is SyncOperationState.Rejected -> status.error
            is SyncOperationState.Retryable -> status.error
            else -> null
        }
        return copy(draft = draft, operation = operation, phase = phase, error = error)
    }
    val submitted = this.operation != null || this.draft?.queuedOperation != null || phase == EditorPhase.Queued
    return if (submitted && draft?.wasSynced() == true) copy(draft = draft, operation = null, completed = true)
    else this
}
