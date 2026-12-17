package com.soundscape.app

import android.graphics.Bitmap
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.ArtistCredit
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.navigation.installArtistPage
import com.soundscape.app.navigation.openArtist
import com.soundscape.app.navigation.rememberArtistNavigation
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.media.LocalOpenTrackArtists
import com.soundscape.app.presentation.playlist.PlaylistOccurrence
import com.soundscape.app.presentation.playlist.PlaylistViewer
import com.soundscape.app.presentation.playlist.PlaylistViewerActions
import com.soundscape.app.presentation.playlist.PlaylistViewerContent
import com.soundscape.app.presentation.playlist.PlaylistViewerControls
import com.soundscape.app.presentation.playlist.PlaylistViewerState
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TrackArtistNavigationTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var controller: NavHostController
    private val artist = ArtistCredit(UUID(0, 41), "A, B")
    private val guest = ArtistCredit(UUID(0, 42), "C & D")
    private val track = UUID(0, 12)
    private val loaded = mutableListOf<UUID>()
    private val visited = mutableListOf<UUID>()
    private var plays = 0

    @Test fun eachStructuredNameOpensItsUuidWithoutPlayingTheRow() {
        show(listOf(artist, guest))
        tapCredit(0.17f)
        verifyPage(artist)
        tapCredit(0.83f)
        verifyPage(guest)
        assertEquals(emptyList<UUID>(), loaded)
        compose.onNodeWithText("Трек").performClick()
        compose.runOnIdle { assertEquals(1, plays) }
    }

    @Test fun collaboratorOpensFromPopularTracksAndBackReturnsToOriginalArtist() {
        val duet = PlaybackTrack(track, "Совместная запись", "A, B, C & D", listOf(artist, guest))
        show(listOf(artist, guest), popular = listOf(duet))
        tapCredit(0.16f)
        compose.onNodeWithText("Совместная запись").performScrollTo().assertIsDisplayed()
        if (InstrumentationRegistry.getArguments().getString("ss06Screenshot") != null) {
            val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
            val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            File(cache, "artist-credits.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        compose.onNodeWithText("A, B, C & D", useUnmergedTree = true).performScrollTo().performTouchInput {
            click(Offset(width * 0.85f, center.y))
        }
        compose.onNodeWithText(guest.name).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(artist.id, guest.id), visited) }
        compose.awaitActivityFocus()
        pressBack()
        compose.onNodeWithText(artist.name).performScrollTo().assertIsDisplayed()
        compose.awaitActivityFocus()
        pressBack()
        compose.onNodeWithTag("playlist-viewer-list").assertIsDisplayed()
        assertEquals(0, plays)
    }

    @Test fun flatLabelResolvesByTrackAndDistinguishesNamesakes() {
        val other = guest.copy(name = artist.name)
        val gate = CompletableDeferred<Unit>()
        show(result = DomainResult.Success(listOf(artist, other)), gate = gate)
        compose.runOnIdle { assertEquals(emptyList<UUID>(), loaded) }
        tapCredit()
        verifySilentLookup()
        compose.runOnIdle { gate.complete(Unit) }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Исполнители трека").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Исполнители трека").assertIsDisplayed()
        compose.onNodeWithText("2. A, B").performClick()
        verifyPage(other)
        assertEquals(listOf(track), loaded)
    }

    @Test fun singleArtistUsesCatalogNameAndSpecialCharacters() {
        val one = guest.copy(name = "A, B / C & D?")
        val gate = CompletableDeferred<Unit>()
        show(result = DomainResult.Success(listOf(one)), gate = gate)
        tapCredit()
        verifySilentLookup()
        compose.runOnIdle { gate.complete(Unit) }
        verifyPage(one)
    }

    @Test fun unavailableArtistKeepsTheOriginalPlaylist() {
        show(result = DomainResult.Success(listOf(guest.copy(id = null))))
        tapCredit()
        verifyUnavailable()
    }

    @Test fun networkFailureDoesNotOpenAnyArtist() {
        show()
        tapCredit()
        verifyUnavailable()
    }

    @Test fun leavingThePlaylistDuringLookupPreventsLateNavigation() {
        val gate = CompletableDeferred<Unit>()
        show(result = DomainResult.Success(listOf(artist)), gate = gate)
        tapCredit()
        verifySilentLookup()
        compose.runOnIdle { controller.openArtist(guest.id, guest.name) }
        compose.onNodeWithText(guest.name).assertIsDisplayed()
        compose.runOnIdle { gate.complete(Unit) }
        verifyPage(guest)
        compose.runOnIdle { assertEquals(listOf(guest.id), visited) }
    }

    private fun verifySilentLookup() {
        compose.runOnIdle { assertEquals(listOf(track), loaded) }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("Исполнители трека").assertDoesNotExist()
        compose.onNodeWithTag("playlist-viewer-list").assertIsDisplayed()
    }

    @Test fun offlineLabelNeverRequestsTheCatalog() {
        show(offline = true)
        tapCredit()
        verifyUnavailable()
        assertEquals(emptyList<UUID>(), loaded)
    }

    private fun tapCredit(fraction: Float = 0.3f) {
        compose.awaitActivityFocus()
        compose.onNodeWithTag("playlist-viewer-list").performScrollToNode(hasText("Трек"))
        compose.onNodeWithText("A, B, C & D", useUnmergedTree = true).performTouchInput {
            click(Offset(width * fraction, center.y))
        }
    }

    private fun verifyPage(credit: ArtistCredit) {
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("artist-page").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("artist-page").assertIsDisplayed()
        compose.onNodeWithText(credit.name).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(credit.id, visited.last())
            assertEquals(0, plays)
        }
        compose.awaitActivityFocus()
        pressBack()
        compose.onNodeWithTag("playlist-viewer-list").assertIsDisplayed()
    }

    private fun verifyUnavailable() {
        compose.onNodeWithText("Исполнители трека").assertDoesNotExist()
        compose.onNodeWithText("Страница исполнителя недоступна").assertIsDisplayed()
        compose.onNodeWithText("Закрыть").performClick()
        compose.onNodeWithTag("playlist-viewer-list").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(emptyList<UUID>(), visited)
            assertEquals(0, plays)
        }
    }

    private fun show(
        credits: List<ArtistCredit> = emptyList(),
        result: DomainResult<List<ArtistCredit>> = DomainResult.Failure(DomainError.Network),
        offline: Boolean = false,
        gate: CompletableDeferred<Unit>? = null,
        popular: List<PlaybackTrack> = emptyList(),
    ) {
        val occurrence = PlaylistOccurrence(0, track, "Трек", "A, B, C & D", TrackAvailability.IN_APP, credits)
        val playlist = PlaylistViewerContent(UUID(0, 2), null, "Плейлист", null, Visibility.PUBLIC,
            true, 1L, listOf(occurrence))
        val actions = PlaylistViewerActions({}, {}, {}, {}, {}, { plays++ }, {}, {}, {}, {}, {}, {}, {}, {})
        compose.setContent {
            SoundScapeTheme {
                controller = rememberNavController()
                val open = rememberArtistNavigation(controller, flowOf(offline)) {
                    { id ->
                        loaded += id
                        gate?.await()
                        result
                    }
                }
                CompositionLocalProvider(LocalOpenTrackArtists provides open) {
                    NavHost(controller, "fixture", Modifier.statusBarsPadding()) {
                        composable("fixture") {
                            PlaylistViewer(PlaylistViewerState(playlist, loading = false), HomeLayout.Portrait,
                                offline, "", PlaylistViewerControls(playback = true), emptyMap(), actions) {}
                        }
                        installArtistPage(controller, null, HomeLayout.Portrait, SnackbarHostState()) {
                            { id ->
                                visited += id
                                DomainResult.Success(if (id == artist.id) popular else emptyList())
                            }
                        }
                    }
                }
            }
        }
    }
}
