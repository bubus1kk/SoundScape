package com.soundscape.app.presentation.map

import androidx.lifecycle.ViewModelStore
import com.soundscape.app.core.domain.model.DeviceAccess
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.DiscoveryDeviceAccess
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.core.domain.repository.ShakeGestureSource
import com.soundscape.app.core.domain.repository.MusicPlaceRepository
import com.soundscape.app.core.domain.repository.RandomSource
import com.soundscape.app.core.domain.usecase.DiscoverRandomPlaceTrackUseCase
import com.soundscape.app.core.domain.usecase.GetNearbyPlacesUseCase
import com.soundscape.app.core.domain.usecase.ShakeDiscoveryUseCase
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import com.soundscape.app.core.domain.model.CachedPage
import com.soundscape.app.core.domain.model.CachedPageState
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoBounds
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.repository.PlaceCards
import com.soundscape.app.core.domain.repository.VisiblePlacesCache
import com.soundscape.app.core.domain.usecase.GetVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.ObserveVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.RefreshVisiblePlacesUseCase
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val motion = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val first = requireNotNull(MapViewport(10.0, 10.0, 15.0, 15.0).queryBounds())
    private val second = requireNotNull(MapViewport(30.0, 30.0, 35.0, 35.0).queryBounds())

    @Before fun setup() { Dispatchers.setMain(dispatcher) }

    @After fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test fun debouncesAndDoesNotLoadUnchangedBounds() = runTest(dispatcher) {
        val source = Source()
        val model = model(source)
        model.onCameraIdle(first)
        advanceTimeBy(120)
        model.onCameraIdle(second)
        advanceTimeBy(299)
        runCurrent()
        assertTrue(source.reads.isEmpty())
        model.onCameraIdle(second)
        advanceTimeBy(1)
        runCurrent()
        model.onCameraMove()
        model.onCameraIdle(second)
        advanceTimeBy(310)
        runCurrent()
        assertEquals(listOf(second to PageRequest(100, 0)), source.reads)
    }

    @Test fun movingCancelsAnInFlightAreaAndDoesNotPublishItsResult() = runTest(dispatcher) {
        val oldPlace = place(MapPlaceKind.CITY)
        val currentPlace = place(MapPlaceKind.PIN)
        val gate = CompletableDeferred<DomainResult<Page<MapPlace>>>()
        val source = Source().apply {
            read = { bounds, _ ->
                if (bounds == first) gate.await() else DomainResult.Success(Page(listOf(currentPlace), false))
            }
        }
        val model = model(source)
        model.onCameraIdle(first)
        advanceTimeBy(300)
        runCurrent()
        model.onCameraMove()
        gate.complete(DomainResult.Success(Page(listOf(oldPlace), false)))
        model.onCameraIdle(second)
        runCurrent()
        assertTrue(model.state.value.places.isEmpty())
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf(currentPlace), model.state.value.places)
    }

    @Test fun limitsPagesDeduplicatesUuidAndSelectsAnObjectWithoutPlaylist() = runTest(dispatcher) {
        val city = place(MapPlaceKind.CITY)
        val pin = place(MapPlaceKind.PIN)
        val source = Source().apply {
            read = { _, page -> DomainResult.Success(Page(
                if (page.offset == 0) listOf(city) else listOf(city, pin), true,
            )) }
        }
        val model = model(source)
        model.onCameraIdle(first)
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf(0, 100, 200), source.reads.map { it.second.offset })
        assertEquals(listOf(city, pin), model.state.value.places)
        assertTrue(model.state.value.partial)
        model.select(pin.id)
        assertEquals(pin, model.state.value.selected)
        assertNull(model.state.value.selected?.playlistId)
        model.select(null)
        assertNull(model.state.value.selected)
    }

    @Test fun distinguishesInitialBackgroundAndRetryAndKeepsMarkersUntilReplacement() = runTest(dispatcher) {
        val oldCity = place(MapPlaceKind.CITY)
        val newCity = place(MapPlaceKind.CITY)
        val source = Source()
        val vm = model(source)
        source.read = { _, _ -> DomainResult.Success(Page(listOf(oldCity), false)) }
        vm.onCameraIdle(first)
        assertEquals(MapPlacesLoad.Initial, vm.state.value.load)
        advanceTimeBy(300)
        runCurrent()

        source.cache = CachedPage(Page(listOf(newCity), false), Instant.EPOCH)
        val gate = CompletableDeferred<Unit>()
        source.read = { _, _ ->
            gate.await()
            DomainResult.Failure(DomainError.Network)
        }
        vm.onCameraMove()
        vm.onCameraIdle(second)
        advanceTimeBy(300)
        runCurrent()
        assertEquals(MapPlacesLoad.Background, vm.state.value.load)
        assertEquals(listOf(oldCity), vm.state.value.places)
        gate.complete(Unit)
        runCurrent()
        assertEquals(DomainError.Network, vm.state.value.error)
        assertEquals(listOf(newCity), vm.state.value.places)

        vm.retry()
        assertEquals(MapPlacesLoad.Retry, vm.state.value.load)
        runCurrent()
        assertEquals(3, source.reads.size)
    }

    @Test fun keepsCachedPlacesWhenRefreshFailsAndSkipsWorldBounds() = runTest(dispatcher) {
        val city = place(MapPlaceKind.CITY)
        val page = Page(listOf(city), false)
        val source = Source().apply {
            cache = CachedPage(page, Instant.EPOCH)
            read = { _, _ -> DomainResult.Success(page) }
        }
        val model = model(source)
        model.onCameraIdle(first)
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf(city), model.state.value.places)
        assertEquals(DomainError.Network, model.state.value.error)
        assertFalse(model.state.value.loading)
        model.onCameraIdle(null)
        assertTrue(model.state.value.needsZoom)
        assertTrue(model.state.value.places.isEmpty())
        assertEquals(1, source.reads.size)
    }

    @Test fun discoveryKeepsTheChosenPlaceAndTrackAfterViewportChanges() = runTest(dispatcher) {
        val source = Source()
        val city = place(MapPlaceKind.CITY)
        source.candidates = { DomainResult.Success(Page(listOf(city), false)) }
        val model = model(source)
        model.discovery.chooseRandomPlace()
        runCurrent()
        val flight = model.discovery.randomPlace.value as RandomPlace.Flight
        assertEquals(city, flight.place)
        assertEquals(source.track, flight.track)
        assertNull(model.state.value.selected)
        model.discovery.finishRandomFlight(flight, arrived = true)
        model.onCameraIdle(second)
        advanceTimeBy(300)
        runCurrent()
        assertEquals(city, model.state.value.selected)
        assertEquals(source.track, model.state.value.discoveryTrack)
    }

    @Test fun discoveryCoalescesRepeatedTapsAndRetriesNetworkFailure() = runTest(dispatcher) {
        val source = Source()
        source.candidates = { DomainResult.Failure(DomainError.Network) }
        val model = model(source)
        repeat(3) { model.discovery.chooseRandomPlace() }
        runCurrent()
        assertEquals(RandomPlace.Failed, model.discovery.randomPlace.value)
        assertEquals(1, source.discoveryReads)
        val pin = place(MapPlaceKind.PIN)
        source.candidates = { DomainResult.Success(Page(listOf(pin), false)) }
        model.discovery.chooseRandomPlace()
        runCurrent()
        val flight = model.discovery.randomPlace.value as RandomPlace.Flight
        assertEquals(pin, flight.place)
        model.discovery.finishRandomFlight(flight, arrived = false)
        assertNull(model.state.value.selected)
    }

    @Test fun discoveryReportsAnEmptyPublishedPage() = runTest(dispatcher) {
        val source = Source()
        val model = model(source)
        model.discovery.chooseRandomPlace()
        runCurrent()
        assertEquals(RandomPlace.Empty, model.discovery.randomPlace.value)
        assertEquals(1, source.discoveryReads)
        assertTrue(source.reads.isEmpty())
    }

    @Test fun motionOnlyRunsWhenCollectedAndEnabledAndIgnoresAnUnfinishedFlight() = runTest(dispatcher) {
        val source = Source()
        val city = place(MapPlaceKind.CITY)
        source.candidates = { DomainResult.Success(Page(listOf(city), false)) }
        val model = model(source)
        val accepted = mutableListOf<HapticEffect>()
        motion.tryEmit(Unit)
        val disabled = backgroundScope.launch {
            model.discovery.collectShakes(DiscoveryPreferences(shakeEnabled = false)) {
                accepted += HapticEffect.Medium
            }
        }
        runCurrent()
        motion.tryEmit(Unit)
        runCurrent()
        assertTrue(accepted.isEmpty())
        assertTrue(disabled.isCompleted)

        val active = backgroundScope.launch {
            model.discovery.collectShakes(DiscoveryPreferences()) { accepted += HapticEffect.Medium }
        }
        runCurrent()
        motion.tryEmit(Unit)
        runCurrent()
        motion.tryEmit(Unit)
        runCurrent()
        assertEquals(listOf(HapticEffect.Medium), accepted)
        assertEquals(1, source.discoveryReads)
        active.cancel()
        val flight = model.discovery.randomPlace.value as RandomPlace.Flight
        model.discovery.finishRandomFlight(flight, arrived = false)
        motion.tryEmit(Unit)
        runCurrent()
        assertEquals(1, source.discoveryReads)
    }

    @Test fun shakeUsesCurrentSettingsAndConfirmsBeforeFailedRandomSearchCompletes() = runTest(dispatcher) {
        val waiting = CompletableDeferred<DomainResult<Page<MapPlace>>>()
        val source = Source().apply { candidates = { waiting.await() } }
        val savedPreferences = MutableStateFlow(DiscoveryPreferences(shakeEnabled = false, hapticsEnabled = false))
        val settings = object : DiscoverySettings {
            override val preferences = savedPreferences
            override suspend fun update(preferences: DiscoveryPreferences) = error("Unexpected update")
            override suspend fun setHapticsEnabled(enabled: Boolean) = error("Unexpected update")
        }
        val device = MutableStateFlow(DeviceAccess.UNAVAILABLE)
        val model = model(source, settings = settings, shakeAccess = device)
        var allowed = true
        var accepted = 0
        backgroundScope.launch {
            model.discovery.collectShakes(DiscoveryPreferences(), { allowed }) { accepted++ }
        }
        runCurrent()
        motion.emit(Unit)
        runCurrent()
        savedPreferences.value = savedPreferences.value.copy(shakeEnabled = true)
        motion.emit(Unit)
        runCurrent()
        device.value = DeviceAccess.AVAILABLE
        allowed = false
        motion.emit(Unit)
        runCurrent()
        assertEquals(0, accepted)
        assertEquals(0, source.discoveryReads)

        allowed = true
        motion.emit(Unit)
        runCurrent()
        assertEquals(1, accepted)
        assertEquals(RandomPlace.Loading, model.discovery.randomPlace.value)
        waiting.complete(DomainResult.Failure(DomainError.Server))
        runCurrent()
        assertEquals(RandomPlace.Failed, model.discovery.randomPlace.value)
        model.discovery.dismissRandomNotice()
        assertEquals(RandomPlace.Idle, model.discovery.randomPlace.value)
        assertEquals(1, accepted)
    }

    @Test fun deniedLocationDoesNotReachNearbyRepositoryAndPreservesManualMap() = runTest(dispatcher) {
        val source = Source()
        val model = model(source)
        model.loadNearby()
        runCurrent()
        assertEquals(NearbyPlaces.Failed(DomainError.LocationPermissionDenied), model.discovery.nearbyPlaces.value)
        assertEquals(0, source.nearbyReads)
        model.onCameraIdle(first)
        advanceTimeBy(300)
        runCurrent()
        assertEquals(1, source.reads.size)
    }

    @Test fun shakeResumesAfterNearbyShowsTheEmptyResultBanner() = runTest(dispatcher) {
        val source = Source()
        val fix = CompletableDeferred<DomainResult<GeoPoint>>()
        val model = model(source, location = { fix.await() })
        var accepted = 0
        backgroundScope.launch { model.discovery.collectShakes(DiscoveryPreferences()) { accepted++ } }
        model.loadNearby()
        runCurrent()
        motion.emit(Unit)
        runCurrent()
        assertEquals(0, accepted)
        assertEquals(NearbyPlaces.Loading, model.discovery.nearbyPlaces.value)

        fix.complete(GeoPoint.create(10.0, 10.0))
        runCurrent()
        assertEquals(NearbyPlaces.Results(emptyList(), false), model.discovery.nearbyPlaces.value)
        motion.emit(Unit)
        runCurrent()
        assertEquals(1, accepted)
        assertEquals(NearbyPlaces.Idle, model.discovery.nearbyPlaces.value)
        assertEquals(RandomPlace.Empty, model.discovery.randomPlace.value)
    }

    @Test fun editorialFlightAndCardDoNotWaitForMusicOnEitherEntryPoint() = runTest(dispatcher) {
        val city = place(MapPlaceKind.CITY).copy(isEditorialCity = true)
        val link = CompletableDeferred<DomainResult<List<Track>>>()
        val source = Source().apply {
            candidates = { DomainResult.Success(Page(listOf(city), false)) }
            linked = { link.await() }
        }
        val model = model(source)
        model.discovery.chooseRandomPlace()
        runCurrent()
        val flight = model.discovery.randomPlace.value as RandomPlace.Flight
        assertNull(flight.track)
        model.discovery.finishRandomFlight(flight, arrived = true)
        assertEquals(city, model.state.value.selected)
        assertNull(model.discovery.music.state.value?.result)
        link.complete(DomainResult.Success(emptyList()))
        runCurrent()
        assertEquals(DomainResult.Success<Track?>(null), model.discovery.music.state.value?.result)

        model.select(null)
        source.linked = { kotlinx.coroutines.awaitCancellation() }
        var pulses = 0
        backgroundScope.launch { model.discovery.collectShakes(DiscoveryPreferences()) { pulses++ } }
        runCurrent()
        motion.emit(Unit)
        runCurrent()
        val shakeFlight = model.discovery.randomPlace.value as RandomPlace.Flight
        model.discovery.finishRandomFlight(shakeFlight, arrived = true)
        assertEquals(city, model.state.value.selected)
        assertEquals(1, pulses)
        advanceTimeBy(15_001)
        runCurrent()
        assertEquals(DomainResult.Failure(DomainError.Timeout), model.discovery.music.state.value?.result)
        assertEquals(city, model.state.value.selected)
    }

    @Test fun failedMusicAndLateResultsDoNotCloseOrReplaceEditorialCards() = runTest(dispatcher) {
        val city = place(MapPlaceKind.CITY).copy(isEditorialCity = true)
        val source = Source().apply {
            candidates = { DomainResult.Success(Page(listOf(city), false)) }
            linked = { DomainResult.Failure(DomainError.Server) }
        }
        val model = model(source)
        model.discovery.chooseRandomPlace()
        runCurrent()
        val flight = model.discovery.randomPlace.value as RandomPlace.Flight
        model.discovery.finishRandomFlight(flight, arrived = true)
        assertEquals(city, model.state.value.selected)
        assertEquals(DomainResult.Failure(DomainError.Server), model.discovery.music.state.value?.result)
        model.select(null)
        assertNull(model.discovery.music.state.value)
    }

    @Test fun cancellingNearbyDiscardsItsResultAndPreservesManualMap() = runTest(dispatcher) {
        val source = Source()
        val fix = CompletableDeferred<DomainResult<GeoPoint>>()
        val model = model(source, location = { fix.await() })
        model.loadNearby()
        runCurrent()
        assertEquals(NearbyPlaces.Loading, model.discovery.nearbyPlaces.value)
        model.discovery.dismissNearby()
        fix.complete(GeoPoint.create(0.0, 0.0))
        runCurrent()
        assertEquals(NearbyPlaces.Idle, model.discovery.nearbyPlaces.value)
        assertEquals(0, source.nearbyReads)
    }

    @Test fun selectingCityReadsOnlyItsPublishedDetailAndKeepsItDuringViewportUpdates() = runTest(dispatcher) {
        val city = place(MapPlaceKind.CITY)
        val playlist = UUID.randomUUID()
        val source = Source().apply { read = { _, _ -> DomainResult.Success(Page(listOf(city), false)) } }
        val cards = object : PlaceCards {
            override suspend fun getPlace(id: UUID): DomainResult<MusicPlace> {
                assertEquals(city.id, id)
                return DomainResult.Success(MusicPlace(id, city.title, city.coordinates, playlistId = playlist))
            }
        }
        val vm = model(source, cards)
        vm.onCameraIdle(first)
        advanceTimeBy(300)
        runCurrent()
        vm.select(city.id)
        runCurrent()
        assertEquals(playlist, vm.state.value.selected?.playlistId)
        assertEquals(RandomPlace.Idle, vm.discovery.randomPlace.value)

        vm.onCameraIdle(second)
        advanceTimeBy(300)
        runCurrent()
        assertEquals(playlist, vm.state.value.selected?.playlistId)
    }

    @Test fun selectingPublicPinDoesNotResolveMusicOrStartDiscovery() = runTest(dispatcher) {
        val pin = place(MapPlaceKind.PIN)
        val source = Source().apply { read = { _, _ -> DomainResult.Success(Page(listOf(pin), false)) } }
        val vm = model(source)
        vm.onCameraIdle(first)
        advanceTimeBy(300)
        runCurrent()
        vm.select(pin.id)
        runCurrent()

        assertEquals(pin, vm.state.value.selected)
        assertEquals(null, vm.state.value.discoveryTrack)
        assertEquals(RandomPlace.Idle, vm.discovery.randomPlace.value)
    }

    @Test fun opensSearchPlaceByIdWithoutLoadingViewport() = runTest(dispatcher) {
        val source = Source()
        val selected = place(MapPlaceKind.CITY)
        val officialPlaylist = UUID.randomUUID()
        val cards = object : PlaceCards {
            override suspend fun getPlace(id: UUID): DomainResult<MusicPlace> {
                assertEquals(selected.id, id)
                return DomainResult.Success(MusicPlace(id, selected.title, selected.coordinates,
                    playlistId = officialPlaylist))
            }
        }
        val vm = model(source, cards)
        vm.openCity(selected.id)
        assertEquals(officialPlaylist, vm.state.value.selected?.playlistId)
        assertEquals(selected.id, (vm.discovery.randomPlace.value as RandomPlace.Flight).place.id)
        assertTrue(source.reads.isEmpty())
    }

    private fun model(
        source: Source, cards: PlaceCards? = null,
        settings: DiscoverySettings? = null,
        shakeAccess: kotlinx.coroutines.flow.Flow<DeviceAccess> = flowOf(DeviceAccess.AVAILABLE),
        location: suspend () -> DomainResult<GeoPoint> = { DomainResult.Failure(DomainError.LocationPermissionDenied) },
    ) = MapViewModel(
        GetVisiblePlacesUseCase(source), ObserveVisiblePlacesUseCase(source),
        RefreshVisiblePlacesUseCase(source), cards,
        nearby = GetNearbyPlacesUseCase(object : com.soundscape.app.core.domain.repository.LocationProvider {
            override suspend fun currentLocation() = location()
        }, source),
        shake = ShakeDiscoveryUseCase(DiscoverRandomPlaceTrackUseCase(source, object : RandomSource {
            override fun nextIndex(upperBoundExclusive: Int) = DomainResult.Success(0)
        })),
        settings = settings, motion = object : ShakeGestureSource { override val events = motion },
        deviceAccess = object : DiscoveryDeviceAccess {
            override val locationAccess = flowOf(DeviceAccess.PERMISSION_REQUIRED)
            override val shakeAccess: kotlinx.coroutines.flow.Flow<DeviceAccess> = shakeAccess
        },
    ).also { store.put("map", it) }

    private fun place(kind: MapPlaceKind) = MapPlace(UUID.randomUUID(), kind, "Place",
        (GeoPoint.create(10.0, 10.0) as DomainResult.Success).value)

    private class Source : MusicPlaceRepository, VisiblePlacesCache {
        val track = Track(UUID.randomUUID(), "Recording", "Artist", 30.seconds, TrackAvailability.EXTERNAL_ONLY)
        var discoveryReads = 0
        var nearbyReads = 0
        var candidates: suspend () -> DomainResult<Page<MapPlace>> = { DomainResult.Success(Page(emptyList(), false)) }
        var linked: suspend () -> DomainResult<List<Track>> = { DomainResult.Success(listOf(track)) }

        override suspend fun getDiscoveryCandidates(page: PageRequest): DomainResult<Page<MapPlace>> {
            discoveryReads++
            return candidates()
        }

        override suspend fun getDiscoveryTracks(placeId: UUID, kind: MapPlaceKind) = linked()

        override suspend fun getNearby(
            center: GeoPoint, radiusMeters: Int, page: PageRequest,
        ): DomainResult<Page<MapPlace>> {
            nearbyReads++
            return DomainResult.Success(Page(emptyList(), false))
        }

        val reads = mutableListOf<Pair<GeoBounds, PageRequest>>()
        var cache: CachedPage<MapPlace>? = null
        var read: suspend (GeoBounds, PageRequest) -> DomainResult<Page<MapPlace>> =
            { _, _ -> DomainResult.Success(Page(emptyList(), false)) }

        override suspend fun getVisible(bounds: GeoBounds, page: PageRequest): DomainResult<Page<MapPlace>> {
            reads += bounds to page
            return read(bounds, page)
        }

        override fun observe(bounds: GeoBounds, page: PageRequest) = flowOf(CachedPageState(cache))

        override suspend fun refresh(bounds: GeoBounds, page: PageRequest) = DomainResult.Failure(DomainError.Network)
    }
}
