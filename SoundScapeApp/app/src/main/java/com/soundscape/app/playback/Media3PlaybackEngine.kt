package com.soundscape.app.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.PlaybackIssue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import java.net.HttpURLConnection.HTTP_FORBIDDEN
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.net.HttpURLConnection.HTTP_UNAUTHORIZED
import java.time.Clock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val HTTP_CLIENT_ERROR_MIN = 400
private const val HTTP_CLIENT_ERROR_MAX = 499
private const val HTTP_SERVER_ERROR_MIN = 500
private const val HTTP_SERVER_ERROR_MAX = 599
private const val HTTP_TOO_MANY_REQUESTS = 429

@UnstableApi
internal class Media3PlaybackEngine(
    private val player: ExoPlayer,
    private val cacheKey: (PlaybackSource.InApp) -> String? = { null },
) : PlaybackEngine, Player.Listener {
    private var focusLost = false
    override val occurrence get() = player.currentMediaItem?.mediaId?.let(UUID::fromString)
    override val positionMs get() = player.currentPosition.coerceAtLeast(0)
    override val durationMs get() = player.duration.takeIf { it >= 0 }
    override val requested get() = player.playWhenReady
    override val status get() = when {
        player.isPlaying -> PlaybackStatus.PLAYING
        player.playbackState == Player.STATE_ENDED -> PlaybackStatus.ENDED
        requested && player.playbackState == Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
        else -> PlaybackStatus.PAUSED
    }
    override val failure get() = player.playerError?.toFailure()
        ?: PlaybackFailure(DomainError.PlaybackUnavailable, PlaybackIssue.AUDIO_FOCUS).takeIf { focusLost }

    override fun load(id: UUID, track: PlaybackTrack, source: PlaybackSource.InApp, positionMs: Long) {
        focusLost = false
        val metadata = MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()
        val item = MediaItem.Builder().setMediaId(id.toString()).setUri(source.streamUri.toString())
            .setCustomCacheKey(cacheKey(source)).setMediaMetadata(metadata).build()
        player.setMediaItem(item, positionMs)
        player.prepare()
        player.play()
    }

    override fun clear() {
        focusLost = false
        player.pause()
        player.clearMediaItems()
        player.stop()
    }

    override fun play() {
        focusLost = false
        player.play()
    }

    override fun pause() {
        player.pause()
    }

    override fun seek(positionMs: Long) {
        player.seekTo(positionMs)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        focusLost = !playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
    }
}

@UnstableApi
internal class PlaybackLoadPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorInfo): Long {
        val code = loadErrorInfo.exception.response()?.responseCode
        return if (code != null && code in HTTP_CLIENT_ERROR_MIN..HTTP_CLIENT_ERROR_MAX) C.TIME_UNSET
        else super.getRetryDelayMsFor(loadErrorInfo)
    }
}

@UnstableApi
private fun Throwable.response(): HttpDataSource.InvalidResponseCodeException? =
    generateSequence(this) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()

@UnstableApi
private fun PlaybackException.toFailure(): PlaybackFailure {
    response()?.let { return it.toFailure() }
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> PlaybackFailure(DomainError.Network)
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> PlaybackFailure(DomainError.Timeout)
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> PlaybackFailure(DomainError.NotFound)
        PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
            PlaybackFailure(DomainError.PlaybackUnavailable, PlaybackIssue.DECODING)
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
            PlaybackFailure(DomainError.PlaybackUnavailable, PlaybackIssue.FORMAT)
        else -> PlaybackFailure(DomainError.PlaybackUnavailable, PlaybackIssue.PLAYER)
    }
}

@UnstableApi
private fun HttpDataSource.InvalidResponseCodeException.toFailure() = httpPlaybackFailure(responseCode, headerFields)

internal fun httpPlaybackFailure(status: Int, headers: Map<String, List<String>>) = when (status) {
    HTTP_UNAUTHORIZED -> PlaybackFailure(DomainError.Unauthenticated, refreshSource = true)
    HTTP_FORBIDDEN -> PlaybackFailure(DomainError.Forbidden, refreshSource = true)
    HTTP_NOT_FOUND -> PlaybackFailure(DomainError.NotFound)
    HTTP_TOO_MANY_REQUESTS -> PlaybackFailure(DomainError.RateLimited(headers.retryAfter()))
    in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX -> PlaybackFailure(DomainError.SourceUnavailable())
    else -> PlaybackFailure(DomainError.PlaybackUnavailable, PlaybackIssue.PLAYER)
}

private fun Map<String, List<String>>.retryAfter(clock: Clock = Clock.systemUTC()): Duration? {
    val value = entries.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
        ?.value?.firstOrNull()?.trim() ?: return null
    val seconds = value.toLongOrNull() ?: runCatching {
        java.time.Duration.between(clock.instant(), ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
            .toInstant()).seconds
    }.getOrNull()
    return seconds?.coerceAtLeast(0)?.seconds
}
