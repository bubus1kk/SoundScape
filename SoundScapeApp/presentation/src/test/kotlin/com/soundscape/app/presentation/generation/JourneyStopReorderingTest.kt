package com.soundscape.app.presentation.generation

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.MonotonicFrameClock
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.ReorderHaptics
import java.util.UUID
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JourneyStopReorderingTest {
    private val order = List(3) { UUID(0L, it.toLong()) }
    private val scroll = ScrollState(200)
    private val pulses = mutableListOf<HapticEffect>()
    private var time = 0L
    private val drag = JourneyDragState(scroll, ReorderHaptics({ pulses += it }) { time }).apply {
        heights[order[0]] = 40
        heights[order[1]] = 80
        heights[order[2]] = 60
    }
    private val moves = mutableListOf<Pair<UUID, Int>>()

    @Test fun reorderConfirmsGrabAndOnlyDistinctTargetsOutsideTheRateLimit() = runTest {
        begin(0)
        drag.begin(order, 2, 10, 100f)
        assertEquals(listOf(HapticEffect.Light), pulses)
        time = 90L
        drag.move(order[0], 170f)
        time = 100L
        drag.move(order[0], 250f)
        time = 200L
        drag.move(order[0], 251f)
        assertEquals(listOf(HapticEffect.Light, HapticEffect.Selection), pulses)
        drag.move(order[0], 100f)
        finish(order[0], commit = false)
        drag.move(order[0], 300f)
        assertEquals(listOf(HapticEffect.Light, HapticEffect.Selection, HapticEffect.Selection), pulses)
        assertTrue(moves.isEmpty())
    }

    @Test
    fun `dragging down crosses each threshold including spacing and moves the first stop to the end`() = runTest {
        begin(0)
        drag.move(order[0], 169f)
        assertEquals(0f, drag.neighborOffset(1))
        drag.move(order[0], 170f)
        assertEquals(-50f, drag.neighborOffset(1))
        assertEquals(0f, drag.neighborOffset(2))
        drag.move(order[0], 249f)
        assertEquals(0f, drag.neighborOffset(2))
        drag.move(order[0], 250f)
        assertEquals(-50f, drag.neighborOffset(1))
        assertEquals(-50f, drag.neighborOffset(2))
        assertEquals(0f, drag.neighborOffset(0))

        finish(order[0]) { assertEquals(160f, drag.translation) }
        assertEquals(listOf(order[0] to 2), moves)
        assertIdle()
    }

    @Test
    fun `dragging up crosses each threshold and moves the last stop to the beginning`() = runTest {
        begin(2)
        drag.move(order[2], 21f)
        assertEquals(0f, drag.neighborOffset(1))
        drag.move(order[2], 20f)
        assertEquals(70f, drag.neighborOffset(1))
        assertEquals(0f, drag.neighborOffset(0))
        drag.move(order[2], -49f)
        assertEquals(0f, drag.neighborOffset(0))
        drag.move(order[2], -50f)
        assertEquals(70f, drag.neighborOffset(0))
        assertEquals(70f, drag.neighborOffset(1))

        finish(order[2]) { assertEquals(-140f, drag.translation) }
        assertEquals(listOf(order[2] to 0), moves)
        assertIdle()
    }

    @Test
    fun `releasing below the threshold keeps the original order`() = runTest {
        begin(1)
        assertEquals(0f, drag.neighborOffset(2))
        drag.move(order[1], 179f)
        assertEquals(0f, drag.neighborOffset(2))
        finish(order[1])
        assertTrue(moves.isEmpty())
        assertIdle()
    }

    @Test
    fun `cancelling after a reorder preview restores the original order`() = runTest {
        begin(1)
        drag.move(order[1], 185f)
        assertEquals(-90f, drag.neighborOffset(2))

        finish(order[1], commit = false)
        assertTrue(moves.isEmpty())
        assertIdle()
    }

    @Test
    fun `an active gesture rejects a second grab and events for other stops`() = runTest {
        begin(0)
        drag.begin(order, 2, 0, 900f)
        drag.move(order[2], 1000f)
        finish(order[2])

        assertTrue(drag.active)
        assertTrue(drag.holding)
        assertEquals(order[0], drag.draggedId)
        assertEquals(0f, drag.translation)
        assertTrue(moves.isEmpty())

        drag.reset()
        assertIdle()
        begin(2)
        assertEquals(order[2], drag.draggedId)
    }

    @Test
    fun `a gesture waits until all stops have been measured`() {
        drag.heights.remove(order[1])
        begin(0)
        assertIdle()

        drag.heights[order[1]] = 80
        begin(0)
        assertEquals(order[0], drag.draggedId)
    }

    @Test
    fun `scrolling changes the dragged position even while the finger stays still`() {
        begin(0)
        drag.move(order[0], 155f)
        scroll.dispatchRawDelta(15f)
        assertEquals(70f, drag.translation)
        assertEquals(-50f, drag.neighborOffset(1))

        scroll.dispatchRawDelta(-1f)
        assertEquals(69f, drag.translation)
        assertEquals(0f, drag.neighborOffset(1))
    }

    @Test
    fun `edge scrolling respects the viewport position and scales up to the maximum step`() {
        drag.viewportTop = 100f
        drag.viewportHeight = 200
        drag.scrollAtEdge(edge = 40f, distance = 20f)
        assertEquals(200, scroll.value)

        begin(1)
        drag.move(order[1], 200f)
        drag.scrollAtEdge(edge = 40f, distance = 20f)
        assertEquals(200, scroll.value)

        drag.move(order[1], 120f)
        drag.scrollAtEdge(edge = 40f, distance = 20f)
        assertEquals(190, scroll.value)

        drag.move(order[1], 280f)
        drag.scrollAtEdge(edge = 40f, distance = 20f)
        assertEquals(200, scroll.value)

        drag.move(order[1], 330f)
        drag.scrollAtEdge(edge = 40f, distance = 20f)
        assertEquals(220, scroll.value)

        drag.viewportHeight = 0
        drag.scrollAtEdge(edge = 40f, distance = 20f)
        assertEquals(220, scroll.value)
    }

    private fun begin(index: Int) = drag.begin(order, index, gap = 10, y = 100f)

    private suspend fun finish(id: UUID, commit: Boolean = true, onMove: () -> Unit = {}) {
        withContext(TestFrameClock()) {
            drag.finish(id, commit) { movedId, destination ->
                assertTrue(drag.active)
                assertFalse(drag.holding)
                onMove()
                moves += movedId to destination
            }
        }
    }

    private fun assertIdle() {
        assertFalse(drag.active)
        assertFalse(drag.holding)
        assertNull(drag.draggedId)
        assertEquals(0f, drag.translation)
        assertEquals(0f, drag.neighborOffset(1))
    }

    private class TestFrameClock : MonotonicFrameClock {
        private var frameTime = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            frameTime += 16_000_000L
            return onFrame(frameTime)
        }
    }
}
