package com.soundscape.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.navigation.ArtistPage
import com.soundscape.app.navigation.HistoryList
import com.soundscape.app.navigation.HistoryRow
import com.soundscape.app.navigation.HistoryState
import com.soundscape.app.playback.FullPlayerPanelTrack
import com.soundscape.app.presentation.media.LocalTrackArtwork
import com.soundscape.app.presentation.media.TrackArtworkRenderer
import java.time.Instant
import java.util.UUID
import org.junit.Rule
import org.junit.Test

class TrackArtworkScreenTest {
    @get:Rule val compose = createComposeRule()
    private val track = PlaybackTrack(UUID.randomUUID(), "Fixture", "Artist")
    private val renderer: TrackArtworkRenderer = { id, modifier, _ ->
        Box(modifier.testTag("art-$id"))
    }

    @Test fun queueUsesEntryTrackIdBeforeMetadataArrives() {
        compose.setContent {
            SoundScapeTheme(ThemeOptions()) {
                CompositionLocalProvider(LocalTrackArtwork provides renderer) {
                    FullPlayerPanelTrack(null, artworkId = track.id)
                }
            }
        }
        compose.onNodeWithTag("art-${track.id}").assertIsDisplayed()
    }

    @Test fun artistRowRequestsArtworkForItsTrack() {
        compose.setContent {
            SoundScapeTheme(ThemeOptions()) {
                CompositionLocalProvider(LocalTrackArtwork provides renderer) {
                    ArtistPage("Artist", DomainResult.Success(listOf(track)), null, {}, {})
                }
            }
        }
        compose.onNodeWithText("Fixture").assertIsDisplayed()
        compose.onNodeWithTag("art-${track.id}", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun historyKeepsTextWithoutArtwork() {
        val event = ListeningEvent(UUID.randomUUID(), track.id, Instant.now())
        val page = Page(listOf(HistoryRow(event, track, TrackAvailability.IN_APP)), false)
        val state = HistoryState(LocalAccountScope.Guest, true, DomainResult.Success(page),
            signIn = null, retained = page)
        val artists = ArtistTapProbe(compose)
        artists.setContent {
            SoundScapeTheme(ThemeOptions()) {
                CompositionLocalProvider(LocalTrackArtwork provides renderer) {
                    HistoryList(state, false, false, 0, {}, {}, {}, retry = {})
                }
            }
        }
        compose.onNodeWithText("Fixture").assertIsDisplayed()
        artists.check("Artist", track.id)
        compose.onNodeWithTag("art-${track.id}", useUnmergedTree = true).assertDoesNotExist()
    }
}
