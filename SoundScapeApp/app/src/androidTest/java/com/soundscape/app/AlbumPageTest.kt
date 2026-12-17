package com.soundscape.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.navigation.AlbumAvailability
import com.soundscape.app.navigation.AlbumPage
import com.soundscape.app.navigation.AlbumTrack
import com.soundscape.app.navigation.AlbumUi
import com.soundscape.app.navigation.AppBottomBar
import com.soundscape.app.navigation.AppDestination
import java.io.File
import java.util.UUID
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AlbumPageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val artists = ArtistTapProbe(compose)
    private val album = AlbumUi(UUID(0, 7), "Тестовый релиз", "Исполнитель", "Альбом · 2025 · 2 трека · 7 мин")

    @Test
    fun populatedAlbumKeepsTheGivenTrackOrderAndReturnsToOrigin() {
        show(album.copy(tracks = listOf(AlbumTrack("Начало", "Исполнитель", "3:18"),
            AlbumTrack("Финал", "Гость", "4:02", UUID(0, 40)))))
        capture("content")
        val albumList = compose.onNode(hasScrollToIndexAction())
        val firstTrack = compose.onNodeWithText("Начало")
        val secondTrack = compose.onNodeWithText("Финал")
        albumList.performScrollToNode(hasText("Финал"))
        firstTrack.assertIsDisplayed()
        secondTrack.assertIsDisplayed()
        artists.check("Гость", UUID(0, 40))
        assertTrue(
            "Начало должно быть выше Финала",
            firstTrack.getUnclippedBoundsInRoot().top < secondTrack.getUnclippedBoundsInRoot().top,
        )
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Тестовый каталог").assertIsDisplayed()
    }

    @Test
    fun emptyAlbumShowsUnavailableTracksAndDisabledPlayback() {
        show(album.copy(releaseMetadata = "Альбом · 2025"))
        capture("empty")
        val albumList = compose.onNode(hasScrollToIndexAction())
        albumList.performScrollToNode(hasContentDescription("Воспроизвести альбом"))
        compose.onNodeWithContentDescription("Воспроизвести альбом").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Сохранить альбом").assertIsNotEnabled()
        albumList.performScrollToNode(hasText("Композиции недоступны"))
        compose.onNodeWithText("Композиции недоступны").assertIsDisplayed()
    }

    private fun show(data: AlbumUi) {
        compose.activityRule.scenario.onActivity { it.enableEdgeToEdge() }
        val dark = InstrumentationRegistry.getArguments().getString("ss07Screenshot") == "dark"
        artists.setContent {
            SoundScapeTheme(ThemeOptions(mode = if (dark) SoundScapeMode.Dark else SoundScapeMode.Light)) {
                Box(Modifier.statusBarsPadding()) {
                    val nav = rememberNavController()
                    NavHost(nav, startDestination = "fixture") {
                        composable("fixture") {
                            Button({ nav.navigate("album/${data.id}") }) { Text("Тестовый каталог") }
                        }
                        composable("album/{id}") { entry ->
                            val album = data.takeIf { entry.arguments?.getString("id") == it.id.toString() }
                            AlbumPage(album, AlbumAvailability.Ready, { nav.popBackStack() }) {
                                AppBottomBar(AppDestination.Music.route) {}
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Тестовый каталог").performClick()
        compose.onNodeWithText(data.title).assertIsDisplayed()
    }

    private fun capture(name: String) {
        val tone = InstrumentationRegistry.getArguments().getString("ss07Screenshot") ?: return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = checkNotNull(context.getExternalFilesDir("ui-ss07"))
        File(folder, "$name-$tone.png").outputStream().use {
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
