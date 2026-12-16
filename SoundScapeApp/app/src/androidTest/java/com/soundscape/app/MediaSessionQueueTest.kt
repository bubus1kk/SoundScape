package com.soundscape.app

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.util.concurrent.ListenableFuture
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.playback.Media3PlaybackEngine
import com.soundscape.app.playback.PlaybackCoordinator
import com.soundscape.app.playback.PlaybackPersistence
import com.soundscape.app.playback.PlaybackSnapshot
import com.soundscape.app.playback.QueueSessionPlayer
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Test

@OptIn(UnstableApi::class)
class MediaSessionQueueTest {
    private val test = InstrumentationRegistry.getInstrumentation()

    @Test
    fun systemNextAndPreviousDecodeDistinctOccurrencesOfTheSameRecording() {
        val context = test.targetContext
        val audio = File.createTempFile("soundscape-queue-", ".wav", context.cacheDir)
        val track = PlaybackTrack(UUID.randomUUID(), "Local queue fixture")
        val scope = MainScope()
        val resolver = object : PlaybackSourceResolver {
            override suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource> =
                DomainResult.Success(PlaybackSource.InApp(trackId, audio.toURI()))
        }
        val store = object : PlaybackPersistence {
            override fun read(): PlaybackSnapshot? = null
            override fun write(snapshot: PlaybackSnapshot?) = Unit
        }
        val playback = PlaybackCoordinator(resolver, Guest(), store, { false }, scope, Dispatchers.IO)
        try {
            writePcmFixture(audio)
            ActivityScenario.launch(ComponentActivity::class.java).use {
                var player: ExoPlayer? = null
                var engine: Media3PlaybackEngine? = null
                var session: MediaSession? = null
                var pending: ListenableFuture<MediaController>? = null
                try {
                    test.runOnMainSync {
                        val createdPlayer = ExoPlayer.Builder(context).build().also { player = it }
                        createdPlayer.setAudioAttributes(AudioAttributes.DEFAULT, true)
                        val createdEngine = Media3PlaybackEngine(createdPlayer).also { engine = it }
                        playback.attach(createdEngine)
                        createdPlayer.addListener(createdEngine)
                        createdPlayer.addListener(object : Player.Listener {
                            override fun onEvents(player: Player, events: Player.Events) = playback.onEngineEvent()
                        })
                        session = MediaSession.Builder(context, QueueSessionPlayer(createdPlayer, playback, scope)).build()
                    }
                    val connection = MediaController.Builder(context, checkNotNull(session).token).buildAsync()
                        .also { pending = it }
                    val controller = connection.get(15, TimeUnit.SECONDS)
                    runBlocking { playback.play(listOf(track, track)) }
                    val ids = playback.state.value.queue.entries.map { row -> row.id }
                    waitFor("first occurrence decoded") {
                        controller.isPlaying && controller.currentPosition > 200 &&
                            controller.currentMediaItem?.mediaId == ids.first().toString()
                    }
                    test.runOnMainSync { controller.seekToNext() }
                    waitFor("system next decodes the duplicate occurrence") {
                        controller.isPlaying && controller.currentPosition > 200 &&
                            controller.currentMediaItem?.mediaId == ids.last().toString()
                    }
                    test.runOnMainSync { controller.seekToPrevious() }
                    waitFor("system previous decodes the original occurrence") {
                        controller.isPlaying && controller.currentPosition > 200 &&
                            controller.currentMediaItem?.mediaId == ids.first().toString()
                    }
                } finally {
                    test.runOnMainSync {
                        try {
                            pending?.let(MediaController::releaseFuture)
                        } finally {
                            scope.cancel()
                            try {
                                engine?.let(playback::detach)
                            } finally {
                                try {
                                    session?.release()
                                } finally {
                                    player?.release()
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            scope.cancel()
            audio.delete()
        }
    }

    private fun waitFor(label: String, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < deadline) {
            var ready = false
            test.runOnMainSync { ready = predicate() }
            if (ready) return
            SystemClock.sleep(50)
        }
        error("Timed out waiting for $label")
    }

    internal class Guest : ProfileSession {
        override val accountId = MutableStateFlow<UUID?>(null)
        override suspend fun restore() = Unit
        override suspend fun signOut() = Unit
        override suspend fun currentUser() = DomainResult.Success(null)
        override suspend fun signIn(email: String, password: String): DomainResult<UserProfile> =
            DomainResult.Failure(DomainError.InvalidCredentials)
    }
}
