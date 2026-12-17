package com.soundscape.app

import com.soundscape.app.presentation.home.HomeLayout
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.CachedPageState
import com.soundscape.app.core.domain.model.DeviceAccess
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoBounds
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.DiscoveryDeviceAccess
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.core.domain.repository.LocationProvider
import com.soundscape.app.core.domain.repository.MusicPlaceRepository
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.RandomSource
import com.soundscape.app.core.domain.repository.ShakeGestureSource
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import com.soundscape.app.core.domain.repository.VisiblePlacesCache
import com.soundscape.app.core.domain.usecase.DiscoverRandomPlaceTrackUseCase
import com.soundscape.app.core.domain.usecase.GetVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.GetNearbyPlacesUseCase
import com.soundscape.app.core.domain.usecase.GetPublicMusicPinUseCase
import com.soundscape.app.core.domain.usecase.ObserveVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.RefreshVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.ShakeDiscoveryUseCase
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import com.soundscape.app.presentation.haptics.LocalHapticFeedbackController
import com.soundscape.app.presentation.map.MapScreen
import com.soundscape.app.presentation.map.MapAccountViewModel
import com.soundscape.app.presentation.map.MapViewModel
import com.soundscape.app.presentation.R as PresentationR
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

class MapDiscoveryScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun nearbyCentersOnTheFixWithoutShowingALoadingPanel() {
        val source = DiscoveryFixture()
        val position = source.places.last().coordinates
        val store = ViewModelStore()
        val model = compose.runOnUiThread { source.model(position).also { store.put("discovery", it) } }
        try {
            compose.setContent {
                SoundScapeTheme {
                    CompositionLocalProvider(LocalHapticFeedbackController provides HapticFeedbackController {}) {
                        MapScreen(
                            apiKey = "", model = model, offline = false, onSearch = {}, onProfile = {},
                            requestNearby = model::loadNearby,
                        )
                    }
                }
            }
            val map = requireNotNull(nativeMap())
            compose.onNodeWithContentDescription(text(PresentationR.string.map_nearby)).performClick()
            compose.waitUntil(10_000) {
                compose.runOnUiThread {
                    val camera = map.cameraPosition
                    val target = camera.target
                    target != null && kotlin.math.abs(target.latitude - position.latitude) < 0.01 &&
                        kotlin.math.abs(target.longitude - position.longitude) < 0.01 && camera.zoom in 9.0..11.0
                }
            }
            compose.onNodeWithText("Вернуться к карте").assertDoesNotExist()
            source.nearbyResults.complete(Unit)
            val empty = text(PresentationR.string.map_nearby_empty_title)
            compose.waitUntil(10_000) { compose.onAllNodes(hasText(empty)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(empty).assertIsDisplayed()
            compose.onNodeWithText("Вернуться к карте").assertDoesNotExist()
        } finally {
            compose.runOnUiThread { store.clear() }
        }
    }

    @Test fun guestAddPinStillOpensTheSignInAction() {
        val store = ViewModelStore()
        val model = compose.runOnUiThread { DiscoveryFixture().model().also { store.put("discovery", it) } }
        var signIns = 0
        try {
            compose.setContent {
                SoundScapeTheme {
                    CompositionLocalProvider(LocalHapticFeedbackController provides HapticFeedbackController {}) {
                        MapScreen(
                            apiKey = "", model = model, offline = false, onSearch = {}, onProfile = {},
                            onSignIn = { signIns++ },
                            openCoordinatePicker = { error("Guests must be offered the existing sign-in flow") },
                        )
                    }
                }
            }
            compose.onNodeWithContentDescription(text(PresentationR.string.map_add_pin)).performClick()
            compose.onNodeWithText(text(PresentationR.string.map_sign_in)).assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(1, signIns) }
        } finally {
            compose.runOnUiThread { store.clear() }
        }
    }

    @Test fun publicPinOpensMusicAndRequiresSignInForLike() {
        val source = DiscoveryFixture(pin = true)
        val store = ViewModelStore()
        val model = compose.runOnUiThread { source.model().also { store.put("discovery", it) } }
        val accountModel = compose.runOnUiThread { source.accountModel().also { store.put("account", it) } }
        var signIns = 0
        var played: UUID? = null
        source.music.complete(Unit)
        try {
            compose.setContent {
                SoundScapeTheme {
                    MapScreen("", model, false, {}, {}, placeId = source.places.first().id,
                        targetKind = MapPlaceKind.PIN, accountModel = accountModel,
                        onSignIn = { signIns++ }, playPinTrack = { played = it.id })
                }
            }
            compose.waitUntil(15_000) { compose.onAllNodes(hasText("Ночной маршрут")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Ночной маршрут").assertIsDisplayed()
            compose.onNodeWithContentDescription("Нравится").performClick()
            compose.runOnIdle { assertEquals(1, signIns) }
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Fixture track")).fetchSemanticsNodes().isNotEmpty() }
            capturePlace(tablet = false, filename = "SS10-pin.png")
            compose.onNodeWithText("Second fixture track").performScrollTo().assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(null, played)
                assertEquals(1, source.catalogReads.get())
                assertEquals(1, source.pinReads.get())
                assertEquals(0, source.linkedReads.get())
            }
            compose.onNodeWithContentDescription("Слушать музыку места").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(source.track.id, played) }
        } finally {
            compose.runOnUiThread { store.clear() }
        }
    }

