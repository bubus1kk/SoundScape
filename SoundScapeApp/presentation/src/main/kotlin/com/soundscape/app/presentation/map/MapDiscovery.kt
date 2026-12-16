package com.soundscape.app.presentation.map

import com.soundscape.app.core.domain.model.DeviceAccess
import com.soundscape.app.core.domain.model.Discovery
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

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
    private val nearbyFocus = Channel<GeoPoint>(Channel.CONFLATED)
    val nearbyFocusRequests = nearbyFocus.receiveAsFlow()
    val discoveryPreferences = settings?.preferences
    private var nearbyJob: Job? = null
    private var randomJob: Job? = null
    val music = MapDiscoveryMusic(scope)
    private var start: TimeSource.Monotonic.ValueTimeMark? = null

    fun openFlight(state: RandomPlace) { random.value = state }

    internal suspend fun prepare() { shake?.prepare() }

    internal fun chooseRandomPlace() { requestDiscovery { useCase, trace -> useCase.randomPlace(trace) } }

    internal suspend fun collectShakes(
        preferences: DiscoveryPreferences, allowed: () -> Boolean = { true }, accepted: () -> Unit,
    ) {
        if (!preferences.shakeEnabled) return
        val source = motion ?: return shakeDebug { "subscription blocked: gesture source unavailable" }
        shakeDebug { "MapDiscovery subscribed" }
        source.events.collect {
            shakeDebug { "gesture delivered to MapDiscovery" }
            val current = discoveryPreferences?.first() ?: preferences
            val access = deviceAccess?.shakeAccess?.first() ?: DeviceAccess.UNAVAILABLE
            val reason = when {
                !current.shakeEnabled -> "shake disabled"
                !allowed() -> "map or lifecycle blocked"
                random.value.busy -> "random discovery busy"
                cardOpen() -> "place card open"
                nearbyState.value.blocksShake -> "nearby request active"
                access != DeviceAccess.AVAILABLE -> "device unavailable"
                else -> null
            }
            if (reason != null) {
                shakeDebug { "gesture rejected: $reason" }
                return@collect
            }
            requestDiscovery("shake", accepted) { useCase, trace ->
                useCase.onShake(current, access, trace)
            }
        }
    }

    private fun requestDiscovery(
        origin: String = "manual",
        accepted: () -> Unit = {},
        search: suspend (ShakeDiscoveryUseCase, (String) -> Unit) -> DomainResult<Discovery?>,
    ) {
        val useCase = shake
        if (useCase == null || random.value.busy) {
            shakeDebug { "$origin discovery rejected: use case unavailable or request in progress" }
            return
        }
        start = TimeSource.Monotonic.markNow()
        if (origin == "shake") trace("GestureAccepted")
        dismissNearby()
        music.cancel()
        random.value = RandomPlace.Loading
        accepted()
        randomJob = scope.launch {
            trace("DiscoveryStarted origin=$origin")
            val result = search(useCase, ::trace)
            ensureActive()
            val outcome = when (result) {
                is DomainResult.Success -> result.value?.let { RandomPlace.Flight(it.place, it.track) }
                    ?: RandomPlace.Empty
                is DomainResult.Failure -> if (result.error == DomainError.NoCandidates) RandomPlace.Empty
                    else RandomPlace.Failed
            }
            random.value = outcome
            if (outcome is RandomPlace.Flight && outcome.place.isEditorialCity) {
                val initiated = start
                music.load(outcome.place, { useCase.loadMusic(outcome.place) }) { event ->
                    if (initiated != null) {
                        shakeDebug { "$event elapsedMs=${initiated.elapsedNow().inWholeMilliseconds}" }
                    }
                }
            } else if (outcome !is RandomPlace.Flight) {
                trace("DiscoveryFinished outcome=${outcome.javaClass.simpleName}")
            }
            shakeDebug {
                val errorType = (result as? DomainResult.Failure)?.error?.javaClass?.simpleName
                "$origin discovery result=${outcome.javaClass.simpleName} error=$errorType"
            }
        }
    }

    internal fun trace(event: String) {
        start?.let { from -> shakeDebug { "$event elapsedMs=${from.elapsedNow().inWholeMilliseconds}" } }
    }

    /** Fetches the first server-sorted page after an explicit Nearby action. */
    fun loadNearby() {
        val useCase = nearby ?: return
        cancelRandom()
        dismissNearby()
        showCard(null, null)
        nearbyState.value = NearbyPlaces.Loading
        nearbyJob = scope.launch {
            val result = useCase(NEARBY_RADIUS_METERS, PageRequest(PAGE_SIZE, 0)) { position ->
                ensureActive()
                nearbyFocus.trySend(position)
            }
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
        nearbyFocus.tryReceive()
    }

    internal fun cancelRandom() {
        randomJob?.cancel()
        randomJob = null
        music.cancel()
        random.value = RandomPlace.Idle
    }

    internal fun finishRandomFlight(flight: RandomPlace.Flight, arrived: Boolean) {
        if (random.value !== flight) return
        if (arrived) {
            showCard(flight.place, flight.track)
            trace("PlaceCardShown")
        } else music.cancel()
        trace("DiscoveryFinished arrived=$arrived")
        shakeDebug { "discovery card opened=$arrived" }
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
