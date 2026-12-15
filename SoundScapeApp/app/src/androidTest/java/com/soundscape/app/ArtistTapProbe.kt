package com.soundscape.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.soundscape.app.presentation.media.LocalOpenTrackArtists
import com.soundscape.app.presentation.media.OpenTrackArtists
import java.util.UUID
import org.junit.Assert.assertEquals

/** Exercise actual pointer dispatch, including links inside clickable rows and pickers. */
internal class ArtistTapProbe(private val compose: ComposeContentTestRule) {
    private val requests = mutableListOf<UUID>()
    private val record: OpenTrackArtists = { id, _ -> requests += id }

    fun setContent(content: @Composable () -> Unit) = compose.setContent {
        Content(content)
    }

    @Composable
    fun Content(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalOpenTrackArtists provides record, content = content)
    }

    fun check(label: String, track: UUID, scroll: Boolean = false, prefix: Boolean = false) {
        val artist = compose.onNodeWithText(label, substring = prefix, useUnmergedTree = true)
        if (scroll) artist.performScrollTo()
        artist.performTouchInput { click(Offset(if (prefix) 8f else center.x, center.y)) }
        compose.runOnIdle {
            assertEquals(listOf(track), requests)
            requests.clear()
        }
    }
}
