package com.soundscape.app.presentation.editor

import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Visibility
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEditorFormTest {
    private val a = EditorTrack(UUID(0, 1), "First", "Artist")
    private val b = EditorTrack(UUID(0, 2), "Second", "Other")

    @Test
    fun serverDuplicatesRemainSeparateDuringMoveAndRemoval() {
        val original = PlaylistEditorForm(PlaylistInput("Playlist", Visibility.PRIVATE, listOf(a.id, b.id, a.id)))
        assertEquals(listOf(a.id, a.id, b.id), original.move(2, 1).input.trackIds)
        assertEquals(listOf(b.id, a.id), original.remove(0).input.trackIds)
        assertEquals(original, original.add(a))
    }

    @Test
    fun validationRequiresNameAndTracksAndRejectsAnOversizedDescription() {
        val empty = PlaylistEditorForm()
        val named = empty.copy(input = empty.input.copy(title = "Playlist", visibility = Visibility.UNLISTED))
        assertFalse(empty.add(a).valid)
        assertFalse(named.valid)
        assertTrue(named.add(a).valid)
        assertFalse(named.add(a).let { it.copy(input = it.input.copy(description = "x".repeat(2001))) }.valid)
    }
}
