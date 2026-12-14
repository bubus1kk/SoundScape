package com.soundscape.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.navigation.installArtistPage
import com.soundscape.app.navigation.openArtist
import com.soundscape.app.presentation.home.HomeLayout
import java.io.File
import java.util.UUID
import org.junit.Rule
import org.junit.Test

class ArtistPageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun artistHitOpensByUuidWithItsNameAndReturnsToSearch() {
        val hit = SearchHit(SearchCategory.ARTIST, UUID(0, 6), "Артист & / Ensemble?", null, null, null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val screenshot = InstrumentationRegistry.getArguments().getString("ss06Screenshot")
        val dark = screenshot == "dark"
        val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        compose.activityRule.scenario.onActivity { it.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars) }
        compose.setContent {
            SoundScapeTheme(ThemeOptions(mode = if (dark) SoundScapeMode.Dark else SoundScapeMode.Light)) {
                Box(Modifier.statusBarsPadding()) {
                    val controller = rememberNavController()
                    NavHost(controller, startDestination = "search-fixture") {
                        composable("search-fixture") { Button({ controller.openArtist(hit) }) { Text("Поиск") } }
                        installArtistPage(controller, null, HomeLayout.Portrait, SnackbarHostState()) {
                            { id ->
                                check(id == hit.id)
                                DomainResult.Success(emptyList())
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Поиск").performClick()
        compose.onNodeWithText(hit.title).assertIsDisplayed()
        compose.onNodeWithText("Популярные треки пока недоступны").assertIsDisplayed()
        compose.onNodeWithText("Популярные треки").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Воспроизвести треки исполнителя").assertIsNotEnabled()
        if (screenshot != null) {
            compose.waitForIdle()
            val dir = checkNotNull(instrumentation.targetContext.getExternalFilesDir("ui-ss06"))
            File(dir, "artist-$screenshot.png").outputStream().use { output ->
                check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output))
            }
        }
        compose.onNodeWithContentDescription("Назад").performScrollTo().performClick()
        val search = compose.onNodeWithText("Поиск")
        compose.waitUntil(5_000) { search.isDisplayed() }
        search.assertIsDisplayed()
    }
}
