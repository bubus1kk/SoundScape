package com.soundscape.app.presentation.playlist

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h920dp")
class PlaylistViewerLayoutTest {
    @get:Rule val ui = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun filteringKeepsOriginalTrackPositionsInEachLayout() {
        val first = Track(UUID.randomUUID(), "First", "Artist", 60.seconds, TrackAvailability.EXTERNAL_ONLY)
        val second = first.copy(id = UUID.randomUUID(), title = "Second", availability = TrackAvailability.IN_APP)
        val rows = listOf(PlaylistOccurrence(0, first), PlaylistOccurrence(1, second))
        val content = PlaylistViewerContent(UUID.randomUUID(), UUID.randomUUID(), "List", "Songs",
            Visibility.PUBLIC, false, 1, rows)
        val layout = mutableStateOf(HomeLayout.Portrait)
        val query = mutableStateOf("")
        val played = mutableListOf<PlaylistOccurrence>()
        val actions = PlaylistViewerActions({}, {}, { query.value = it }, {}, {}, { played.add(it) },
            { error("Unexpected external link") }, {}, {}, {}, {}, {}, {}, {})
        ui.setContent {
            SoundScapeTheme {
                PlaylistViewer(PlaylistViewerState(content, false), layout.value, false, query.value,
                    PlaylistViewerControls(playback = true), emptyMap(), actions) {}
            }
        }
        ui.onNodeWithText(first.title).performScrollTo().assertExists()
        query.value = "Sec"
        HomeLayout.entries.forEach {
            layout.value = it
            ui.onNodeWithText(first.title).assertDoesNotExist()
            ui.onNodeWithText(second.title).performScrollTo().performClick()
        }
        ui.runOnIdle { assertEquals(HomeLayout.entries.map { rows.last() }, played) }
    }
}
