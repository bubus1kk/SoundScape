package com.soundscape.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R as PresentationR
import com.soundscape.app.presentation.editor.EditorPhase
import com.soundscape.app.presentation.editor.EditorTrack
import com.soundscape.app.presentation.editor.PinEditorActions
import com.soundscape.app.presentation.editor.PinEditorScreen
import com.soundscape.app.presentation.editor.PinEditorScreenState
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PinEditorScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val point = (GeoPoint.create(48.860614123, 2.337644567) as DomainResult.Success).value
    private val track = EditorTrack(UUID(0, 1), "Synthetic catalog track", "Synthetic artist")

    @Test
    fun rendersCreateAndEditAndPreservesInputAcrossCoordinateChange() {
        val input = mutableStateOf(LocalContentInput.Pin(coordinates = point))
        val editing = mutableStateOf(false)
        val dark = mutableStateOf(false)
        val phase = mutableStateOf(EditorPhase.Ready)
        var saved = false
        val artists = ArtistTapProbe(compose)
        artists.setContent {
            SoundScapeTheme(ThemeOptions(mode = if (dark.value) SoundScapeMode.Dark else SoundScapeMode.Light)) {
                PinEditorScreen(
                    PinEditorScreenState(input.value, phase.value, editing.value, phase.value == EditorPhase.Ready,
                        false, mapOf(track.id to track), null),
                    PinEditorActions({}, { change -> input.value = change(input.value) }, {
                        input.value = input.value.copy(
                            coordinates = (GeoPoint.create(-20.444445555, 179.999999999) as DomainResult.Success).value,
                        )
                    }, {}, {}, {}, {}, { saved = true }, {}, {}),
                ) { _, _ -> }
            }
        }
        compose.onNodeWithText(label(PresentationR.string.pin_new)).assertIsDisplayed()
        compose.onNodeWithText(label(PresentationR.string.pin_save)).assertIsNotEnabled()
        capture("ss12-create-light.png")
        compose.onNodeWithContentDescription(label(PresentationR.string.pin_title))
            .performTextReplacement("Evening walk")
        compose.onNodeWithText(label(PresentationR.string.pin_change)).performClick()
        compose.runOnIdle {
            assertEquals("Evening walk", input.value.title)
            assertEquals(179.999999999, checkNotNull(input.value.coordinates).longitude, 0.0)
            input.value = input.value.copy(trackIds = listOf(track.id), visibility = Visibility.UNLISTED,
                photos = List(5) { MediaReference("photo-$it") })
            editing.value = true
            dark.value = true
        }
        artists.check("Synthetic artist", track.id, scroll = true)
        val visibility = label(PresentationR.string.playlist_editor_unlisted)
        compose.onNodeWithText(visibility, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        capture("ss12-edit-dark.png")
        compose.onNodeWithText(label(PresentationR.string.pin_save_edit)).performClick()
        compose.runOnIdle { assertTrue(saved) }
        compose.runOnIdle { phase.value = EditorPhase.Queued }
        val pending = label(PresentationR.string.pin_pending)
        compose.onNodeWithText(pending, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        capture("ss12-pending-dark.png")
    }

    private fun label(id: Int) = compose.activity.getString(id)

    private fun capture(name: String) {
        val directory = checkNotNull(compose.activity.getExternalFilesDir(null))
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(directory, name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
