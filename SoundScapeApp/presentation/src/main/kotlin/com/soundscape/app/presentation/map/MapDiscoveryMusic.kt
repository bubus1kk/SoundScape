package com.soundscape.app.presentation.map

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

internal data class DiscoveryMusic(val place: MapPlace, val result: DomainResult<Track?>? = null) {
    val track get() = (result as? DomainResult.Success)?.value
}

internal class MapDiscoveryMusic(private val scope: CoroutineScope) {
    private var pending: Job? = null
    private val current = MutableStateFlow<DiscoveryMusic?>(null)
    val state = current.asStateFlow()

    fun load(place: MapPlace, read: suspend () -> DomainResult<Track?>, trace: (String) -> Unit) {
        cancel()
        val loading = DiscoveryMusic(place)
        current.value = loading
        pending = scope.launch {
            val start = TimeSource.Monotonic.markNow()
            trace("MusicLoadingStarted")
            val result = withTimeoutOrNull(MUSIC_TIMEOUT_MS) { read() } ?: DomainResult.Failure(DomainError.Timeout)
            if (current.value === loading) current.value = loading.copy(result = result)
            val duration = start.elapsedNow().inWholeMilliseconds
            trace("MusicLoadingFinished outcome=${result.javaClass.simpleName} durationMs=$duration")
        }
    }

    fun cancel() {
        pending?.cancel()
        pending = null
        current.value = null
    }

    private companion object {
        const val MUSIC_TIMEOUT_MS = 15_000L
    }
}
