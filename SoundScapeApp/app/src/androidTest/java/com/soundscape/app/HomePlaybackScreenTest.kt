package com.soundscape.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.playback.PlaybackCoordinator
import com.soundscape.app.playback.PlaybackService
import com.soundscape.app.presentation.R as PresentationR
import java.io.File
import java.util.UUID
import kotlin.time.Duration
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test

class HomePlaybackScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun localPlaybackAppearsOnHomeAndGuestFavoriteOpensSignIn() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as SoundScapeApplication
        runBlocking { app.profile.restore(); app.profile.signOut() }
        val audio = File.createTempFile("ss01-player-", ".wav", context.cacheDir)
        try {
            writePcmFixture(audio, durationSeconds = 60)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var coordinator: PlaybackCoordinator
                scenario.onActivity { coordinator = it.playbackCoordinator }
                try {
                    runBlocking { coordinator.play(PlaybackSource.InApp(UUID.randomUUID(), audio.toURI())) }
                    compose.waitUntil(15_000) {
                        compose.onAllNodes(hasTestTag("home-mini-player")).fetchSemanticsNodes().isNotEmpty()
                    }
                    compose.onNodeWithTag("home-mini-player").assertIsDisplayed()
                    compose.waitUntil(15_000) {
                        val state = coordinator.state.value
                        state.status == PlaybackStatus.PLAYING && state.position > Duration.ZERO
                    }
                    captureMiniPlayer()
                    CoverFixture().whileDownloading {
                        compose.onNodeWithText(context.getString(PresentationR.string.nav_library)).performClick()
                        compose.onNodeWithText(context.getString(PresentationR.string.nav_library)).assertIsSelected()
                        compose.onNodeWithText(context.getString(PresentationR.string.nav_music)).performClick()
                        compose.onNodeWithTag("home-mini-player").assertIsDisplayed()
                        compose.onNodeWithContentDescription(context.getString(R.string.playback_pause)).performClick()
                        compose.waitUntil(5_000) { coordinator.state.value.status == PlaybackStatus.PAUSED }
                        compose.onNodeWithContentDescription(context.getString(R.string.playback_play)).performClick()
                        compose.waitUntil(5_000) { coordinator.state.value.status == PlaybackStatus.PLAYING }
                    }
                    compose.onNodeWithContentDescription(context.getString(R.string.playback_pause)).performClick()
                    compose.waitUntil(5_000) { coordinator.state.value.status == PlaybackStatus.PAUSED }
                    compose.onNodeWithContentDescription(context.getString(R.string.home_favorite)).performClick()
                    compose.waitUntil(10_000) {
                        compose.onAllNodes(hasTestTag("SignInEmail")).fetchSemanticsNodes().isNotEmpty()
                    }
                    compose.onNodeWithTag("SignInEmail").performScrollTo().assertIsDisplayed()
                    scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                    compose.onNodeWithTag("home-mini-player").assertIsDisplayed()
                    compose.onNodeWithText(context.getString(R.string.playback_track)).performClick()
                    compose.onNodeWithTag("full-player").assertIsDisplayed()
                    compose.onNodeWithContentDescription(context.getString(R.string.playback_queue))
                        .assertIsDisplayed().performClick()
                    val nowPlaying = compose.onNodeWithText(context.getString(R.string.full_player_queue_now))
                    compose.waitUntil(5_000) { nowPlaying.isDisplayed() }
                    nowPlaying.assertIsDisplayed()
                } finally {
                    try {
                        runBlocking { coordinator.restore(PlaybackQueue(), Duration.ZERO) }
                    } finally {
                        scenario.onActivity { it.playbackConnection.disconnect() }
                    }
                }
            }
        } finally {
            try {
                stopPlaybackService(context)
            } finally {
                audio.delete()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun stopPlaybackService(context: Context) {
        context.stopService(Intent(context, PlaybackService::class.java))
        val manager = requireNotNull(context.getSystemService(ActivityManager::class.java))
        runBlocking {
            withTimeout(15_000) {
                while (manager.getRunningServices(Int.MAX_VALUE).any {
                        it.service.className == PlaybackService::class.java.name
                    }) {
                    delay(50)
                }
            }
        }
    }

    private fun captureMiniPlayer() {
        if (InstrumentationRegistry.getArguments().getString("ss01Screenshots") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = requireNotNull(instrumentation.targetContext.getExternalFilesDir("ui-01-ss01"))
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(directory, "fixture-mini-player.png").outputStream().use {
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
