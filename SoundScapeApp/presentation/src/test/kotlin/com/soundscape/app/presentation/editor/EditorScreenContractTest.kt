package com.soundscape.app.presentation.editor

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Visibility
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
class EditorScreenContractTest {
    @get:Rule val ui = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun savePolicyFollowsConnectivityVisibilityAndChanges() {
        val track = EditorTrack(UUID.randomUUID(), "Track", "Artist")
        val initial = PlaylistEditorForm(PlaylistInput("Road", Visibility.PRIVATE, emptyList())).add(track)
        val state = mutableStateOf(EditorScreenState(initial, EditorPhase.Ready, true, false, false, false, false))
        var saves = 0
        val actions = EditorActions({}, {}, {}, {}, {}, { _, _ -> }, { saves++ }, {}, {})
        ui.setContent { SoundScapeTheme { PlaylistEditorScreen(state.value, actions) {} } }
        ui.onNodeWithText(text(R.string.playlist_editor_save)).assertIsNotEnabled()
        state.value = state.value.copy(changed = true, offline = true)
        ui.onNodeWithText(text(R.string.playlist_editor_save_local)).assertIsEnabled().performClick()
        ui.runOnIdle { assertEquals(1, saves) }
        state.value = state.value.copy(offline = false, phase = EditorPhase.SaveFailed)
        ui.onNodeWithText(text(R.string.playlist_editor_retry)).performClick()
        ui.runOnIdle { assertEquals(2, saves) }
        state.value = state.value.copy(editing = false, phase = EditorPhase.Ready)
        ui.onNodeWithText(text(R.string.playlist_editor_create)).assertIsEnabled()
        listOf(Visibility.PUBLIC to R.string.playlist_editor_public_hint,
            Visibility.UNLISTED to R.string.playlist_editor_unlisted_hint,
            Visibility.PRIVATE to R.string.playlist_editor_private_hint).forEach { (visibility, hint) ->
            state.value = state.value.copy(form = initial.copy(input = initial.input.copy(visibility = visibility)))
            ui.onNodeWithText(text(hint)).performScrollTo().assertExists()
        }
    }

    @Test fun pinSignInAndRetryRemainSeparateActions() {
        val state = mutableStateOf(PinEditorScreenState(LocalContentInput.Pin(), EditorPhase.SignIn,
            false, false, false, emptyMap(), null))
        val events = mutableListOf<String>()
        val actions = PinEditorActions({}, {}, {}, {}, {}, {}, {}, {}, { events.add("retry") }, { events.add("login") })
        ui.setContent { SoundScapeTheme { PinEditorScreen(state.value, actions) { _, _ -> } } }
        ui.onNodeWithText(text(R.string.playlist_editor_sign_in_action)).performScrollTo().performClick()
        state.value = state.value.copy(phase = EditorPhase.LoadFailed)
        ui.onNodeWithText(text(R.string.pin_retry)).performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("login", "retry"), events) }
        state.value = state.value.copy(phase = EditorPhase.Ready, editable = true)
        ui.runOnIdle {
            assertEquals(false, state.value.canAttemptSave)
            assertEquals(true, state.value.copy(input = LocalContentInput.Pin(title = "Lake")).canAttemptSave)
        }
    }
}
