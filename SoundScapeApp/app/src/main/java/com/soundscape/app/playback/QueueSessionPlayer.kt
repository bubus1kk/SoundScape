package com.soundscape.app.playback

import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer.MediaItemData
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.soundscape.app.core.domain.model.RepeatMode
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

@UnstableApi
internal class QueueSessionPlayer(
    player: Player,
    private val coordinator: PlaybackCoordinator,
    private val scope: CoroutineScope,
) : ForwardingSimpleBasePlayer(player) {
    init {
        scope.launch {
            coordinator.state.map { it.queue to it.status }.distinctUntilChanged().collect { invalidateState() }
        }
    }

    override fun getState(): State {
        val real = super.getState()
        val playback = coordinator.state.value
        val queue = playback.queue
        val commands = real.availableCommands.buildUpon()
            .removeAll(COMMAND_CHANGE_MEDIA_ITEMS, COMMAND_SET_MEDIA_ITEM, COMMAND_SET_PLAYLIST_METADATA,
                COMMAND_SEEK_TO_MEDIA_ITEM, COMMAND_SEEK_TO_DEFAULT_POSITION, COMMAND_SEEK_TO_NEXT,
                COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .addIf(COMMAND_SEEK_TO_NEXT, queue.advance() != null)
            .addIf(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, queue.advance() != null)
            .addIf(COMMAND_SEEK_TO_PREVIOUS, queue.previous() != null)
            .addIf(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, queue.previous() != null)
        val state = real.buildUpon().setAvailableCommands(commands.build())
            .setRepeatMode(queue.repeat.toPlayerMode())
            .setShuffleModeEnabled(queue.shuffleOrder != null)
        val entry = queue.current
        val resolving = playback.status == PlaybackStatus.BUFFERING && !real.playWhenReady
        if (entry != null && (player.currentMediaItem?.mediaId != entry.id.toString() || resolving)) {
            val item = entry.id.toString()
            val track = playback.tracks[entry.trackId]
            state.pending(playback, MediaItem.Builder().setMediaId(item).setMediaMetadata(
                MediaMetadata.Builder().setTitle(track?.title).setArtist(track?.artist).build(),
            ).build())
        }
        return state.build()
    }

    private fun State.Builder.pending(playback: PlaybackState, item: MediaItem) {
        // Give the session the selected occurrence while the engine waits for an actual URI.
        val buffering = playback.status == PlaybackStatus.BUFFERING
        setPlaylist(listOf(MediaItemData.Builder(item.mediaId).setMediaItem(item).build()))
        setCurrentMediaItemIndex(0)
        setPlaybackState(if (buffering) STATE_BUFFERING else STATE_IDLE)
        setPlayWhenReady(buffering, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        setContentPositionMs(playback.position.inWholeMilliseconds)
        setPlayerError(null)
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = dispatch {
        if (playWhenReady) coordinator.resume() else coordinator.pause()
    }

    override fun handleStop(): ListenableFuture<*> = dispatch { coordinator.pause() }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> =
        when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> dispatch { coordinator.next() }
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> dispatch { coordinator.previous() }
            else -> dispatch { coordinator.seek(positionMs.coerceAtLeast(0).milliseconds) }
        }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> =
        dispatch { coordinator.setShuffle(shuffleModeEnabled) }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> =
        dispatch { coordinator.setRepeat(repeatMode.toDomainMode()) }

    private fun dispatch(action: suspend () -> Unit): ListenableFuture<*> {
        scope.launch { action() }
        return Futures.immediateVoidFuture()
    }
}

private fun RepeatMode.toPlayerMode() = when (this) {
    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    RepeatMode.ALL -> Player.REPEAT_MODE_ALL
}

private fun Int.toDomainMode() = when (this) {
    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
    else -> RepeatMode.OFF
}
