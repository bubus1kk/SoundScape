package com.soundscape.app.navigation

import androidx.compose.ui.geometry.Offset
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.editor.EditorPhase
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEditorStateTest {
    private val owner = EditorSession(UUID(0, 1), UUID(0, 2))
    private val id = UUID(0, 3)
    private val input = PlaylistInput("Draft", Visibility.PRIVATE, listOf(UUID(0, 4)), coverPath = "users/old.jpg")
    private val draft = LocalContentDraft(id, owner.scope, LocalContentInput.Playlist(input), Instant.EPOCH, 1, 2)

    @Test
    fun onlineSaveAndDurableOfflineQueueConfirmOnceAndFailureStaysSilent() = runTest {
        val pulses = mutableListOf<HapticEffect>()
        val haptics = HapticFeedbackController { pulses += it }
        val operation = SyncOperation(MutationIdentity(owner.account, id, UUID(0, 5)), OfflineEdit.Playlist(input))
        EditorDeliveryResult.Failed(draft).confirmSave(haptics)
        assertTrue(pulses.isEmpty())
        EditorDeliveryResult.Saved.confirmSave(haptics)
        assertEquals(listOf(HapticEffect.Success), pulses)
        EditorDeliveryResult.Queued(draft, operation).confirmSave(haptics)
        assertEquals(listOf(HapticEffect.Success, HapticEffect.Success), pulses)
    }

    @Test
    fun aLocalDraftDoesNotOverrideExplicitDenialOrNonEditableOwnership() {
        val foreign = Playlist(id, UUID(0, 10), "Foreign", Visibility.PUBLIC, emptyList(), 2)
        val editorial = foreign.copy(ownerId = owner.account, isEditorial = true)
        val results = listOf(DomainResult.Success(foreign), DomainResult.Success(editorial),
            DomainResult.Failure(DomainError.Forbidden), DomainResult.Failure(DomainError.NotFound))
        results.forEach {
            val state = editorLoaded(owner, id, it, draft)
            assertEquals(EditorPhase.Forbidden, state.phase)
            assertNull(state.draft)
            assertTrue(state.form.input.title.isEmpty())
        }
    }

    @Test
    fun temporaryFailurePreservesDraftFieldsAndOriginalRevision() {
        val state = editorLoaded(owner, id, DomainResult.Failure(DomainError.Network), draft)
        assertEquals(EditorPhase.Ready, state.phase)
        assertEquals(input, state.form.input)
        assertEquals(2L, state.revision)
    }

    @Test
    fun retryKeyIsStableAndChangesForRebaseOrDifferentCover() {
        val key = onlinePlaylistKey(owner.account, draft, input)
        assertEquals(key, onlinePlaylistKey(owner.account, draft, input))
        assertNotEquals(key, onlinePlaylistKey(owner.account, draft.copy(basedOnServerRevision = 3), input))
        assertNotEquals(key, onlinePlaylistKey(owner.account, draft, input.copy(coverPath = "users/new.jpg")))
    }

    @Test
    fun cropKeepsPreviewAndOutputInsideBitmapBounds() {
        assertEquals(EditorCropArea(500, 0, 1000), EditorCrop().area(2000, 1000))
        val moved = EditorCrop().transform(Offset(10f, -10f), 2f, 2000, 1000)
        assertEquals(EditorCropArea(0, 500, 500), moved.area(2000, 1000))
    }
}
