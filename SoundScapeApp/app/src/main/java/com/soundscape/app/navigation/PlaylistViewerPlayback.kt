package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.playback.PlaylistPlaybackOrigins
import com.soundscape.app.presentation.playlist.PlaylistOccurrence
import com.soundscape.app.presentation.playlist.PlaylistViewerContent
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URI
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

internal data class PlaylistExternalRequest(val uri: URI, val confirm: Boolean)

@HiltViewModel
internal class PlaylistViewerPlayback @Inject constructor(
    private val player: PlaybackController,
    private val sources: PlaybackSourceResolver,
    private val profile: ProfileSession,
    private val origins: PlaylistPlaybackOrigins,
) : ViewModel() {
    val state = player.state
    private val failed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val failures = failed.asSharedFlow()
    private val external = MutableSharedFlow<PlaylistExternalRequest>(extraBufferCapacity = 1)
    val externalRequests = external.asSharedFlow()
    private var start: Job? = null

    fun play(
        playlist: PlaylistViewerContent,
        selected: PlaylistOccurrence? = null,
        shuffle: Boolean = false,
        allowed: () -> Boolean,
    ) {
        start?.cancel()
        start = viewModelScope.launch {
            if (!allowed()) return@launch
            val result = if (selected != null && selected.availability != TrackAvailability.IN_APP) {
                resolveSelected(selected, allowed)
            } else {
                playQueue(playlist, selected, shuffle)
            }
            if (allowed() && result is DomainResult.Failure) failed.tryEmit(Unit)
        }
    }

    fun enqueue(track: PlaylistOccurrence, next: Boolean, allowed: () -> Boolean) {
        if (track.availability != TrackAvailability.IN_APP) return
        viewModelScope.launch {
            if (!allowed()) return@launch
            val entry = QueueEntry(UUID.randomUUID(), track.id)
            val recording = track.playbackTrack()
            val result = if (next) player.insertNext(entry, recording) else player.append(entry, recording)
            if (allowed() && result is DomainResult.Failure) failed.tryEmit(Unit)
        }
    }

    private suspend fun playQueue(
        playlist: PlaylistViewerContent, selected: PlaylistOccurrence?, shuffle: Boolean,
    ): DomainResult<Unit> {
        val queue = player.state.value
        val active = playlist.currentPosition(queue.queue.currentId)
        val matchingSelection = active != null && (selected == null || selected.position == active)
        val shuffled = active != null && queue.queue.shuffleOrder != null
        return when {
            shuffle && shuffled -> player.setShuffle(false)
            !shuffle && matchingSelection -> when (queue.status) {
                PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING -> player.pause()
                else -> player.resume()
            }
            else -> startPlaylist(playlist, selected, shuffle, shuffled)
        }
    }

    private suspend fun startPlaylist(
        playlist: PlaylistViewerContent, selected: PlaylistOccurrence?, shuffle: Boolean, alreadyShuffled: Boolean,
    ): DomainResult<Unit> {
        val track = selected
            ?: (if (shuffle) playlist.playable.randomOrNull() else playlist.playable.firstOrNull())
        if (track == null || track !in playlist.playable) return DomainResult.Failure(DomainError.NoCandidates)
        val entries = playlist.playable.map { QueueEntry(playlist.occurrenceId(it), it.id) }
        if (!playlist.sharedOnly) origins.record(playlist.id, playlist.title, entries, profile.signInIdentity.value)
        return player.playQueue(
            entries,
            playlist.playable.associate { it.id to it.playbackTrack() },
            playlist.occurrenceId(track),
            shuffle || (selected != null && alreadyShuffled),
        )
    }

    private suspend fun resolveSelected(track: PlaylistOccurrence, allowed: () -> Boolean): DomainResult<Unit> {
        val result = sources.resolve(track.id)
        kotlin.coroutines.coroutineContext.ensureActive()
        if (!allowed()) return DomainResult.Failure(DomainError.Forbidden)
        return when (result) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> handleSource(track, result.value)
        }
    }

    private suspend fun handleSource(track: PlaylistOccurrence, source: PlaybackSource): DomainResult<Unit> {
        if (source.trackId != track.id) return DomainResult.Failure(DomainError.Unexpected)
        return when (source) {
            is PlaybackSource.External -> {
                external.tryEmit(PlaylistExternalRequest(source.uri, confirm = track.availability == null))
                DomainResult.Success(Unit)
            }
            is PlaybackSource.InApp -> if (track.availability == null) player.play(source)
                else DomainResult.Failure(DomainError.PlaybackUnavailable)
        }
    }
}

internal fun PlaylistViewerContent.occurrenceId(track: PlaylistOccurrence): UUID =
    UUID.nameUUIDFromBytes("playlist:$id:$revision:${track.position}:${track.id}".encodeToByteArray())

internal fun PlaylistViewerContent.currentPosition(id: UUID?): Int? =
    id?.let { current -> playable.firstOrNull { occurrenceId(it) == current }?.position }

private fun PlaylistOccurrence.playbackTrack() = PlaybackTrack(id, title, artist, credits)
