package com.soundscape.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.playback.PlaybackCoordinator
import com.soundscape.app.playback.PlaybackResources
import com.soundscape.app.presentation.R
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ListeningHistoryNavigationTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun opensHistoryFromSettingsAndReturnsToSettings() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openHistory()
            compose.onNodeWithText("История прослушивания").assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.nav_music)).assertIsDisplayed()
            compose.onNodeWithContentDescription("Назад").performClick()
            compose.onNodeWithText(context.getString(R.string.settings_history)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun localPlaybackKeepsTheGlobalMiniPlayerOnTheHistoryRoute() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ss08Screenshots") == "true")
        check(BuildConfig.SUPABASE_URL.trimEnd('/') == "https://soundscape-ci.invalid")
        val audio = File.createTempFile("ss08-fixture-", ".wav", context.cacheDir)
        val track = UUID.randomUUID()
        val app = context.applicationContext as SoundScapeApplication
        val scope = app.profile.accountId.value?.let { LocalAccountScope.Account(it) } ?: LocalAccountScope.Guest
        val history = EntryPointAccessors.fromApplication(app, PlaybackResources::class.java).history()
        try {
            writePcmFixture(audio, durationSeconds = 60)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var player: PlaybackCoordinator
                scenario.onActivity { player = it.playbackCoordinator }
                val previous = player.state.value
                try {
                    val source = PlaybackSource.InApp(track, audio.toURI(), cacheAllowed = false, provider = "fixture")
                    check(runBlocking { player.play(source) } is DomainResult.Success)
                    compose.waitUntil(15_000) { player.state.value.status == PlaybackStatus.PLAYING }
                    openHistory()
                    compose.onNodeWithTag("home-mini-player").assertIsDisplayed()
                    captureHistoryScreenshot("route-with-mini-player")
                    runBlocking { player.restore(PlaybackQueue(), kotlin.time.Duration.ZERO) }
                    compose.waitUntil(5_000) { player.state.value.queue.current == null }
                    compose.onNodeWithTag("home-mini-player").assertDoesNotExist()
                    captureHistoryScreenshot("route-without-playback")
                } finally {
                    runBlocking { player.restore(previous.queue, previous.position) }
                    scenario.onActivity { it.playbackConnection.disconnect() }
                }
            }
        } finally {
            runBlocking {
                val page = history.list(scope, PageRequest())
                (page as? DomainResult.Success)?.value?.items?.filter { it.trackId == track }?.forEach {
                    history.delete(scope, it.id)
                }
            }
            audio.delete()
        }
    }

    private fun openHistory() {
        compose.onNodeWithContentDescription(context.getString(R.string.home_profile)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.profile_settings)).performClick()
        compose.onNodeWithText(context.getString(R.string.settings_history)).performScrollTo().performClick()
        compose.onNodeWithTag("listening-history").assertIsDisplayed()
    }

}
