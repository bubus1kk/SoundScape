package com.soundscape.app.presentation.settings

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.UserSettings
import com.soundscape.app.presentation.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h920dp")
class SettingsNavigationTest {
    @get:Rule val ui = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun overviewOpensAppearanceAndCacheWithDownloads() {
        val page = mutableStateOf(SettingsPage.Overview)
        var downloads = 0
        val actions = SettingsActions({}, { page.value = it }, {}, {}, {}, {}, { downloads++ })
        ui.setContent {
            SoundScapeTheme {
                SettingsScreen(page.value, SettingsUiState(UserSettings()), actions, false)
            }
        }
        ui.onNodeWithText(text(SettingsPage.Appearance.title)).performScrollTo().performClick()
        ui.onNodeWithText(text(R.string.settings_palette)).assertExists()
        ui.runOnIdle { page.value = SettingsPage.Overview }
        ui.onNodeWithText(text(SettingsPage.Cache.title)).performScrollTo().performClick()
        ui.onNodeWithText(text(R.string.settings_cache_unavailable)).assertExists()
        ui.onNodeWithText(text(R.string.settings_downloads_row)).performScrollTo().performClick()
        ui.runOnIdle { assertEquals(1, downloads) }
    }
}
