package com.soundscape.app

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Intent
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Display
import androidx.annotation.OptIn
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.util.concurrent.ListenableFuture
import com.soundscape.app.core.data.NetworkErrorMapper
import com.soundscape.app.core.data.RemoteCall
import com.soundscape.app.core.data.RemotePlaybackSourceResolver
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.AuthorizedDownload
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackIssue
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.core.network.GlobalSearchApi
import com.soundscape.app.core.network.GlobalSearchRequestDto
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.ResolveTrackApi
import com.soundscape.app.playback.PlaybackCoordinator
import com.soundscape.app.playback.PlaybackService
import com.soundscape.app.playback.PlaybackStore
import com.soundscape.app.playback.DownloadProgress
import com.soundscape.app.playback.PlaybackResources
import dagger.hilt.android.EntryPointAccessors
import dagger.Lazy
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.decodeCertificatePem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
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
            withPlaybackActivity { _, fixture ->
                val playback = fixture.activity.playbackCoordinator
                runBlocking { playback.play(PlaybackSource.InApp(UUID.randomUUID(), audio.toURI())) }
                waitFor("invalid audio rejected by Media3") { playback.state.value.status == PlaybackStatus.FAILED }
                assertEquals(PlaybackIssue.FORMAT, playback.state.value.issue)
            }
        } finally {
            audio.delete()
        }
    }

    @Test
    fun activePlaybackSurvivesRemovingTheActivityTask() = withLocalAudio { source ->
        withPlaybackActivity { scenario, fixture ->
            val controller = fixture.connect()
            runBlocking { fixture.activity.playbackCoordinator.play(source) }
            waitFor("media playing before task removal") { controller.isPlaying && controller.currentPosition > 300 }
            assertTrue("MediaSessionService must run in the foreground", foregroundPlaybackService())
            scenario.onActivity { it.finishAndRemoveTask() }
            waitFor("the task was destroyed and decoded audio continues") {
                fixture.activity.isDestroyed && controller.isPlaying && controller.currentPosition > 900
            }
            assertTrue("Playback remains foreground after task removal", foregroundPlaybackService())
        }
    }

    @Test
    fun transientAudioFocusReturnsButPermanentLossRequiresUserAction() = withLocalAudio { source ->
        withPlaybackActivity { _, fixture ->
            val controller = fixture.connect()
            val audio = checkNotNull(test.targetContext.getSystemService(AudioManager::class.java))
            val transient = focusRequest(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            val permanent = focusRequest(AudioManager.AUDIOFOCUS_GAIN)
            try {
                val playback = fixture.activity.playbackCoordinator
                runBlocking { playback.play(source) }
                waitFor("audio playing before focus change") { controller.isPlaying }
                assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(transient))
                waitFor("transient focus loss pauses renderer") { !controller.isPlaying && controller.playWhenReady }
                audio.abandonAudioFocusRequest(transient)
                waitFor("media resumes after transient loss") { controller.isPlaying }
                assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(permanent))
                waitFor("permanent focus loss requires another action") { !controller.isPlaying && !controller.playWhenReady }
                audio.abandonAudioFocusRequest(permanent)
                waitFor("typed permanent focus loss") { playback.state.value.issue == PlaybackIssue.AUDIO_FOCUS }
                test.runOnMainSync { assertFalse(controller.isPlaying) }
            } finally {
                audio.abandonAudioFocusRequest(transient)
                audio.abandonAudioFocusRequest(permanent)
            }
        }
    }

    @Test
    fun systemMediaKeyControlsPlaybackWhileKeyguardIsShowing() = withLocalAudio { source ->
        val lockscreen = Lockscreen()
        lockscreen.use {
            it.prepare()
            withPlaybackActivity { _, fixture ->
                val controller = fixture.connect()
                val playback = fixture.activity.playbackCoordinator
                runBlocking { playback.play(source) }
                waitFor("decoded audio before sleep") { controller.isPlaying && controller.currentPosition > 200 }
                waitFor("foreground playback service before sleep") { foregroundPlaybackService() }
                shell("input keyevent KEYCODE_SLEEP")
                waitFor("display turns off after KEYCODE_SLEEP", diagnostics = lockscreen::state) {
                    !lockscreen.interactive && lockscreen.displayState == Display.STATE_OFF
                }
                shell("input keyevent KEYCODE_WAKEUP")
                waitFor("display turns on after KEYCODE_WAKEUP", diagnostics = lockscreen::state) {
                    lockscreen.displayOn
                }
                waitFor("keyguard is showing on the awake display", diagnostics = lockscreen::state) {
                    lockscreen.showing
                }
                waitFor("MediaSession remains connected under keyguard") { controller.isConnected }
                waitFor("playback service remains foreground under keyguard") { foregroundPlaybackService() }
                waitFor("audio renderer is playing without suppression under keyguard", diagnostics = {
                    playbackDiagnostics(lockscreen, controller, playback)
                }) {
                    controller.isPlaying && controller.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
                }
                var lockedPosition = 0L
                test.runOnMainSync { lockedPosition = controller.currentPosition }
                waitFor("decoded audio advances by 500 ms after keyguard is showing", diagnostics = {
                    playbackDiagnostics(lockscreen, controller, playback)
                }) { controller.currentPosition - lockedPosition > 500 }
                assertTrue("Keyguard stays visible as the audio advances", lockscreen.showing && lockscreen.displayOn)
                Log.i("SoundScapePlaybackTest", "Before system pause: ${playbackDiagnostics(lockscreen, controller, playback)}")
                shell("cmd media_session dispatch pause")
                waitFor("system media pause clears playWhenReady") { !controller.playWhenReady && !controller.isPlaying }
                assertTrue("Keyguard stays visible after system pause", lockscreen.showing && lockscreen.displayOn)
            }
        }
    }

    @Test
    fun playbackServiceCanBeRecreatedAfterAnAssertionDuringActivePlayback() = withLocalAudio { source ->
        val failure = AssertionError("intentional failure while the production session is playing")
        assertEquals(failure, assertThrows(AssertionError::class.java) {
            withPlaybackActivity { _, fixture ->
                val controller = fixture.connect()
                runBlocking { fixture.activity.playbackCoordinator.play(source) }
                waitFor("decoded audio before forced failure") { controller.isPlaying && controller.currentPosition > 200 }
                waitFor("foreground service before forced failure") { foregroundPlaybackService() }
                throw failure
            }
        })
        assertTrue("All teardown steps must succeed", failure.suppressed.isEmpty())
        assertEquals("The first service was destroyed", null, runningPlaybackService())
        withPlaybackActivity { _, fixture ->
            assertTrue("The first queue was cleared", fixture.activity.playbackCoordinator.state.value.queue.entries.isEmpty())
            val controller = fixture.connect()
            runBlocking { fixture.activity.playbackCoordinator.play(source) }
            waitFor("recreated session decodes audio") { controller.isPlaying && controller.currentPosition > 200 }
        }
    }

    @Test
    @OptIn(UnstableApi::class)
    fun authorizedCompleteAudioDecodesAfterTheOriginalFileIsRemoved() {
        val profile = (test.targetContext.applicationContext as SoundScapeApplication).profile
        runBlocking { profile.restore() }
        val owner = profile.accountId.value
        val cache = audioFixture().audioCache()
        val file = File.createTempFile("allowed-audio-", ".wav", test.targetContext.cacheDir)
        val source = PlaybackSource.InApp(UUID.randomUUID(), file.toURI(), cacheAllowed = true, provider = "fixture")
        try {
            writePcmFixture(file)
            val spec = DataSpec.Builder().setUri(android.net.Uri.fromFile(file)).build()
            val factory = cache.factory()
            fillAudio(factory.createDataSource(), spec)
            assertEquals(null, runBlocking { cache.read(source.trackId) })
            val keyed = spec.buildUpon().setKey(checkNotNull(cache.key(source))).build()
            fillAudio(factory.createDataSource(), keyed.buildUpon().setLength(128).build())
            assertFalse(runBlocking { cache.read(source.trackId)?.complete == true })
            assertEquals(null, runBlocking { cache.offlineSource(source.trackId, owner) })
            fillAudio(factory.createDataSource(), keyed)
            assertTrue(runBlocking { cache.read(source.trackId)?.complete == true })
            assertTrue(file.delete())
            val cached = checkNotNull(runBlocking { cache.offlineSource(source.trackId, owner) })
            withPlaybackActivity { _, fixture ->
                val controller = fixture.connect()
                waitFor("playback activity has focus") { fixture.activity.hasWindowFocus() }
                val playback = fixture.activity.playbackCoordinator
                check(runBlocking { playback.play(cached) } is DomainResult.Success)
                waitFor("cache-only Media3 renderer advances", diagnostics = {
                    "playback=${playback.state.value.status}, issue=${playback.state.value.issue}"
                }) { controller.isPlaying && controller.currentPosition > 500 }
            }
        } finally {
            file.delete()
            runBlocking { cache.reviewSource(source.copy(cacheAllowed = false), owner) }
            assertEquals(null, runBlocking { cache.offlineSource(source.trackId, owner) })
        }
    }

    @Test
    @OptIn(UnstableApi::class)
    fun authorizedMp3IsPublishedAndCacheClearLeavesItInDownloads() {
        val downloads = audioFixture().audioDownloads()
        val file = File.createTempFile("soundscape-export-", ".mp3", test.targetContext.cacheDir)
        try {
            val frame = ByteArray(417).apply {
                byteArrayOf(0xff.toByte(), 0xfb.toByte(), 0x90.toByte(), 0xc4.toByte()).copyInto(this)
            }
            file.outputStream().use { output -> repeat(320) { output.write(frame) } }
            val source = PlaybackSource.InApp(UUID.randomUUID(), file.toURI(),
                downloadAllowed = true, downloadUri = file.toURI())
            val time = Instant.now()
            assertTrue(AuthorizedDownload.from(source.copy(cacheAllowed = true, downloadAllowed = false), time)
                is DomainResult.Failure)
            val grant = (AuthorizedDownload.from(source, time) as DomainResult.Success).value
            assertTrue(runBlocking { downloads.download(grant) } is DomainResult.Success)
            val completed = downloads.progress.value as DownloadProgress.Complete
            try {
                assertTrue(runBlocking { audioFixture().audioCache().clear() } is DomainResult.Success)
                val content = test.targetContext.contentResolver
                assertEquals("audio/mpeg", content.getType(completed.uri))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val path = MediaStore.MediaColumns.RELATIVE_PATH
                    content.query(completed.uri, arrayOf(path), null, null, null)!!.use {
                        assertTrue(it.moveToFirst())
                        assertEquals("Download/SoundScape/", it.getString(0))
                    }
                }
                if (args.getString("externalMp3") == "true") {
                    test.targetContext.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW)
                        .setDataAndType(completed.uri, "audio/mpeg")
                        .setPackage(args.getString("externalPlayerPackage"))
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    val deadline = SystemClock.elapsedRealtime() + 8_000
                    var active = false
                    while (!active && SystemClock.elapsedRealtime() < deadline) {
                        active = shell("dumpsys audio").lineSequence().any {
                            "state:started" in it && "USAGE_MEDIA" in it
                        }
                        SystemClock.sleep(100)
                    }
                    assertTrue("External preview started playback", active)
                }
                content.openInputStream(completed.uri)!!.use { assertEquals(file.readBytes().size, it.readBytes().size) }
            } finally {
                test.targetContext.contentResolver.delete(completed.uri, null, null)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun invalidAudioLeavesNoPendingDownload() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val context = test.targetContext
        val file = File.createTempFile("soundscape-wrong-audio-", ".wav", context.cacheDir)
        try {
            writePcmFixture(file)
            val id = UUID.randomUUID()
            val source = PlaybackSource.InApp(id, file.toURI(), downloadAllowed = true, downloadUri = file.toURI())
            val grant = (AuthorizedDownload.from(source, Instant.now()) as DomainResult.Success).value
            val downloads = audioFixture().audioDownloads()
            assertTrue(runBlocking { downloads.download(grant) } is DomainResult.Failure)
            assertEquals(DownloadProgress.Unavailable, downloads.progress.value)
            val name = MediaStore.MediaColumns.DISPLAY_NAME
            val query = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "$name = ?")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("SoundScape-$id.mp3"))
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }
            context.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(name), query, null)!!.use { assertEquals(0, it.count) }
        } finally {
            file.delete()
        }
    }

    @Test
    fun historyRecordsRendererStartsButNotResumeOrOptOut() = withLocalAudio { source ->
        val history = audioFixture().history()
        val guest = LocalAccountScope.Guest
        val prior = runBlocking { history.enabled(guest).first() }
        val playbackIds = listOf(source.trackId, UUID.randomUUID())
        fun events() = runBlocking {
            (history.list(guest, PageRequest(limit = 100)) as DomainResult.Success).value.items
                .filter { it.trackId in playbackIds }
        }
        try {
            runBlocking { history.setEnabled(guest, true) }
            withPlaybackActivity { _, fixture ->
                val coordinator = fixture.activity.playbackCoordinator
                val controller = fixture.connect()
                runBlocking { coordinator.play(source) }
                waitFor("history fixture decodes") { controller.isPlaying && controller.currentPosition > 150 }
                runBlocking { withTimeout(5_000) { while (events().isEmpty()) delay(25) } }
                runBlocking { coordinator.pause() }
                waitFor("history fixture pauses") { !controller.isPlaying }
                runBlocking { coordinator.resume() }
                waitFor("history fixture resumes decoding") { controller.isPlaying }
                assertEquals(1, events().size)
                runBlocking {
                    history.setEnabled(guest, false)
                    coordinator.play(source.copy(trackId = playbackIds.last()))
                }
                waitFor("opt-out fixture decodes the new occurrence") {
                    coordinator.state.value.queue.current?.trackId == playbackIds.last() &&
                        controller.isPlaying && controller.currentPosition > 150
                }
                assertEquals(listOf(source.trackId), events().map { it.trackId })
            }
        } finally {
            events().forEach { runBlocking { history.delete(guest, it.id) } }
            runBlocking { history.setEnabled(guest, prior) }
        }
    }

    @OptIn(UnstableApi::class)
    private fun fillAudio(data: androidx.media3.datasource.DataSource, spec: DataSpec) {
        try {
            data.open(spec)
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (data.read(buffer, 0, buffer.size) >= 0) Unit
        } finally {
            data.close()
        }
    }

    private fun audioFixture(): PlaybackResources =
        EntryPointAccessors.fromApplication(test.targetContext, PlaybackResources::class.java)

    /** Runs in two instrumentation processes with a force-stop between phases. */
    @Test
    @OptIn(UnstableApi::class)
    fun authorizedAudioRemainsPlayableAfterForceStop() {
        val phase = InstrumentationRegistry.getArguments().getString("offlineAudioPhase")
        assumeTrue(phase == "save" || phase == "restore")
        val id = UUID.fromString("caa98f2d-36c0-4f69-b43e-b7aaefdabb30")
        val profile = (test.targetContext.applicationContext as SoundScapeApplication).profile
        runBlocking { profile.restore() }
        val owner = profile.accountId.value
        val cache = audioFixture().audioCache()
        val file = File(test.targetContext.cacheDir, "offline-audio-process.wav")
        val source = PlaybackSource.InApp(id, file.toURI(), cacheAllowed = true, provider = "fixture")
        if (phase == "save") {
            try {
                runBlocking { cache.reviewSource(source.copy(cacheAllowed = false), owner) }
                writePcmFixture(file)
                withPlaybackActivity { _, fixture ->
                    val controller = fixture.connect()
                    runBlocking { fixture.activity.playbackCoordinator.play(source) }
                    waitFor("normal playback populates complete cache") {
                        controller.isPlaying && controller.currentPosition > 500 &&
                            runBlocking { cache.read(id)?.complete == true }
                    }
                }
                assertTrue(runBlocking { cache.read(id)?.complete == true })
            } finally {
                file.delete()
            }
        } else {
            try {
                assertFalse(file.exists())
                checkNotNull(runBlocking { cache.offlineSource(id, owner) })
                withPlaybackActivity { _, fixture ->
                    val controller = fixture.connect()
                    runBlocking { fixture.activity.playbackCoordinator.play(listOf(PlaybackTrack(id)), 0) }
                    waitFor("cache-only rendering after force-stop") {
                        controller.isPlaying && controller.currentPosition > 500
                    }
                    assertTrue(runBlocking { cache.clear() } is DomainResult.Success)
                    waitFor("clearing the cache does not interrupt the active track") {
                        controller.isPlaying && controller.currentPosition > 1_500
                    }
                    assertEquals(null, runBlocking { cache.offlineSource(id, owner) })
                }
            } finally {
                runBlocking { cache.reviewSource(source.copy(cacheAllowed = false), owner) }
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
        withPlaybackActivity { scenario, fixture ->
            val player = fixture.connect()
            val remote = fixture.connect()
            runBlocking { fixture.activity.playbackCoordinator.play(source) }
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
        }
    }

    private fun focusRequest(gain: Int) = AudioFocusRequest.Builder(gain)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
        .setOnAudioFocusChangeListener { }
        .build()

    private fun foregroundPlaybackService() = runningPlaybackService()?.foreground == true

    @Suppress("DEPRECATION") // Since API 26 this API still reports the caller's own services.
    private fun runningPlaybackService(): ActivityManager.RunningServiceInfo? =
        checkNotNull(test.targetContext.getSystemService(ActivityManager::class.java))
            .getRunningServices(Int.MAX_VALUE).firstOrNull { it.service.className == PlaybackService::class.java.name }

    private fun withPlaybackActivity(block: (ActivityScenario<MainActivity>, PlaybackFixture) -> Unit) {
        PlaybackFixture().use { fixture ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { fixture.owner = it }
                block(scenario, fixture)
            }
        }
    }

    /** Owns test bindings and clears playback even when the scenario is stopped or throws. */
    private inner class PlaybackFixture : AutoCloseable {
        var owner: MainActivity? = null
        val activity get() = checkNotNull(owner)
        private val controllers = mutableListOf<ListenableFuture<MediaController>>()

        fun connect(): MediaController {
            val context = test.targetContext
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val pending = MediaController.Builder(context, token).buildAsync()
            controllers.add(pending)
            return pending.get(15, TimeUnit.SECONDS)
        }

        override fun close() {
            try {
                owner?.let { runBlocking { it.playbackCoordinator.restore(PlaybackQueue(), Duration.ZERO) } }
            } finally {
                try {
                    test.runOnMainSync {
                        try {
                            owner?.playbackConnection?.disconnect()
                        } finally {
                            controllers.forEach(MediaController::releaseFuture)
                        }
                    }
                } finally {
                    val context = test.targetContext
                    context.stopService(Intent(context, PlaybackService::class.java))
                    waitFor("production PlaybackService is destroyed after fixture cleanup") {
                        runningPlaybackService() == null
                    }
                }
            }
        }
    }

    /** Prepares Android's Swipe keyguard on instrumentation devices without credentials. */
    private inner class Lockscreen : AutoCloseable {
        private val keyguard = checkNotNull(test.targetContext.getSystemService(KeyguardManager::class.java))
        private val power = checkNotNull(test.targetContext.getSystemService(PowerManager::class.java))
        private val display = checkNotNull(test.targetContext.getSystemService(DisplayManager::class.java))
            .getDisplay(Display.DEFAULT_DISPLAY)
        val showing get() = keyguard.isKeyguardLocked
        val interactive get() = power.isInteractive
        val displayState get() = display.state
        val displayOn get() = interactive && displayState == Display.STATE_ON
        private val initiallyShowing = showing
        private val initiallyInteractive = interactive
        private val initiallyDisabled = disabled()
        private var changedSetting = false

        fun prepare() {
            assertFalse("Use an instrumentation device with no lock-screen credential", keyguard.isDeviceSecure)
            Log.i("SoundScapePlaybackTest", "Initial lock screen disabled=$initiallyDisabled, ${state()}")
            if (initiallyDisabled) {
                changedSetting = true
                setDisabled(false)
            }
            unlock()
            waitFor("interactive and dismissed keyguard before starting audio") { interactive && !showing }
        }

        override fun close() {
            if (keyguard.isDeviceSecure) return
            try {
                if (initiallyShowing && !showing) {
                    shell("input keyevent KEYCODE_SLEEP")
                    waitFor("display sleeps while restoring the original keyguard") { !interactive }
                } else if (!initiallyShowing) {
                    unlock()
                    waitFor("keyguard is dismissed during teardown") { !showing }
                }
            } finally {
                if (changedSetting) setDisabled(initiallyDisabled)
                shell(if (initiallyInteractive) "input keyevent KEYCODE_WAKEUP" else "input keyevent KEYCODE_SLEEP")
            }
            waitFor("initial display and keyguard states are restored") {
                interactive == initiallyInteractive && showing == initiallyShowing
            }
        }

        fun state() = "interactive=$interactive, displayState=$displayState, keyguardShowing=$showing, " +
            "deviceLocked=${keyguard.isDeviceLocked}"

        private fun unlock() {
            shell("input keyevent KEYCODE_WAKEUP")
            waitFor("interactive display before dismissing keyguard") { interactive }
            shell("wm dismiss-keyguard")
        }

        private fun disabled(): Boolean {
            val result = shell("locksettings get-disabled 2>&1").trim()
            return checkNotNull(result.toBooleanStrictOrNull()) { "Cannot read lock-screen setting: $result" }
        }

        private fun setDisabled(disabled: Boolean) {
            val result = shell("locksettings set-disabled $disabled 2>&1")
            check(disabled() == disabled) { "Cannot set lock-screen disabled=$disabled: $result" }
        }
    }

    private fun playbackDiagnostics(
        lockscreen: Lockscreen,
        controller: MediaController,
        playback: PlaybackCoordinator,
    ): String {
        var playerState = ""
        test.runOnMainSync {
            playerState = "connected=${controller.isConnected}, position=${controller.currentPosition}, " +
                "isPlaying=${controller.isPlaying}, playWhenReady=${controller.playWhenReady}, " +
                "suppression=${controller.playbackSuppressionReason}, issue=${playback.state.value.issue}"
        }
        val focus = shell("dumpsys audio").substringAfter("Audio Focus stack entries", "")
            .lineSequence().drop(1).takeWhile(String::isNotBlank).joinToString(" ")
        return "${lockscreen.state()}, foreground=${foregroundPlaybackService()}, $playerState, audioFocus=$focus"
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

    private fun waitFor(
        label: String,
        timeout: Long = 15_000,
        diagnostics: () -> String = { "" },
        condition: () -> Boolean,
    ) {
        val end = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < end) {
            var done = false
            test.runOnMainSync { done = condition() }
            if (done) return
            SystemClock.sleep(100)
        }
        error("Timed out waiting for $label. ${diagnostics()}")
    }

    companion object {
        private val STORED_TRACK = UUID.fromString("a6aa2046-1ff3-4a2a-90f1-de2480348e79")
    }
}

internal fun writePcmFixture(file: File, durationSeconds: Int = 8) {
    val sampleRate = 16_000
    val bytesPerSample = 2
    val dataSize = sampleRate * bytesPerSample * durationSeconds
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
