package com.soundscape.app.playback

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.core.domain.model.RepeatMode
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaybackQueueControls
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.presentation.search.SearchPlayback
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URI
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

@HiltViewModel
internal class PlaybackViewModel @Inject constructor(
    private val playback: PlaybackController,
    private val playlists: PlaylistReader,
    private val profile: ProfileSession,
) : ViewModel() {
    val state = playback.state
    private val failed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val playlistFailures = failed.asSharedFlow()
    private var playlist: Job? = null
    private val playlistOrigin = MutableStateFlow<PlaylistPlaybackOrigin?>(null)
    val origin = combine(state, playlistOrigin) { playback, source ->
        source?.title?.takeIf { playback.queue.currentId in source.entries }
    }.distinctUntilChanged()
    val searchState = state.map { current ->
        current.queue.current?.trackId?.let { it to current.searchStatus() }
    }.distinctUntilChanged()

    fun search(hit: SearchHit, openExternal: (URI) -> Unit) {
        val current = state.value
        val external = current.external
        if (current.queue.current?.trackId != hit.id) {
            play(listOf(PlaybackTrack(hit.id, hit.title, hit.subtitle)), 0)
        } else if (external != null) {
            openExternal(external.uri)
        } else {
            toggle()
        }
    }

    fun play(tracks: List<PlaybackTrack>, index: Int) {
        playlist?.cancel()
        viewModelScope.launch { playback.play(tracks, index) }
    }

    fun playPlaylist(id: UUID) {
        playlist?.cancel()
        playlist = viewModelScope.launch {
            profile.restore()
            val identity = profile.signInIdentity.value
            val result = playlists.get(id)
            ensureActive()
            if (identity != profile.signInIdentity.value) return@launch
            val source = (result as? DomainResult.Success)?.value
            val tracks = source?.items.orEmpty().map { item ->
                with(item.track) { PlaybackTrack(this.id, title, artist) }
            }
            if (source == null || tracks.isEmpty()) {
                failed.tryEmit(Unit)
            } else {
                val entries = tracks.map { QueueEntry(UUID.randomUUID(), it.id) }
                playlistOrigin.value = PlaylistPlaybackOrigin(source.title, entries.map(QueueEntry::id).toSet())
                playback.playQueue(entries, tracks.associateBy(PlaybackTrack::id), entries.first().id,
                    shuffle = state.value.queue.shuffleOrder != null)
            }
        }
    }

    fun toggle() {
        playlist?.cancel()
        viewModelScope.launch {
            when (state.value.status) {
                PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING -> playback.pause()
                else -> playback.resume()
            }
        }
    }

    fun skip(forward: Boolean) {
        playlist?.cancel()
        viewModelScope.launch { if (forward) playback.next() else playback.previous() }
    }
    fun seek(positionMs: Long, occurrence: UUID? = null) {
        viewModelScope.launch {
            if (occurrence == null || state.value.queue.currentId == occurrence) {
                playback.seek(positionMs.milliseconds)
            }
        }
    }
    fun select(id: UUID) {
        playlist?.cancel()
        viewModelScope.launch { playback.select(id) }
    }
    fun edit(action: suspend PlaybackQueueControls.() -> Unit) {
        viewModelScope.launch { playback.action() }
    }

    fun enqueue(hit: SearchHit, next: Boolean) {
        val entry = QueueEntry(UUID.randomUUID(), hit.id)
        val track = PlaybackTrack(hit.id, hit.title, hit.subtitle)
        edit { if (next) insertNext(entry, track) else append(entry, track) }
    }
    fun shuffle() { viewModelScope.launch { playback.setShuffle(state.value.queue.shuffleOrder == null) } }
    fun repeat() {
        viewModelScope.launch {
            val modes = RepeatMode.entries
            playback.setRepeat(modes[(state.value.queue.repeat.ordinal + 1) % modes.size])
        }
    }
}

private data class PlaylistPlaybackOrigin(val title: String, val entries: Set<UUID>)

private fun PlaybackState.searchStatus(): SearchPlayback = when {
    external != null -> SearchPlayback.External
    status == PlaybackStatus.PLAYING -> SearchPlayback.Playing
    status == PlaybackStatus.BUFFERING -> SearchPlayback.Loading
    status == PlaybackStatus.FAILED -> SearchPlayback.Failed
    else -> SearchPlayback.Ready
}