    @Test fun manualAndShakeFocusThePublicPlaceAndOpenItsCard() = checkPlace(false)

    @Test fun tabletShowsSamePlaceAndMusic() = checkPlace(true)

    private fun capturePlace(tablet: Boolean, filename: String = "SS10-$tablet.png") {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val path = java.io.File(compose.activity.getExternalFilesDir(null), filename)
        path.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun checkPlace(tablet: Boolean) {
        val source = DiscoveryFixture()
        val store = ViewModelStore()
        val model = compose.runOnUiThread { source.model().also { store.put("discovery", it) } }
        val feedback = mutableListOf<HapticEffect>()
        val artists = ArtistTapProbe(compose)
        try {
            artists.setContent {
                SoundScapeTheme {
                    CompositionLocalProvider(LocalHapticFeedbackController provides HapticFeedbackController {
                        feedback += it
                    }) {
                        MapScreen(apiKey = "", model = model, offline = false, onSearch = {}, onProfile = {},
                            layout = if (tablet) HomeLayout.Tablet else HomeLayout.Portrait,
                            playTrack = { error("Discovery started playback") })
                    }
                }
            }
            compose.waitUntil(10_000) { source.events.subscriptionCount.value == 1 && source.poolReads.get() == 1 }
            val map = requireNotNull(nativeMap())
            compose.onNodeWithContentDescription(text(PresentationR.string.map_random)).performClick()
            compose.onNodeWithText(text(PresentationR.string.map_random_action)).performClick()
            assertCardAndCamera(map, source.places[0])
            compose.onNodeWithText(text(PresentationR.string.map_card_music_loading)).performScrollTo().assertIsDisplayed()
            source.music.complete(Unit)
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Fixture track")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Fixture track").performScrollTo().assertIsDisplayed()
            capturePlace(tablet)
            artists.check(source.track.artist, source.track.id)
            assertTrue(feedback.isEmpty())

            compose.onNodeWithContentDescription(text(PresentationR.string.map_card_close)).performClick()
            compose.waitUntil(10_000) { source.events.subscriptionCount.value == 1 }
            assertTrue(source.events.tryEmit(Unit))
            assertCardAndCamera(map, source.places[1])
            compose.onNodeWithText(text(PresentationR.string.map_card_no_playlist)).performScrollTo().assertIsDisplayed()
            assertEquals(listOf(HapticEffect.Medium), feedback)
            assertEquals(2, source.revalidations.get())
            assertEquals(1, source.poolReads.get())
        } finally {
            compose.runOnUiThread { store.clear() }
        }
    }

    private fun assertCardAndCamera(map: MapLibreMap, place: MapPlace) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(place.title)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(place.title).assertIsDisplayed()
        val target = requireNotNull(compose.runOnUiThread { map.cameraPosition.target })
        assertEquals(place.coordinates.latitude, target.latitude, 0.01)
        assertEquals(place.coordinates.longitude, target.longitude, 0.01)
    }

    private fun nativeMap(): MapLibreMap? {
        var map: MapLibreMap? = null
        compose.waitUntil(10_000) {
            compose.runOnUiThread { findMap(compose.activity.window.decorView) != null }
        }
        compose.runOnUiThread { requireNotNull(findMap(compose.activity.window.decorView)).getMapAsync { map = it } }
        compose.waitUntil(10_000) { compose.runOnUiThread { map != null } }
        return map
    }

    private fun findMap(view: View): MapView? = when (view) {
        is MapView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findMap(view.getChildAt(it)) }
        else -> null
    }

    private fun text(id: Int) = compose.activity.getString(id)
}

