package com.soundscape.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.PublicProfile
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.navigation.withPreviewName
import com.soundscape.app.presentation.profile.PersonalProfileActions
import com.soundscape.app.presentation.profile.PersonalProfileScreen
import com.soundscape.app.presentation.profile.ProfileLoad
import com.soundscape.app.presentation.profile.PublicProfileScreen
import java.util.UUID
import org.junit.Rule
import org.junit.Test

class PrivateProfileDisplayTest {
    @get:Rule val compose = createComposeRule()

    @Test fun emailIsPrivateAndCustomNameTakesPrecedence() {
        val id = UUID.randomUUID()
        val user = mutableStateOf(UserProfile(id, "u_" + id.toString().replace("-", "")))
        val public = mutableStateOf(false)
        val email = "listener@example.com"
        compose.setContent {
            SoundScapeTheme {
                if (public.value) {
                    val profile = PublicProfile(user.value, emptyList(), emptyList())
                    PublicProfileScreen(ProfileLoad.Content(profile).withPreviewName(email), {}, {}) { _, _, _ -> }
                } else {
                    PersonalProfileScreen(ProfileLoad.Content(user.value),
                        PersonalProfileActions({}, {}, {}, {}, {}, {}, {}, {}), privateEmail = email)
                }
            }
        }
        compose.onNodeWithText(email).assertIsDisplayed()
        compose.runOnIdle { public.value = true }
        compose.onNodeWithText("listener").assertIsDisplayed()
        compose.onNodeWithText(user.value.displayName).assertDoesNotExist()
        compose.onNodeWithText(email, substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle {
            public.value = false
            user.value = user.value.copy(displayName = "Новое имя", bio = "Слушаю джаз")
        }
        compose.onNodeWithText("Новое имя").assertIsDisplayed()
        compose.onNodeWithText("Слушаю джаз").assertIsDisplayed()
        compose.onNodeWithText(email, substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { public.value = true }
        compose.onNodeWithText("Новое имя").assertIsDisplayed()
        compose.onNodeWithText("Слушаю джаз").assertIsDisplayed()
        compose.onNodeWithText("listener").assertDoesNotExist()
    }
}
