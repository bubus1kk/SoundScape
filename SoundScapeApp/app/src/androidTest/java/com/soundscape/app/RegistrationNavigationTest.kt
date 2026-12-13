package com.soundscape.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.debug.NetworkDiagnosticsActivity
import com.soundscape.app.navigation.ProfileNavigation
import com.soundscape.app.navigation.installProfileRoutes
import java.io.File
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

class RegistrationNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<NetworkDiagnosticsActivity>()

    private fun mount() {
        compose.activityRule.scenario.onActivity { activity ->
            assumeFalse(File(activity.noBackupFilesDir, "soundscape-session").exists())
            activity.setContent {
                SoundScapeTheme {
                    val controller = rememberNavController()
                    NavHost(controller, startDestination = ProfileNavigation.SignIn) {
                        installProfileRoutes(controller, null, null)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun guestCanRotateAndReturnToSignIn() {
        mount()
        fun link() = compose.onNodeWithText("Зарегистрироваться")
        link().performScrollTo().performClick()
        compose.onNodeWithTag("Email").performTextInput("rotation@example.test")
        compose.runOnIdle { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitUntil(10000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
        mount()
        compose.onNodeWithText("rotation@example.test").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Войти").performScrollTo().performClick()
        link().performScrollTo().assertIsDisplayed()
        link().performClick()
        compose.onNodeWithTag("Email").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        link().performScrollTo().assertIsDisplayed()
    }
}
