package com.soundscape.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistItem
import com.soundscape.app.core.domain.model.ProfileMaterial
import com.soundscape.app.core.domain.model.PublicProfile
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.navigation.AppDestination
import com.soundscape.app.navigation.PLAYLIST_VIEWER_ROUTE
import com.soundscape.app.navigation.ProfileNavigation
import com.soundscape.app.navigation.currentHomeLayout
import com.soundscape.app.navigation.openProfileRoute
import com.soundscape.app.presentation.playlist.PlaylistViewer
import com.soundscape.app.presentation.playlist.PlaylistViewerActions
import com.soundscape.app.presentation.playlist.PlaylistViewerContent
import com.soundscape.app.presentation.playlist.PlaylistViewerControls
import com.soundscape.app.presentation.playlist.PlaylistViewerState
import com.soundscape.app.presentation.profile.ProfileLoad
import com.soundscape.app.presentation.profile.PublicProfileScreen
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PublicPlaylistNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun guestCanOpenLastPlaylistAndReturnToSameProfilePosition() {
        val user = UserProfile(UUID.randomUUID(), "Автор")
        val rows = List(25) { ProfileMaterial(UUID.randomUUID(), "Подборка $it", 1) }
        val profile = PublicProfile(user, rows, emptyList())
        val selected = rows.last()
        val track = Track(UUID.randomUUID(), "Тестовый трек", "Группа", 90.seconds, TrackAvailability.IN_APP)
        val playlist = Playlist(selected.id, user.id, "Ночной город", Visibility.PUBLIC, listOf(PlaylistItem(track)), 1)
        compose.setContent {
            SoundScapeTheme {
                val controller = rememberNavController()
                NavHost(controller, startDestination = ProfileNavigation.public(user.id)) {
                    composable(ProfileNavigation.Public) {
                        PublicProfileScreen(ProfileLoad.Content(profile), {}, {}) { owner, id, isPlaylist ->
                            controller.openProfileRoute(ProfileNavigation.material(owner, id, isPlaylist))
                        }
                    }
                    composable(PLAYLIST_VIEWER_ROUTE, arguments = listOf(
                        navArgument("shareRequestId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    )) { entry ->
                        assertEquals(selected.id.toString(), entry.arguments?.getString("playlistId"))
                        assertEquals(AppDestination.Library.route, entry.arguments?.getString("origin"))
                        val content = PlaylistViewerContent(playlist, user.displayName)
                        PlaylistViewer(PlaylistViewerState(content, loading = false), currentHomeLayout(),
                            false, "", PlaylistViewerControls(playback = true), emptyMap(),
                            PlaylistViewerActions({ controller.popBackStack() }, {}, {}, { error("Autoplay") },
                                {}, {}, {}, {}, {}, {}, {}, {}, {}, {})) {}
                    }
                }
            }
        }
        capture("ss22")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(selected.title))
        compose.onNodeWithText(selected.title).performClick()
        compose.onNodeWithText(playlist.title).assertIsDisplayed()
        capture("ss03")
        compose.onNodeWithContentDescription("Редактировать").assertDoesNotExist()
        compose.onNodeWithContentDescription("Действия с плейлистом").performScrollTo().performClick()
        compose.onNodeWithText("Редактировать").assertDoesNotExist()
        compose.onNodeWithText("Удалить").assertDoesNotExist()
        compose.onNodeWithText("Создать копию").assertIsDisplayed().performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText(selected.title).assertIsDisplayed()
        compose.onNodeWithText("Профиль пользователя").assertIsDisplayed()
    }

    private fun capture(name: String) {
        val label = InstrumentationRegistry.getArguments().getString("profileCapture") ?: return
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val directory = checkNotNull(compose.activity.getExternalFilesDir("ui-ss22"))
        directory.resolve("$name-$label.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
