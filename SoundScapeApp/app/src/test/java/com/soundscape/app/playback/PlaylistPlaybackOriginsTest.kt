package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.QueueEntry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistPlaybackOriginsTest {
    @Test
    fun onlyOccurrencesOfCurrentSourceAndSessionExposeItsPlaylist() {
        val store = PlaylistPlaybackOrigins()
        val playlist = UUID.randomUUID()
        val identity = UUID.randomUUID()
        val track = UUID.randomUUID()
        val first = QueueEntry(UUID.randomUUID(), track)
        val second = QueueEntry(UUID.randomUUID(), track)
        val unrelated = QueueEntry(UUID.randomUUID(), track)

        store.record(playlist, "Source playlist", listOf(first, second), identity)
        val source = checkNotNull(store.source.value)
        assertEquals(playlist, source.forOccurrence(first.id, identity)?.id)
        assertEquals("Source playlist", source.forOccurrence(second.id, identity)?.title)
        assertNull(source.forOccurrence(unrelated.id, identity))
        assertNull(source.forOccurrence(null, identity))
        assertNull(source.forOccurrence(first.id, UUID.randomUUID()))
    }

    @Test
    fun replacingSourceDoesNotKeepPreviousPlaylistLink() {
        val store = PlaylistPlaybackOrigins()
        val old = QueueEntry(UUID.randomUUID(), UUID.randomUUID())
        val next = QueueEntry(UUID.randomUUID(), old.trackId)
        val newId = UUID.randomUUID()

        store.record(UUID.randomUUID(), "Old", listOf(old), null)
        store.record(newId, "New", listOf(next), null)
        val source = checkNotNull(store.source.value)
        assertNull(source.forOccurrence(old.id, null))
        assertEquals(newId, source.forOccurrence(next.id, null)?.id)
    }
}
