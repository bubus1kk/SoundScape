package com.soundscape.app.device

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackMetadata
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URI
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

@HiltViewModel
internal class DiscoveryPlayback @Inject constructor(
    private val playback: PlaybackController,
    private val sources: PlaybackSourceResolver,
    private val profile: ProfileSession,
) : ViewModel() {
    private val failed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val failures = failed.asSharedFlow()
    private val pinFailed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val pinFailures = pinFailed.asSharedFlow()
    private var action: Job? = null

    fun play(track: Track, open: (URI) -> Unit) {
        action?.cancel()
        action = viewModelScope.launch {
            if (track.availability == TrackAvailability.IN_APP) {
                playInApp(PlaybackTrack(track.id, track.title, track.artist))
            } else {
                openVerified(track, open)
            }
        }
    }

    fun playRecent(track: PlaybackTrack) {
        action?.cancel()
        action = viewModelScope.launch { playInApp(track) }
    }

    fun playPinTrack(track: TrackMetadata, open: (URI) -> Boolean) {
        action?.cancel()
        val owner = profile.accountId.value
        val identity = profile.signInIdentity.value
        action = viewModelScope.launch {
            val result = sources.resolve(track.id)
            ensureActive()
            if (owner != profile.accountId.value || identity != profile.signInIdentity.value) return@launch
            val source = (result as? DomainResult.Success)?.value?.takeIf { it.trackId == track.id }
            val started = when (source) {
                is PlaybackSource.InApp -> playback.play(
                    source, PlaybackTrack(track.id, track.title, track.artists, track.credits),
                ) is DomainResult.Success
                is PlaybackSource.External -> open(source.uri)
                null -> false
            }
            if (!started) pinFailed.tryEmit(Unit)
        }
    }

    private suspend fun playInApp(track: PlaybackTrack) {
        if (playback.play(listOf(track)) is DomainResult.Failure) failed.tryEmit(Unit)
    }

    private suspend fun openVerified(track: Track, open: (URI) -> Unit) {
        val identity = profile.signInIdentity.value
        val result = sources.resolve(track.id)
        kotlin.coroutines.coroutineContext.ensureActive()
        if (identity != profile.signInIdentity.value) return
        val source = (result as? DomainResult.Success)?.value as? PlaybackSource.External
        if (source != null && source.trackId == track.id) open(source.uri) else failed.tryEmit(Unit)
    }
}
