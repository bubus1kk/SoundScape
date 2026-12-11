package com.soundscape.app.presentation.map

import com.soundscape.app.core.domain.model.DeviceAccess
import com.soundscape.app.core.domain.model.Discovery
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.repository.DiscoveryDeviceAccess
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.core.domain.repository.ShakeGestureSource
import com.soundscape.app.core.domain.usecase.GetNearbyPlacesUseCase
import com.soundscape.app.core.domain.usecase.ShakeDiscoveryUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal sealed interface RandomPlace {
    val busy: Boolean get() = this == Loading || this is Flight

    data object Idle : RandomPlace
    data object Loading : RandomPlace
    data object Empty : RandomPlace
    data object Failed : RandomPlace
    data object PlaceUnavailable : RandomPlace
    data class Flight(val place: MapPlace, val track: Track? = null) : RandomPlace
}

internal sealed interface NearbyPlaces {
    data object Idle : NearbyPlaces
    data object Loading : NearbyPlaces
    data class Results(val places: List<MapPlace>, val hasMore: Boolean) : NearbyPlaces
    data class Failed(val error: DomainError) : NearbyPlaces
}

internal fun NearbyPlaces.resultMarkers(): List<MapPlace>? =
    (this as? NearbyPlaces.Results)?.places?.takeIf { it.isNotEmpty() }

/** Maintains the lifecycle and result states for the two device-assisted map actions. */
internal class MapDiscovery(
    private val scope: CoroutineScope,
    private val nearby: GetNearbyPlacesUseCase?,
    private val shake: ShakeDiscoveryUseCase?,
    settings: DiscoverySettings?,
    private val motion: ShakeGestureSource?,
    private val deviceAccess: DiscoveryDeviceAccess?,
    private val cardOpen: () -> Boolean,
    private val showCard: (MapPlace?, Track?) -> Unit,
) {
    private val random = MutableStateFlow<RandomPlace>(RandomPlace.Idle)
    val randomPlace = random.asStateFlow()
    private val nearbyState = MutableStateFlow<NearbyPlaces>(NearbyPlaces.Idle)
    val nearbyPlaces = nearbyState.asStateFlow()
    val discoveryPreferences = settings?.preferences
    private var nearbyJob: Job? = null
    private var randomJob: Job? = null

    fun openFlight(state: RandomPlace) { random.value = state }

    internal fun chooseRandomPlace() = requestDiscovery { it.randomPlace() }

    internal suspend fun collectShakes(preferences: DiscoveryPreferences, accepted: () -> Unit) {
        if (!preferences.shakeEnabled) return
        val source = motion ?: return
        source.events.collect {
            if (random.value.busy || cardOpen() || nearbyState.value == NearbyPlaces.Loading) {
                return@collect
            }
            val access = deviceAccess?.shakeAccess?.first() ?: DeviceAccess.UNAVAILABLE
            if (access == DeviceAccess.AVAILABLE) {
                requestDiscovery { it.onShake(preferences, access) }
                if (preferences.hapticsEnabled) accepted()
            }
        }
    }

    private fun requestDiscovery(
        search: suspend (ShakeDiscoveryUseCase) -> DomainResult<Discovery?>,
    ) {
        val useCase = shake ?: return
        if (random.value.busy) return
        dismissNearby()
        random.value = RandomPlace.Loading
        randomJob = scope.launch {
            val result = search(useCase)
            ensureActive()
            random.value = when (result) {
                is DomainResult.Success -> result.value?.let { RandomPlace.Flight(it.place, it.track) }
                    ?: RandomPlace.Empty
                is DomainResult.Failure -> if (result.error == DomainError.NoCandidates) RandomPlace.Empty
                    else RandomPlace.Failed
            }
        }
    }

    /** Fetches the first server-sorted page after an explicit Nearby action. */
    fun loadNearby() {
        val useCase = nearby ?: return
        cancelRandom()
        dismissNearby()
        showCard(null, null)
        nearbyState.value = NearbyPlaces.Loading
        nearbyJob = scope.launch {
            val result = useCase(NEARBY_RADIUS_METERS, PageRequest(PAGE_SIZE, 0))
            ensureActive()
            nearbyState.value = when (result) {
                is DomainResult.Success -> NearbyPlaces.Results(result.value.items, result.value.hasMore)
                is DomainResult.Failure -> NearbyPlaces.Failed(result.error)
            }
        }
    }

    internal fun dismissNearby() {
        nearbyJob?.cancel()
        nearbyJob = null
        nearbyState.value = NearbyPlaces.Idle
    }

    internal fun cancelRandom() {
        randomJob?.cancel()
        randomJob = null
        random.value = RandomPlace.Idle
    }

    internal fun finishRandomFlight(flight: RandomPlace.Flight, arrived: Boolean) {
        if (random.value !== flight) return
        if (arrived) {
            showCard(flight.place, flight.track)
        }
        random.value = RandomPlace.Idle
    }

    internal fun dismissRandomNotice() {
        if (!random.value.busy) random.value = RandomPlace.Idle
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val NEARBY_RADIUS_METERS = 5_000
    }
}
