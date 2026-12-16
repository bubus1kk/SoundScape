package com.soundscape.app

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.debug.OfflineAcceptanceResources
import com.soundscape.app.playback.PlaybackAudioCache
import com.soundscape.app.playback.PlaybackResources
import dagger.hilt.android.EntryPointAccessors
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Drives the Hilt singleton controller, service player and cache with a generated local recording. */
@OptIn(UnstableApi::class)
class PlaybackCacheFailureAcceptanceTest {
    @Test fun globalPlayerRecoversAfterTheCacheDirectoryBecomesWritable() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("globalCacheFailure") == "true")
        check(BuildConfig.SUPABASE_URL in setOf("https://10.0.2.2:56431/", "https://soundscape-device-fixture.invalid/"))
        check(BuildConfig.MAPTILER_API_KEY.isBlank())
        val app = instrumentation.targetContext.applicationContext as SoundScapeApplication
        val graph = EntryPointAccessors.fromApplication(app, OfflineAcceptanceResources::class.java)
        val cache = EntryPointAccessors.fromApplication(app, PlaybackResources::class.java).audioCache()
        val playback = graph.playback()
        app.profile.signOut()
        val recording = File.createTempFile("integration-close-", ".wav", app.cacheDir)
        val directory = File(app.cacheDir, "allowed-audio")
        val backup = File(app.cacheDir, "integration-close-cache-preserved")
        val prior = PlaybackSource.InApp(UUID.randomUUID(), recording.toURI(), cacheAllowed = true, provider = "fixture")
        val next = prior.copy(trackId = UUID.randomUUID())
        try {
            writePcmFixture(recording)
            val saved = cache.readAll(prior)
            assertTrue(saved.contentEquals(recording.readBytes()))
            assertTrue(cache.readAll(checkNotNull(cache.offlineSource(prior.trackId, null))).contentEquals(saved))

            ActivityScenario.launch(MainActivity::class.java).use {
                assertTrue(!backup.exists() && directory.renameTo(backup))
                try {
                    directory.writeText("cache path is a file")
                    assertEquals(DomainResult.Success(Unit), playback.play(next))
                    withTimeout(20_000) {
                        playback.state.first { state ->
                            state.queue.current?.trackId == next.trackId &&
                                (state.status == PlaybackStatus.FAILED ||
                                    state.status == PlaybackStatus.PLAYING && state.position > 100.milliseconds)
                        }
                    }
                    assertEquals(PlaybackStatus.PLAYING, playback.state.value.status)
                    assertNull(cache.offlineSource(next.trackId, null))
                    playback.pause()
                } finally {
                    if (directory.isFile) check(directory.delete())
                    check(backup.renameTo(directory))
                }

                assertTrue(cache.readAll(checkNotNull(cache.offlineSource(prior.trackId, null))).contentEquals(saved))
                assertEquals(DomainResult.Success(Unit), playback.play(next))
                withTimeout(20_000) {
                    playback.state.first { state ->
                        state.queue.current?.trackId == next.trackId &&
                            state.status == PlaybackStatus.PLAYING && state.position > 100.milliseconds
                    }
                    while (cache.offlineSource(next.trackId, null) == null) delay(100)
                }
                assertTrue(cache.readAll(checkNotNull(cache.offlineSource(next.trackId, null))).contentEquals(saved))
            }
        } finally {
            playback.pause()
            cache.reviewSource(prior.copy(cacheAllowed = false), null)
            cache.reviewSource(next.copy(cacheAllowed = false), null)
            recording.delete()
        }
        Unit
    }

    private fun PlaybackAudioCache.readAll(source: PlaybackSource.InApp): ByteArray {
        val input = factory().createDataSource()
        val spec = DataSpec.Builder().setUri(Uri.parse(source.streamUri.toString())).setKey(checkNotNull(key(source))).build()
        val output = ByteArrayOutputStream()
        try {
            input.open(spec)
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer, 0, buffer.size)
                if (count < 0) return output.toByteArray()
                output.write(buffer, 0, count)
            }
        } finally {
            input.close()
        }
    }
}
