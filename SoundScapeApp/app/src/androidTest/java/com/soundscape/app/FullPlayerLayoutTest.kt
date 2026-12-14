package com.soundscape.app

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.playback.FullPlayerActions
import com.soundscape.app.playback.FullPlayerScreen
import com.soundscape.app.playback.FullPlayerUi
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class FullPlayerLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun portraitLeavesSpaceBelowBothFooterButtons() {
        show(HomeLayout.Portrait, DpSize(412.dp, 915.dp), PlaybackStatus.PAUSED)
        assertControls(R.string.playback_play)
        val bottom = compose.onNodeWithTag("full-player").getUnclippedBoundsInRoot().bottom
        listOf(R.string.playback_queue, R.string.full_player_output).forEach {
            val button = compose.onNodeWithContentDescription(context.getString(it)).getUnclippedBoundsInRoot()
            check(bottom - button.bottom >= 35.dp)
        }
        if (InstrumentationRegistry.getArguments().getString("capturePlayer") == "true") {
            val image = compose.onNodeWithTag("full-player").captureToImage().asAndroidBitmap()
            context.cacheDir.resolve("player-portrait.png").outputStream().use {
                image.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Test
    fun shortPortraitFitsPlaybackControlsAndFooterWithoutScrolling() {
        show(HomeLayout.Portrait, DpSize(320.dp, 440.dp), PlaybackStatus.PAUSED)
        assertControls(R.string.playback_play)
    }

    @Test
    fun shortLandscapeFitsPlaybackControlsFooterAndRetryWithoutScrolling() {
        show(HomeLayout.Landscape, DpSize(520.dp, 260.dp), PlaybackStatus.FAILED)
        assertControls(R.string.full_player_retry)
        compose.onNodeWithText(context.getString(R.string.full_player_failed)).assertIsDisplayed()
    }

    private fun show(layout: HomeLayout, size: DpSize, status: PlaybackStatus) {
        val track = PlaybackTrack(UUID.randomUUID(), "Тестовый трек", "Тестовый исполнитель")
        val entry = QueueEntry(UUID.randomUUID(), track.id)
        val state = PlaybackState(queue = PlaybackQueue(listOf(entry), entry.id), duration = 180.seconds,
            status = status, tracks = mapOf(track.id to track))
        val actions = FullPlayerActions(close = {}, more = {}, toggle = {}, skip = {}, seek = { _, _ -> },
            shuffle = {}, repeat = {}, queue = {}, output = {}, external = {})
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                SoundScapeTheme {
                    FullPlayerScreen(FullPlayerUi(state, "Подборка", "Устройство", false, false), layout, actions) {}
                }
            }
        }
    }

    private fun assertControls(action: Int) {
        listOf(R.string.full_player_collapse, R.string.full_player_more, R.string.full_player_seek,
            R.string.playback_shuffle_off, R.string.playback_repeat_off, R.string.playback_queue,
            R.string.full_player_output, action).forEach {
            compose.onNodeWithContentDescription(context.getString(it)).assertIsDisplayed()
        }
        val root = hasTestTag("full-player")
        compose.onAllNodes((root or hasAnyAncestor(root)) and
            SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy), useUnmergedTree = true).assertCountEquals(0)
    }
}