internal class DiscoveryFixture(private val populateMap: Boolean = false, private val pin: Boolean = false) : MusicPlaceRepository, VisiblePlacesCache, ShakeGestureSource, DiscoveryDeviceAccess,
    DiscoverySettings {
    private val paris = place("Париж", 48.8566, 2.3522)
    val places = listOf(if (pin) paris.copy(kind = MapPlaceKind.PIN, title = "Ночной маршрут",
        isEditorialCity = false, description = "Ночная прогулка вдоль реки.") else paris,
        place("Осло", 59.91, 10.75))
    val music = CompletableDeferred<Unit>()
    val nearbyResults = CompletableDeferred<Unit>()
    val revalidations = AtomicInteger()
    val poolReads = AtomicInteger()
    val linkedReads = AtomicInteger()
    val catalogReads = AtomicInteger()
    val pinReads = AtomicInteger()
    override val events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val shakeAccess = flowOf(DeviceAccess.AVAILABLE)
    override val locationAccess = flowOf(DeviceAccess.PERMISSION_REQUIRED)
    override val preferences = flowOf(DiscoveryPreferences())
    val track = Track(UUID.randomUUID(), "Fixture track", "Fixture artist", 30.seconds,
        if (pin) TrackAvailability.IN_APP else TrackAvailability.EXTERNAL_ONLY)
    private val pinTracks = listOf(
        TrackMetadata(track.id, track.title, track.artist, track.duration.inWholeMilliseconds),
        TrackMetadata(UUID.randomUUID(), "Second fixture track", track.artist, track.duration.inWholeMilliseconds),
    )
    private val pins = object : MusicPins {
        override suspend fun get(id: UUID): DomainResult<MusicPin> {
            pinReads.incrementAndGet()
            val place = places.first()
            assertEquals(place.id, id)
            return DomainResult.Success(MusicPin(id, UUID.randomUUID(), place.title, place.coordinates,
                pinTracks.map { it.id }, emptyList(), Visibility.PUBLIC, 1, description = place.description))
        }
        override suspend fun listMine(page: PageRequest) = error("Unexpected own pins")
        override suspend fun create(id: UUID, input: MusicPinInput) = error("Unexpected pin creation")
        override suspend fun save(mutation: MutationIdentity, input: MusicPinInput) = error("Unexpected pin save")
        override suspend fun delete(mutation: MutationIdentity) = error("Unexpected pin deletion")
    }

    fun accountModel(): MapAccountViewModel {
        val session = object : ProfileSession {
            override val accountId = MutableStateFlow<UUID?>(null)
            override suspend fun currentUser() = DomainResult.Success(null)
            override suspend fun signIn(email: String, password: String) = error("Unexpected sign-in")
            override suspend fun restore() = Unit
            override suspend fun signOut() = Unit
        }
        val reader = object : TrackMetadataReader {
            override suspend fun read(ids: List<UUID>): DomainResult<List<TrackMetadata>> {
                catalogReads.incrementAndGet()
                assertEquals(pinTracks.map { it.id }, ids)
                return DomainResult.Success(pinTracks.reversed())
            }
        }
        return MapAccountViewModel(session, pins, reader)
    }

    fun model(position: GeoPoint? = null): MapViewModel {
        val random = object : RandomSource {
            private var next = 0
            override fun nextIndex(upperBoundExclusive: Int) =
                DomainResult.Success(if (upperBoundExclusive > 1) next++ else 0)
        }
        return MapViewModel(
            GetVisiblePlacesUseCase(this), ObserveVisiblePlacesUseCase(this), RefreshVisiblePlacesUseCase(this),
            shake = ShakeDiscoveryUseCase(DiscoverRandomPlaceTrackUseCase(this, random)),
            nearby = position?.let {
                GetNearbyPlacesUseCase(object : LocationProvider {
                    override suspend fun currentLocation() = DomainResult.Success(it)
                }, this)
            },
            settings = this, motion = this, deviceAccess = this,
            publicMusicPin = if (pin) GetPublicMusicPinUseCase(pins, this) else null,
        )
    }

    override suspend fun getDiscoveryCandidates(page: PageRequest): DomainResult<Page<MapPlace>> {
        poolReads.incrementAndGet()
        return DomainResult.Success(Page(places, false))
    }
    override suspend fun revalidateDiscoveryCandidate(candidate: MapPlace): DomainResult<MapPlace?> {
        revalidations.incrementAndGet()
        return DomainResult.Success(places.firstOrNull { it.id == candidate.id })
    }
    override suspend fun getDiscoveryTracks(placeId: UUID, kind: MapPlaceKind): DomainResult<List<Track>> {
        linkedReads.incrementAndGet()
        if (placeId != places[0].id) return DomainResult.Success(emptyList())
        music.await()
        return DomainResult.Success(listOf(track))
    }
    val visible = CompletableDeferred<Unit>()
    override suspend fun getVisible(bounds: GeoBounds, page: PageRequest): DomainResult<Page<MapPlace>> {
        visible.complete(Unit)
        return DomainResult.Success(Page(markers, false))
    }
    override fun observe(bounds: GeoBounds, page: PageRequest) = flowOf(CachedPageState<MapPlace>(null))
    private val markers = if (populateMap) places + place("Сен-Дени", 48.9362, 2.3574) else places
    override suspend fun refresh(bounds: GeoBounds, page: PageRequest) = DomainResult.Success(Unit)
    override suspend fun getNearby(center: GeoPoint, radiusMeters: Int, page: PageRequest): DomainResult<Page<MapPlace>> {
        nearbyResults.await()
        return DomainResult.Success(Page(emptyList(), false))
    }
    override suspend fun update(preferences: DiscoveryPreferences) = error("Unexpected preferences change")
    override suspend fun setHapticsEnabled(enabled: Boolean) = error("Unexpected haptics change")
}

private fun place(title: String, latitude: Double, longitude: Double): MapPlace {
    val point = (GeoPoint.create(latitude, longitude) as DomainResult.Success).value
    return MapPlace(UUID.randomUUID(), MapPlaceKind.CITY, title, point, isEditorialCity = true)
}
