package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.QueueEntry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class FullPlayerStateTest {
    @Test
    fun scrubPreviewClampsToTheRecordingAndShowsRemainingTime() {
        val initial = PlayerPosition(91_900, 244_000)
        assertEquals("1:31", initial.elapsedLabel)
        assertEquals("−2:32", initial.remainingLabel)
        val middle = initial.at(0.5f)
        assertEquals(122_000L, middle.elapsedMs)
        assertEquals("−2:02", middle.remainingLabel)
        assertEquals(244_000L, initial.at(1.2f).elapsedMs)
    }

    @Test
    fun unknownDurationStaysUnknownWhenPositionIsUnavailable() {
        val initial = PlayerPosition(12_000, null)
        assertEquals(0f, initial.fraction)
        assertEquals("—:—", initial.remainingLabel)
        assertEquals(initial, initial.at(0.8f))
    }

    @Test
    fun queueUsesActiveOrderAndRetainsDuplicateTrackOccurrences() {
        val track = UUID(0, 1)
        val first = QueueEntry(UUID(0, 2), track)
        val second = QueueEntry(UUID(0, 3), track)
        val ordered = listOf(first, second)
        val state = PlaybackState(queue = PlaybackQueue(ordered, second.id, shuffleOrder = listOf(second.id, first.id)))
        assertEquals(listOf(second, first), state.activeOrder())
    }
}
