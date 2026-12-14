package com.soundscape.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.playback.UpcomingQueue
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class QueueReorderTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val track = PlaybackTrack(UUID.randomUUID(), "Повтор", "Исполнитель")
    private val original = List(3) { QueueEntry(UUID.randomUUID(), track.id) }
    private var entries by mutableStateOf(original)
    private val edits = mutableListOf<Pair<UUID, Int>>()

    @Test fun dragPreviewsAndCommitsOnlyOnRelease() {
        show()
        val first = handle(0)
        val second = handle(1)
        val last = handle(2)
        compose.onRoot().performTouchInput {
            down(first.center)
            moveTo(second.center)
            moveTo(last.center)
        }
        compose.waitForIdle()
        assertTrue(handle(0).width < first.width)
        assertTrue(handle(0).center.y > second.center.y)
        assertTrue(handle(1).center.y < second.center.y)
        assertTrue(edits.isEmpty())
        compose.onRoot().performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(original.first().id to 2), edits)
            assertEquals(original.drop(1) + original.first(), entries)
        }
    }

    @Test fun cancellingUpwardDragRestoresRows() {
        show()
        val first = handle(0)
        val last = handle(2)
        compose.onRoot().performTouchInput {
            down(last.center)
            moveTo(first.center)
        }
        compose.waitForIdle()
        assertTrue(handle(0).center.y > first.center.y)
        compose.onRoot().performTouchInput { cancel() }
        compose.waitForIdle()
        assertEquals(first, handle(0))
        assertEquals(last, handle(2))
        assertTrue(edits.isEmpty())
    }

    private val handles get() = compose.onAllNodesWithContentDescription(
        context.getString(R.string.full_player_reorder),
    ).fetchSemanticsNodes()

    // Lifting a row changes drawing order, so follow the original node throughout the gesture.
    private val handleIds by lazy { handles.sortedBy { it.boundsInRoot.top }.map { it.id } }
    private fun handle(index: Int) = handles.single { it.id == handleIds[index] }.boundsInRoot

    private fun show() {
        val state = PlaybackState(tracks = mapOf(track.id to track))
        compose.setContent {
            SoundScapeTheme {
                UpcomingQueue(state, entries, Modifier, {}) { id, target ->
                    edits += id to target
                    entries = entries.toMutableList().apply { add(target, removeAt(indexOfFirst { it.id == id })) }
                }
            }
        }
    }
}
