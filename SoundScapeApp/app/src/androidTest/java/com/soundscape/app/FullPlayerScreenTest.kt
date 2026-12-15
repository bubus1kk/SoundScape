package com.soundscape.app

import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.ArtistCredit
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.RepeatMode
import com.soundscape.app.playback.PlaybackAudioCache
import com.soundscape.app.playback.PlaybackCoordinator
import com.soundscape.app.playback.PlaybackResources
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Exercises the actual service and media decoder with the existing local PCM fixture. */
@OptIn(UnstableApi::class)
class FullPlayerScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun fullscreenAndMiniPlayerControlTheSameRealPlayback() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ss05OfflineFixture") == "true")
        check(BuildConfig.SUPABASE_URL == "https://soundscape-device-fixture.invalid/")
        check(requireNotNull(context.getSystemService(ConnectivityManager::class.java)).activeNetwork == null)
        val recording = File.createTempFile("ss05-fixture-", ".wav", context.cacheDir)
        val sources = List(2) { PlaybackSource.InApp(UUID.randomUUID(), recording.toURI(),
            cacheAllowed = true, provider = "fixture") }
        val cache = EntryPointAccessors.fromApplication(context, PlaybackResources::class.java).audioCache()
        try {
            longFixture(recording)
            runBlocking {
                (context.applicationContext as SoundScapeApplication).profile.signOut()
                sources.forEach { seed(cache, it) }
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var player: PlaybackCoordinator
                scenario.onActivity { player = it.playbackCoordinator }
                try {
                    runBlocking { player.play(sources.mapIndexed { index, item ->
                        PlaybackTrack(item.trackId, if (index == 0) "Первый тестовый трек" else "Второй тестовый трек",
                            if (index == 0) "Дуэт, Гость" else "Солист",
                            if (index == 0) listOf(ArtistCredit(UUID(0, 7), "Дуэт"), ArtistCredit(UUID(0, 8), "Гость"))
                            else listOf(ArtistCredit(UUID(0, 9), "Солист")))
                    }) }
                    exercise(player, sources)
                } finally {
                    runBlocking { player.restore(PlaybackQueue(), Duration.ZERO) }
                    scenario.onActivity { it.playbackConnection.disconnect() }
                }
            }
        } finally {
            runBlocking { sources.forEach { cache.reviewSource(it.copy(cacheAllowed = false), null) } }
            recording.delete()
        }
    }

    private fun exercise(player: PlaybackCoordinator, sources: List<PlaybackSource.InApp>) {
        compose.waitUntil(20_000) {
            player.state.value.status == PlaybackStatus.PLAYING && player.state.value.position > Duration.ZERO
        }
        compose.onNodeWithText("Первый тестовый трек").performClick()
        compose.onNodeWithTag("full-player").assertIsDisplayed()
        capture("playing")
        tap(R.string.playback_pause)
        compose.waitUntil(5_000) { player.state.value.status == PlaybackStatus.PAUSED }
        compose.onNodeWithContentDescription(context.getString(R.string.full_player_seek)).performTouchInput {
            click(Offset(width * 0.6f, center.y))
        }
        compose.waitUntil(5_000) { player.state.value.position > 20.seconds }
        capture("paused")
        val paused = player.state.value
        tap(R.string.full_player_more)
        capture("menu")
        compose.onNodeWithText(context.getString(R.string.full_player_add_playlist)).performClick()
        compose.onNodeWithText(context.getString(R.string.player_playlist_login)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.full_player_cancel)).performClick()
        assertEquals(paused.queue, player.state.value.queue)
        assertEquals(paused.position, player.state.value.position)
        assertEquals(PlaybackStatus.PAUSED, player.state.value.status)
        verifyArtistReturn(player, "full-player")
        tap(R.string.playback_queue)
        verifyArtistReturn(player, "queue")
        tap(R.string.full_player_panel_close)
        tap(R.string.playback_next)
        compose.waitUntil(10_000) {
            player.state.value.queue.current?.trackId == sources[1].trackId &&
                player.state.value.status == PlaybackStatus.PLAYING
        }
        tap(R.string.playback_previous)
        compose.waitUntil(10_000) {
            player.state.value.queue.current?.trackId == sources[0].trackId &&
                player.state.value.status == PlaybackStatus.PLAYING
        }
        tap(R.string.playback_shuffle_off)
        compose.waitUntil(5_000) { player.state.value.queue.shuffleOrder != null }
        tap(R.string.playback_repeat_off)
        compose.waitUntil(5_000) { player.state.value.queue.repeat == RepeatMode.ONE }
        tap(R.string.playback_repeat_one)
        compose.waitUntil(5_000) { player.state.value.queue.repeat == RepeatMode.ALL }
        tap(R.string.playback_queue)
        compose.onNodeWithText(context.getString(R.string.full_player_queue_now)).assertIsDisplayed()
        capture("queue")
        tap(R.string.full_player_panel_close)
        val before = player.state.value.queue
        tap(R.string.full_player_collapse)
        compose.onNodeWithTag("home-mini-player").assertIsDisplayed()
        assertEquals(before, player.state.value.queue)
        assertEquals(PlaybackStatus.PLAYING, player.state.value.status)
        tap(R.string.playback_pause)
        compose.waitUntil(5_000) { player.state.value.status == PlaybackStatus.PAUSED }
        verifyArtistReturn(player, "home-mini-player")
        compose.onNodeWithText("Первый тестовый трек").performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.playback_play)).assertIsDisplayed()
    }

    private fun verifyArtistReturn(player: PlaybackCoordinator, source: String) {
        val before = player.state.value
        val label = hasText("Дуэт, Гость")
        val target = if (source == "queue") label and !hasAnyAncestor(hasTestTag("full-player")) else label
        compose.onNode(target, useUnmergedTree = true).performTouchInput {
            click(Offset(width * 0.8f, center.y))
        }
        compose.onNodeWithTag("artist-page").assertIsDisplayed()
        compose.onNodeWithText("Гость").assertIsDisplayed()
        if (source == "full-player") capture("artist")
        compose.awaitActivityFocus()
        pressBack()
        if (source == "queue") {
            compose.onNodeWithText(context.getString(R.string.full_player_queue_now)).assertIsDisplayed()
        } else {
            compose.onNodeWithTag(source).assertIsDisplayed()
        }
        assertEquals(before.queue, player.state.value.queue)
        assertEquals(before.position, player.state.value.position)
        assertEquals(PlaybackStatus.PAUSED, player.state.value.status)
    }

    private fun tap(id: Int) = compose.onNodeWithContentDescription(context.getString(id)).performClick()

    private fun longFixture(file: File) {
        writePcmFixture(file)
        RandomAccessFile(file, "rw").use {
            val length = (it.length().toInt() - 44) * 8
            it.setLength(44L + length)
            it.seek(4)
            it.writeInt(Integer.reverseBytes(36 + length))
            it.seek(40)
            it.writeInt(Integer.reverseBytes(length))
        }
    }

    private fun seed(cache: PlaybackAudioCache, source: PlaybackSource.InApp) {
        val input = cache.factory().createDataSource()
        val key = checkNotNull(cache.key(source, null))
        val spec = DataSpec.Builder().setUri(Uri.parse(source.streamUri.toString())).setKey(key).build()
        try {
            input.open(spec)
            val buffer = ByteArray(4096)
            while (input.read(buffer, 0, buffer.size) >= 0) Unit
        } finally {
            input.close()
        }
    }

    private fun capture(name: String) {
        val label = InstrumentationRegistry.getArguments().getString("ss05ScreenshotLabel") ?: return
        val directory = requireNotNull(context.getExternalFilesDir("ui-ss05"))
        compose.waitForIdle()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(directory, "$name-$label.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
