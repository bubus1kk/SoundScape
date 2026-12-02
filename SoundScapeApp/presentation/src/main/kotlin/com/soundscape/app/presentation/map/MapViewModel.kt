package com.soundscape.app.presentation.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoBounds

import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.repository.DiscoveryDeviceAccess
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.core.domain.repository.ShakeGestureSource
import com.soundscape.app.core.domain.repository.PlaceCards
import com.soundscape.app.core.domain.usecase.GetNearbyPlacesUseCase
import com.soundscape.app.core.domain.usecase.GetPublicMusicPinUseCase
import com.soundscape.app.core.domain.usecase.ShakeDiscoveryUseCase
import com.soundscape.app.core.domain.usecase.GetVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.ObserveVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.RefreshVisiblePlacesUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal enum class MapPlacesLoad { Idle, Initial, Background, Retry }

internal data class MapPlacesState(
    val places: List<MapPlace> = emptyList(),
    val selected: MapPlace? = null,
    val discoveryTrack: Track? = null,
    val load: MapPlacesLoad = MapPlacesLoad.Idle,
    val needsZoom: Boolean = false,
    val partial: Boolean = false,
    val error: DomainError? = null,
    val loaded: Boolean = false,
) {
    val loading: Boolean get() = load != MapPlacesLoad.Idle
}

/** Coordinates the viewport, explicit nearby requests and discovery results on the map. */
@HiltViewModel
class MapViewModel @Inject constructor(
    private val getPlaces: GetVisiblePlacesUseCase,
    private val observePlaces: ObserveVisiblePlacesUseCase,
    private val refreshPlaces: RefreshVisiblePlacesUseCase,
    private val placeCards: PlaceCards? = null,
    private val nearby: GetNearbyPlacesUseCase? = null,
    private val shake: ShakeDiscoveryUseCase? = null,
    private val settings: DiscoverySettings? = null,
    private val motion: ShakeGestureSource? = null,
    private val deviceAccess: DiscoveryDeviceAccess? = null,
    private val publicMusicPin: GetPublicMusicPinUseCase? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(MapPlacesState())
    internal val state = mutableState.asStateFlow()
    internal val discovery = MapDiscovery(
        viewModelScope, nearby, shake, settings, motion, deviceAccess,
        { mutableState.value.selected != null },
    ) { place, track ->
        mutableState.value = mutableState.value.copy(selected = place, discoveryTrack = track)
    }
    private var bounds: GeoBounds? = null
    private var completed: GeoBounds? = null
    private var loadingJob: Job? = null

    fun onCameraMove() {
        if (loadingJob?.isActive == true) mutableState.value = mutableState.value.copy(load = MapPlacesLoad.Idle)
        loadingJob?.cancel()
        loadingJob = null
    }

    fun onCameraIdle(area: GeoBounds?) {
        if (area == null) {
            onCameraMove()
            bounds = null
            completed = null
            mutableState.value = mutableState.value.copy(
                places = emptyList(), needsZoom = true, load = MapPlacesLoad.Idle,
            )
        } else if (area != bounds || (completed != area && loadingJob?.isActive != true)) {
            onCameraMove()
            if (area != bounds) completed = null
            bounds = area
            request(area, if (mutableState.value.loaded) MapPlacesLoad.Background else MapPlacesLoad.Initial)
        }
    }

    fun retry() {
        val area = bounds ?: return
        if (loadingJob?.isActive != true) request(area, MapPlacesLoad.Retry)
    }

    fun select(id: UUID?) {
        if (id != null) discovery.cancelRandom()
        val current = mutableState.value
        val results = (discovery.nearbyPlaces.value as? NearbyPlaces.Results)?.places ?: current.places
        mutableState.value = current.copy(selected = results.firstOrNull { it.id == id }, discoveryTrack = null)
    }

    /** Opens an exact public place from search or a music notification. */
    internal suspend fun openCity(
        id: UUID, requirePlaylist: Boolean = false, kind: MapPlaceKind = MapPlaceKind.CITY,
    ) {
        val result = if (kind == MapPlaceKind.PIN) publicMusicPin?.invoke(id) else placeCards?.getPlace(id)
        when (result) {
            is DomainResult.Success -> {
                val city = result.value
                if (requirePlaylist && city.kind == MapPlaceKind.CITY && city.playlistId == null) {
                    discovery.openFlight(RandomPlace.PlaceUnavailable)
                    return
                }
                val place = MapPlace(
                    city.id, city.kind, city.title, city.coordinates, city.description,
                    city.playlistId, city.coverPath,
                )
                mutableState.value = mutableState.value.copy(selected = place, discoveryTrack = null)
                discovery.openFlight(RandomPlace.Flight(place))
            }
            is DomainResult.Failure, null -> discovery.openFlight(RandomPlace.PlaceUnavailable)
        }
    }

    /** Fetches the first server-sorted page after an explicit Nearby action. */
    fun loadNearby() = discovery.loadNearby()

    private fun request(area: GeoBounds, load: MapPlacesLoad) {
        val previous = mutableState.value
        mutableState.value = previous.copy(load = load, needsZoom = false, error = null)
        loadingJob = viewModelScope.launch {
            if (load != MapPlacesLoad.Retry) delay(DEBOUNCE_MS)
            val places = linkedMapOf<UUID, MapPlace>()
            var more = true
            var offset = 0
            var error: DomainError? = null
            while (more && offset < MAX_PAGES * PAGE_SIZE) {
                val page = PageRequest(PAGE_SIZE, offset)
                val cached = observePlaces(area, page).first().cached
                if (cached != null) {
                    if (previous.places.isEmpty()) {
                        val preview = (places.values + cached.page.items).distinctBy(MapPlace::id)
                        publish(preview, load = load)
                    }
                    error = (refreshPlaces(area, page) as? DomainResult.Failure)?.error ?: error
                }
                val result = getPlaces(area, page)
                ensureActive()
                when (result) {
                    is DomainResult.Success -> {
                        result.value.items.forEach { places[it.id] = it }
                        more = result.value.hasMore
                    }
                    is DomainResult.Failure -> {
                        cached?.page?.items?.forEach { places[it.id] = it }
                        error = result.error
                        more = false
                    }
                }
                offset += PAGE_SIZE
            }
            completed = area
            val visible = if (error != null && places.isEmpty()) previous.places else places.values.toList()
            publish(visible, load = MapPlacesLoad.Idle, error = error, partial = more)
        }
    }

    private fun publish(
        places: List<MapPlace>,
        load: MapPlacesLoad,
        error: DomainError? = null,
        partial: Boolean = false,
    ) {
        val current = mutableState.value
        mutableState.value = current.copy(
            places = places, selected = places.firstOrNull { it.id == current.selected?.id } ?: current.selected,
            load = load, error = error, loaded = current.loaded || load == MapPlacesLoad.Idle, partial = partial,
        )
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val MAX_PAGES = 3
        const val DEBOUNCE_MS = 300L
    }
}
