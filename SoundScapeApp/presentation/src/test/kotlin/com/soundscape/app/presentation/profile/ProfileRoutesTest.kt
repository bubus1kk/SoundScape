package com.soundscape.app.presentation.profile

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.presentation.R
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h920dp")
class ProfileRoutesTest {
    @get:Rule val ui = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun existingAvatarCanBeRemovedAndBioIsVisible() {
        val profile = UserProfile(UUID.randomUUID(), "Listener", "Jazz", hasAvatar = true)
        val state = ProfileEditorState(profile, ProfileDraft("Listener", "Jazz"), offline = false)
        var removals = 0
        val actions = ProfileEditorActions({}, {}, {}, {}, {}, {}, { removals++ }, {})
        ui.setContent { SoundScapeTheme { ProfileEditorScreen(ProfileLoad.Content(profile), state, actions) } }
        ui.onNodeWithText("Jazz").assertExists()
        ui.onNodeWithText(text(R.string.profile_change_avatar)).performScrollTo().performClick()
        ui.onNodeWithText(text(R.string.profile_remove_photo)).performClick()
        ui.runOnIdle { assertEquals(1, removals) }
    }

    @Test fun journeysOpenFromProfile() {
        var section: ProfileSection? = null
        val profile = UserProfile(UUID.randomUUID(), "Listener")
        val actions = PersonalProfileActions({}, {}, {}, {}, { section = it }, {}, {}, {})
        ui.setContent { SoundScapeTheme { PersonalProfileScreen(ProfileLoad.Content(profile), actions) } }
        ui.onNodeWithText(text(R.string.profile_journeys)).performScrollTo().performClick()
        ui.runOnIdle { assertEquals(ProfileSection.Journeys, section) }
    }

    @Test fun offlineProfileEditingWarnsBeforeDiscarding() {
        val profile = UserProfile(UUID.randomUUID(), "Listener")
        val draft = ProfileEditorState(profile, ProfileDraft("Changed", ""), offline = true)
        var exits = 0
        val actions = ProfileEditorActions({ exits++ }, {}, {}, {}, {}, {}, {}, {})
        ui.setContent { SoundScapeTheme { ProfileEditorScreen(ProfileLoad.Content(profile), draft, actions) } }
        ui.onNodeWithText(text(R.string.profile_offline)).assertExists()
        ui.runOnIdle { assertEquals(0, exits) }
    }

    @Test fun signInFailuresShowTheCorrespondingRecoveryAdvice() {
        val state = mutableStateOf(SignInState())
        val actions = SignInActions({}, {}, {}, {}, {}, {}, {}, {})
        ui.setContent { SoundScapeTheme { ProfileSignInScreen(state.value, actions) } }
        listOf(SignInPhase.InvalidCredentials to R.string.ss24_invalid,
            SignInPhase.EmailNotConfirmed to R.string.ss24_unconfirmed_body,
            SignInPhase.Offline to R.string.ss24_offline_body,
            SignInPhase.TimedOut to R.string.ss24_timeout,
            SignInPhase.Expired to R.string.ss24_expired,
            SignInPhase.Revoked to R.string.ss24_revoked,
            SignInPhase.RateLimited to R.string.ss24_limit,
            SignInPhase.ProfileUnavailable to R.string.ss24_profile,
            SignInPhase.Failed to R.string.ss24_failed).forEach { (phase, message) ->
            state.value = SignInState(phase = phase)
            ui.onNodeWithText(text(message)).assertExists()
        }
    }
}
