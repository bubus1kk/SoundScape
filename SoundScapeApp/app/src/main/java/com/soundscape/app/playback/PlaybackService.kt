package com.soundscape.app.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.soundscape.app.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Owns the process-wide ExoPlayer and publishes it through the system media session. */
@AndroidEntryPoint
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    @Inject internal lateinit var coordinator: PlaybackCoordinator
    @Inject internal lateinit var audioCache: PlaybackAudioCache
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var engine: Media3PlaybackEngine
    private lateinit var session: MediaSession

    override fun onCreate() {
        super.onCreate()
        val sourceFactory = DefaultMediaSourceFactory(audioCache.factory())
            .setLoadErrorHandlingPolicy(PlaybackLoadPolicy())
        player = ExoPlayer.Builder(this).setMediaSourceFactory(sourceFactory).build().apply {
            val audio = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
            setAudioAttributes(audio, true)
            setHandleAudioBecomingNoisy(true)
        }
        engine = Media3PlaybackEngine(player) { audioCache.key(it) }
        coordinator.attach(engine)
        player.addListener(engine)
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                coordinator.onEngineEvent()
            }
        })
        val openPlayer = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val activity = PendingIntent.getActivity(this, 0, openPlayer,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, QueueSessionPlayer(player, coordinator, scope))
            .setSessionActivity(activity).build()
        setListener(object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                coordinator.onForegroundDenied()
            }
        })
        addSession(session)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session.takeIf { controllerInfo.packageName == packageName || controllerInfo.isTrusted }

    override fun onTaskRemoved(rootIntent: Intent?) {
        coordinator.checkpoint()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        scope.cancel()
        coordinator.detach(engine)
        session.release()
        player.release()
        super.onDestroy()
    }
}
