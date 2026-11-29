package com.soundscape.app

import android.os.SystemClock
import android.content.ComponentName
import android.app.KeyguardManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.ParcelFileDescriptor
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.data.NetworkErrorMapper
import com.soundscape.app.core.data.RemoteCall
import com.soundscape.app.core.data.RemotePlaybackSourceResolver
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackIssue
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.core.network.GlobalSearchApi
import com.soundscape.app.core.network.GlobalSearchRequestDto
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.ResolveTrackApi
import com.soundscape.app.playback.PlaybackService
import com.soundscape.app.playback.PlaybackStore
import dagger.Lazy
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.decodeCertificatePem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class AudiusPlaybackTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()

    @Test
    fun searchesResolvesPlaysPausesResumesAndRejectsUnavailable() = runBlocking {
        val origin = args.getString("audiusE2eUrl").orEmpty()
        val key = args.getString("audiusE2ePublishableKey").orEmpty()
        assumeTrue("Configure an isolated backend using audiusE2eUrl and audiusE2ePublishableKey",
            origin.isNotBlank() && key.isNotBlank())
        val query = args.getString("audiusE2eQuery") ?: "Xsetra - Fragments"
        val json = Json { ignoreUnknownKeys = true }
        val client = OkHttpClient.Builder().callTimeout(90, TimeUnit.SECONDS).addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("apikey", key).build())
        }
        args.getString("audiusE2eCaPemBase64")?.let { encoded ->
            val pem = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT).decodeToString()
            val tls = HandshakeCertificates.Builder().addPlatformTrustedCertificates()
                .addTrustedCertificate(pem.decodeCertificatePem()).build()
            client.sslSocketFactory(tls.sslSocketFactory(), tls.trustManager)
        }
        val retrofit = Retrofit.Builder().baseUrl(origin.trimEnd('/') + "/").client(client.build())
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
        val search = retrofit.create(GlobalSearchApi::class.java)
        val request = GlobalSearchRequestDto(query, listOf("TRACK"), emptyList(), emptyList(),
            onlyInApp = true, limit = 50, offset = 0)
        val row = checkNotNull(search.search(request).body()).items.first { it.title.equals(query, true) }
        assertTrue(!row.subtitle.isNullOrBlank())
        assertEquals("IN_APP", row.availability)
        val id = UUID.fromString(row.id)
        val all = checkNotNull(search.search(request.copy(categories = null)).body())
        assertEquals(1, all.items.count { it.category == "TRACK" && it.id == row.id })
        val call = RemoteCall(NetworkConfig(origin, key), ConnectivityChecker { false }, NetworkErrorMapper(json))
        val resolver = RemotePlaybackSourceResolver(Lazy { retrofit.create(ResolveTrackApi::class.java) }, call)
        val source = (resolver.resolve(id) as DomainResult.Success).value as PlaybackSource.InApp
        assertEquals(id, source.trackId)
        assertFalse(source.cacheAllowed)
        assertFalse(source.downloadAllowed)

        val missing = args.getString("audiusE2eUnavailableId")?.let(UUID::fromString) ?: UUID.randomUUID()
        assertTrue(resolver.resolve(missing) is DomainResult.Failure)
        exercisePlayback(source)
    }

    @Test
    fun media3AdvancesPausesResumesAndStopsWithAnOfflineAudioFixture() = withLocalAudio(::exercisePlayback)

    @Test
    fun damagedAudioBecomesATypedPlaybackError() {
        val audio = File.createTempFile("soundscape-damaged-", ".wav", test.targetContext.cacheDir)
        try {
            audio.writeText("controlled non-audio content")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var owner: MainActivity
                scenario.onActivity {
                    owner = it
                    it.lifecycleScope.launch {
                        it.playbackCoordinator.play(PlaybackSource.InApp(UUID.randomUUID(), audio.toURI()))
                    }
                }
                val playback = owner.playbackCoordinator
                waitFor("invalid audio rejected by Media3") { playback.state.value.status == PlaybackStatus.FAILED }
                assertEquals(PlaybackIssue.FORMAT, playback.state.value.issue)
                runBlocking { playback.remove(checkNotNull(playback.state.value.queue.currentId)) }
            }
        } finally {
            audio.delete()
        }
    }

    @Test
    fun activePlaybackSurvivesRemovingTheActivityTask() = withLocalAudio { source ->
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val pending = connect()
            val controller = pending.get(15, TimeUnit.SECONDS)
            lateinit var activity: MainActivity
            try {
                scenario.onActivity {
                    activity = it
                    it.lifecycleScope.launch { it.playbackCoordinator.play(source) }
                }
                waitFor("media playing before task removal") { controller.isPlaying && controller.currentPosition > 300 }
                assertTrue("MediaSessionService must run in the foreground", foregroundPlaybackService())
                scenario.onActivity { it.finishAndRemoveTask() }
                waitFor("the task was destroyed and decoded audio continues") {
                    activity.isDestroyed && controller.isPlaying && controller.currentPosition > 900
                }
                assertTrue("Playback remains foreground after task removal", foregroundPlaybackService())
                runBlocking {
                    val playback = activity.playbackCoordinator
                    playback.state.value.queue.currentId?.let { playback.remove(it) }
                }
            } finally {
                test.runOnMainSync { MediaController.releaseFuture(pending) }
            }
        }
    }

    @Test
    fun transientAudioFocusReturnsButPermanentLossRequiresUserAction() = withLocalAudio { source ->
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val pending = connect()
            val controller = pending.get(15, TimeUnit.SECONDS)
            val audio = checkNotNull(test.targetContext.getSystemService(AudioManager::class.java))
            val transient = focusRequest(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            val permanent = focusRequest(AudioManager.AUDIOFOCUS_GAIN)
            lateinit var activity: MainActivity
            try {
                scenario.onActivity {
                    activity = it
                    it.lifecycleScope.launch { it.playbackCoordinator.play(source) }
                }
                waitFor("audio playing before focus change") { controller.isPlaying }
                assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(transient))
                waitFor("transient focus loss pauses renderer") { !controller.isPlaying && controller.playWhenReady }
                audio.abandonAudioFocusRequest(transient)
                waitFor("media resumes after transient loss") { controller.isPlaying }
                assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(permanent))
                waitFor("permanent focus loss requires another action") { !controller.isPlaying && !controller.playWhenReady }
                audio.abandonAudioFocusRequest(permanent)
                val playback = activity.playbackCoordinator
                waitFor("typed permanent focus loss") { playback.state.value.issue == PlaybackIssue.AUDIO_FOCUS }
                test.runOnMainSync { assertFalse(controller.isPlaying) }
                runBlocking { playback.remove(checkNotNull(playback.state.value.queue.currentId)) }
            } finally {
                audio.abandonAudioFocusRequest(transient)
                audio.abandonAudioFocusRequest(permanent)
                test.runOnMainSync { MediaController.releaseFuture(pending) }
            }
        }
    }

    @Test
    fun systemMediaKeyControlsPlaybackWhileKeyguardIsShowing() = withLocalAudio { source ->
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val pending = connect()
            val controller = pending.get(15, TimeUnit.SECONDS)
            val keyguard = checkNotNull(test.targetContext.getSystemService(KeyguardManager::class.java))
            lateinit var activity: MainActivity
            try {
                scenario.onActivity {
                    activity = it
                    it.lifecycleScope.launch { it.playbackCoordinator.play(source) }
                }
                waitFor("audio playing before keyguard") { controller.isPlaying }
                shell("input keyevent KEYCODE_SLEEP")
                waitFor("keyguard showing while audio advances") {
                    keyguard.isKeyguardLocked && controller.isPlaying && controller.currentPosition > 500
                }
                shell("cmd media_session dispatch pause")
                waitFor("media key is handled while locked") { keyguard.isKeyguardLocked && !controller.isPlaying }
                val playback = activity.playbackCoordinator
                runBlocking { playback.remove(checkNotNull(playback.state.value.queue.currentId)) }
            } finally {
                shell("input keyevent KEYCODE_WAKEUP")
                shell("wm dismiss-keyguard")
                test.runOnMainSync { MediaController.releaseFuture(pending) }
            }
        }
    }

    @Test
    fun restoredSessionAfterProcessDeathStaysPaused() {
        val phase = args.getString("playbackSnapshotPhase")
        assumeTrue("Run the save and restore phases in separate processes", phase in listOf("save", "restore"))
        val store = PlaybackStore(test.targetContext)
        if (phase == "save") {
            withLocalAudio { source ->
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    scenario.onActivity { activity ->
                        activity.lifecycleScope.launch { activity.playbackCoordinator.play(source.copy(trackId = STORED_TRACK)) }
                    }
                    lateinit var activity: MainActivity
                    scenario.onActivity { activity = it }
                    val playback = activity.playbackCoordinator
                    waitFor("local audio ready") { playback.state.value.status == PlaybackStatus.PLAYING }
                    runBlocking {
                        playback.pause()
                        playback.seek(3.seconds)
                    }
                    waitFor("position checkpoint is durable") {
                        store.read()?.let { it.queue.current?.trackId == STORED_TRACK && it.positionMs >= 2_900 } == true
                    }
                    val saved = File(test.targetContext.noBackupFilesDir, "playback-session.json").readText()
                    assertFalse(saved.contains("file:") || saved.contains("http") || saved.contains("token"))
                }
            }
        } else {
            val saved = checkNotNull(store.read())
            assertEquals(STORED_TRACK, saved.queue.current?.trackId)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var activity: MainActivity
                scenario.onActivity { activity = it }
                val playback = activity.playbackCoordinator
                waitFor("new process restores saved queue") {
                    playback.state.value.queue == saved.queue && playback.state.value.status == PlaybackStatus.PAUSED
                }
                assertTrue(playback.state.value.position.inWholeMilliseconds >= 2_900)
                assertFalse(foregroundPlaybackService())
                runBlocking { playback.remove(checkNotNull(saved.queue.currentId)) }
            }
        }
    }

    private fun exercisePlayback(source: PlaybackSource.InApp) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val first = connect()
            val second = connect()
            val player = first.get(15, TimeUnit.SECONDS)
            val remote = second.get(15, TimeUnit.SECONDS)
            try {
                scenario.onActivity { activity ->
                    activity.lifecycleScope.launch { activity.playbackCoordinator.play(source) }
                }
                waitFor("both controllers see decoded audio", if (source.streamUri.scheme == "file") 15_000 else 90_000) {
                    player.isPlaying && remote.isPlaying && player.currentPosition > 450 &&
                        player.currentMediaItem?.mediaId == remote.currentMediaItem?.mediaId
                }
                assertTrue(foregroundPlaybackService())
                shell("cmd media_session dispatch pause")
                waitFor("pause reaches both controllers") { !player.isPlaying && !remote.isPlaying }
                SystemClock.sleep(250)
                var pausedAt = 0L
                test.runOnMainSync { pausedAt = player.currentPosition }
                SystemClock.sleep(300)
                test.runOnMainSync { assertTrue(abs(pausedAt - player.currentPosition) <= 30) }
                test.runOnMainSync { remote.seekTo(1_800) }
                waitFor("system seek moves paused audio") { abs(player.currentPosition - 1_800) < 100 }
                test.runOnMainSync { remote.play() }
                waitFor("system media controller resumes") { player.isPlaying && player.currentPosition > 2_000 }
                scenario.moveToState(Lifecycle.State.CREATED)
                waitFor("audio progresses with activity stopped") { player.isPlaying && player.currentPosition > 2_500 }
                if (source.streamUri.scheme == "file") {
                    test.runOnMainSync { remote.repeatMode = Player.REPEAT_MODE_ONE }
                    waitFor("repeat mode shared with the system") { player.repeatMode == Player.REPEAT_MODE_ONE }
                    test.runOnMainSync { remote.seekTo(7_650) }
                    waitFor("repeat-one decodes the same occurrence again") {
                        player.isPlaying && player.currentPosition in 50L..2_000L
                    }
                    test.runOnMainSync { remote.repeatMode = Player.REPEAT_MODE_OFF }
                    waitFor("repeat disabled") { player.repeatMode == Player.REPEAT_MODE_OFF }
                    test.runOnMainSync { remote.seekTo(7_500) }
                    waitFor("real end-of-stream") { player.playbackState == Player.STATE_ENDED }
                }
                scenario.moveToState(Lifecycle.State.RESUMED)
                scenario.onActivity { activity ->
                    assertEquals(source.trackId, activity.playbackCoordinator.state.value.queue.current?.trackId)
                    assertTrue(activity.playbackCoordinator.state.value.status != PlaybackStatus.IDLE)
                    val occurrence = checkNotNull(activity.playbackCoordinator.state.value.queue.currentId)
                    activity.lifecycleScope.launch { activity.playbackCoordinator.remove(occurrence) }
                }
                waitFor("queue removal stops audio") { player.currentMediaItem == null && !player.isPlaying }
            } finally {
                test.runOnMainSync {
                    MediaController.releaseFuture(first)
                    MediaController.releaseFuture(second)
                }
            }
        }
    }

    private fun connect() = test.targetContext.let { context ->
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        MediaController.Builder(context, token).buildAsync()
    }

    private fun focusRequest(gain: Int) = AudioFocusRequest.Builder(gain)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
        .setOnAudioFocusChangeListener { }
        .build()

    private fun foregroundPlaybackService(): Boolean {
        val output = shell("dumpsys activity services com.soundscape.app")
        return output.contains("PlaybackService") && output.contains("isForeground=true")
    }

    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
        test.uiAutomation.executeShellCommand(command),
    ).bufferedReader().use { it.readText() }

    private fun withLocalAudio(use: (PlaybackSource.InApp) -> Unit) {
        val audio = File.createTempFile("soundscape-media3-", ".wav", test.targetContext.cacheDir)
        try {
            writePcmFixture(audio)
            use(PlaybackSource.InApp(UUID.randomUUID(), audio.toURI()))
        } finally {
            audio.delete()
        }
    }

    private fun waitFor(label: String, timeout: Long = 15_000, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < end) {
            var done = false
            test.runOnMainSync { done = condition() }
            if (done) return
            SystemClock.sleep(100)
        }
        error("Timed out waiting for $label")
    }

    companion object {
        private val STORED_TRACK = UUID.fromString("a6aa2046-1ff3-4a2a-90f1-de2480348e79")
    }
}

internal fun writePcmFixture(file: File) {
    val sampleRate = 16_000
    val bytesPerSample = 2
    val dataSize = sampleRate * bytesPerSample * 8
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".encodeToByteArray())
        putInt(dataSize + 36)
        put("WAVEfmt ".encodeToByteArray())
        putInt(16)
        putShort(1) // PCM
        putShort(1) // mono
        putInt(sampleRate)
        putInt(sampleRate * bytesPerSample)
        putShort(bytesPerSample.toShort())
        putShort((bytesPerSample * Byte.SIZE_BITS).toShort())
        put("data".encodeToByteArray())
        putInt(dataSize)
    }
    RandomAccessFile(file, "rw").use {
        it.write(header.array())
        it.setLength(header.capacity().toLong() + dataSize)
    }
}
