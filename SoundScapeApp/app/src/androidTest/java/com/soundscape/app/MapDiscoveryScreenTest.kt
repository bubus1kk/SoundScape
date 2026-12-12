package com.soundscape.app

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
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.DiscoveryDeviceAccess
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.core.domain.repository.MusicPlaceRepository
import com.soundscape.app.core.domain.repository.RandomSource
import com.soundscape.app.core.domain.repository.ShakeGestureSource
import com.soundscape.app.core.domain.repository.VisiblePlacesCache
import com.soundscape.app.core.domain.usecase.DiscoverRandomPlaceTrackUseCase
import com.soundscape.app.core.domain.usecase.GetVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.ObserveVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.RefreshVisiblePlacesUseCase
import com.soundscape.app.core.domain.usecase.ShakeDiscoveryUseCase
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import com.soundscape.app.presentation.haptics.LocalHapticFeedbackController
import com.soundscape.app.presentation.map.MapScreen
import com.soundscape.app.presentation.map.MapViewModel
import com.soundscape.app.presentation.R as PresentationR
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

class MapDiscoveryScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun manualAndShakeFocusThePublicPlaceAndOpenItsCard() {
        val source = DiscoveryFixture()
        val store = ViewModelStore()
        val model = compose.runOnUiThread { source.model().also { store.put("discovery", it) } }
        val feedback = mutableListOf<HapticEffect>()
        try {
            compose.setContent {
                SoundScapeTheme {
                    CompositionLocalProvider(LocalHapticFeedbackController provides HapticFeedbackController {
                        feedback += it
                    }) {
                        MapScreen(apiKey = "", model = model, offline = false, onSearch = {}, onProfile = {},
                            playTrack = { error("Discovery started playback") })
                    }
                }
            }
            compose.waitUntil(10_000) { source.events.subscriptionCount.value == 1 && source.poolReads.get() == 1 }
            val map = requireNotNull(nativeMap())
            compose.onNodeWithContentDescription(text(PresentationR.string.map_random)).performClick()
            compose.onNodeWithText(text(PresentationR.string.map_random_action)).performClick()
            assertCardAndCamera(map, source.places[0])
            compose.onNodeWithText(text(PresentationR.string.map_card_music_loading)).assertIsDisplayed()
            source.music.complete(Unit)
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Fixture track")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Fixture track").assertIsDisplayed()
            assertTrue(feedback.isEmpty())

            compose.onNodeWithContentDescription(text(PresentationR.string.map_card_close)).performClick()
            compose.waitUntil(10_000) { source.events.subscriptionCount.value == 1 }
            assertTrue(source.events.tryEmit(Unit))
            assertCardAndCamera(map, source.places[1])
            compose.onNodeWithText(text(PresentationR.string.map_card_no_playlist)).assertIsDisplayed()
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
        compose.runOnUiThread { findMap(compose.activity.window.decorView)?.getMapAsync { map = it } }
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

private class DiscoveryFixture : MusicPlaceRepository, VisiblePlacesCache, ShakeGestureSource, DiscoveryDeviceAccess,
    DiscoverySettings {
    val places = listOf(place("Париж", 48.86, 2.35), place("Осло", 59.91, 10.75))
    val music = CompletableDeferred<Unit>()
    val revalidations = AtomicInteger()
    val poolReads = AtomicInteger()
    override val events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val shakeAccess = flowOf(DeviceAccess.AVAILABLE)
    override val locationAccess = flowOf(DeviceAccess.PERMISSION_REQUIRED)
    override val preferences = flowOf(DiscoveryPreferences())
    private val track = Track(UUID.randomUUID(), "Fixture track", "Fixture artist", 30.seconds,
        TrackAvailability.EXTERNAL_ONLY)

    fun model(): MapViewModel {
        val random = object : RandomSource {
            private var next = 0
            override fun nextIndex(upperBoundExclusive: Int) =
                DomainResult.Success(if (upperBoundExclusive > 1) next++ else 0)
        }
        return MapViewModel(
            GetVisiblePlacesUseCase(this), ObserveVisiblePlacesUseCase(this), RefreshVisiblePlacesUseCase(this),
            shake = ShakeDiscoveryUseCase(DiscoverRandomPlaceTrackUseCase(this, random)),
            settings = this, motion = this, deviceAccess = this,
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
        if (placeId != places[0].id) return DomainResult.Success(emptyList())
        music.await()
        return DomainResult.Success(listOf(track))
    }
    override suspend fun getVisible(bounds: GeoBounds, page: PageRequest) = DomainResult.Success(Page(places, false))
    override fun observe(bounds: GeoBounds, page: PageRequest) = flowOf(CachedPageState<MapPlace>(null))
    override suspend fun refresh(bounds: GeoBounds, page: PageRequest) = DomainResult.Success(Unit)
    override suspend fun getNearby(center: GeoPoint, radiusMeters: Int, page: PageRequest) = error("GPS was requested")
    override suspend fun update(preferences: DiscoveryPreferences) = error("Unexpected preferences change")
    override suspend fun setHapticsEnabled(enabled: Boolean) = error("Unexpected haptics change")
}

private fun place(title: String, latitude: Double, longitude: Double): MapPlace {
    val point = (GeoPoint.create(latitude, longitude) as DomainResult.Success).value
    return MapPlace(UUID.randomUUID(), MapPlaceKind.CITY, title, point, isEditorialCity = true)
}
