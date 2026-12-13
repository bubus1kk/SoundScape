package com.soundscape.app.navigation

import androidx.lifecycle.SavedStateHandle
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.core.domain.usecase.validatedInput
import com.soundscape.app.presentation.editor.EditorPhase
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinEditorStateTest {
    private val owner = EditorSession(UUID(0, 1), UUID(0, 2))
    private val id = UUID(0, 3)
    private val key = UUID(0, 4)
    private val point = (GeoPoint.create(48.860614123, 2.337644567) as DomainResult.Success).value
    private val input = LocalContentInput.Pin("Evening", point, listOf(UUID(0, 5)), description = "Quiet")
    private val draft = LocalContentDraft(id, owner.scope, input, Instant.EPOCH, 4, 2, key)
    private val edit = OfflineEdit.Pin((input.validatedInput() as DomainResult.Success).value)
    private val op = SyncOperation(MutationIdentity(owner.account, id, key, 2), edit)
    private val initial = PinEditorState(owner, EditorPhase.Ready, input, draft = draft)

    @Test
    fun pendingDoesNotCompleteUntilTheSameLocalRevisionHasBeenApplied() {
        val queued = initial.delivery(draft, op)
        assertEquals(EditorPhase.Queued, queued.phase)
        assertFalse(queued.editable)
        assertFalse(queued.completed)
        assertFalse(queued.delivery(draft.copy(queuedOperation = null, syncedLocalRevision = 3), null).completed)
        val applied = queued.delivery(draft.copy(queuedOperation = null, syncedLocalRevision = 4,
            basedOnServerRevision = 3), null)
        assertTrue(applied.completed)
        assertEquals(3L, applied.draft?.basedOnServerRevision)
    }

    @Test
    fun conflictAndRejectedOperationsPreserveTheFormAndStableIdentity() {
        val conflict = op.copy(state = SyncOperationState.Conflict(DomainError.RevisionMismatch(2, 3)))
        val rejected = op.copy(state = SyncOperationState.Rejected(DomainError.Validation("photo", "unavailable")))
        val conflictState = initial.delivery(draft, conflict)
        val rejectedState = initial.delivery(draft, rejected)
        assertEquals(EditorPhase.Conflict, conflictState.phase)
        assertEquals(EditorPhase.SaveFailed, rejectedState.phase)
        assertEquals(input, rejectedState.input)
        assertEquals(op.identity, rejectedState.operation?.identity)
        assertFalse(rejectedState.completed)
    }

    @Test
    fun editorRestoreKeepsCoordinatesAndRejectsADifferentAccount() {
        val handle = SavedStateHandle(mapOf("lat" to point.latitude.toString(), "lon" to point.longitude.toString()))
        assertEquals(point, handle.initialPinInput().coordinates)
        assertTrue(handle.claimPinEditor(owner))
        assertFalse(handle.claimPinEditor(EditorSession(UUID(0, 6), UUID(0, 7))))
        assertEquals(null, SavedStateHandle(mapOf("lat" to "NaN", "lon" to "4")).initialPinInput().coordinates)
    }
}
