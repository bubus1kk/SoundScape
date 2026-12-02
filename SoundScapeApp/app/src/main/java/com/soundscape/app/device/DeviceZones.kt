package com.soundscape.app.device

import android.content.Context
import com.soundscape.app.core.domain.model.DeviceAccess
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.core.domain.repository.PlaceCards
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.usecase.GetNearbyPlacesUseCase
import com.soundscape.app.core.domain.usecase.GetPublicMusicPinUseCase
import com.soundscape.app.core.domain.usecase.UpdateGeofencesUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Refreshes zones from an explicit nearby request and verifies remembered places on foreground entry. */
@Singleton
internal class DeviceZones @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: DiscoverySettings,
    private val nearby: GetNearbyPlacesUseCase,
    private val cards: PlaceCards,
    private val publicPin: GetPublicMusicPinUseCase,
    private val platform: AndroidGeofences,
    private val update: UpdateGeofencesUseCase,
    private val account: ProfileSession,
) {
    private val lock = Mutex()
    val registrationCount = platform.registrationCount

    /** Queries Nearby only on the explicit refresh action in device settings. */
    suspend fun refreshFromLocation(): DomainResult<Unit> = lock.withLock {
        val starting = settings.preferences.first()
        if (!eligible(starting)) return@withLock apply(starting, emptyList())
        account.restore()
        val identity = account.signInIdentity.value
        when (val page = nearby(ZONE_SEARCH_RADIUS, PageRequest(MAX_SERVER_CANDIDATES))) {
            is DomainResult.Success -> {
                val places = selectZones(page.value.items)
                val current = settings.preferences.first()
                if (identity == account.signInIdentity.value) apply(current, places) else apply(current, emptyList())
            }
            is DomainResult.Failure -> page
        }
    }

    /** Revalidates public target IDs without collecting a new location fix. */
    suspend fun reconcile(): DomainResult<Unit> = withContext(Dispatchers.IO) {
        lock.withLock { reconcileLocked() }
    }

    private suspend fun reconcileLocked(): DomainResult<Unit> {
        val initial = settings.preferences.first()
        if (!eligible(initial)) return apply(initial, emptyList())
        val known = platform.rememberedPlaces()
        val identity = account.signInIdentity.value
        val valid = mutableListOf<MusicPlace>()
        for (place in known) {
            val result = if (place.kind == MapPlaceKind.PIN) publicPin(place.id) else cards.getPlace(place.id)
            when (result) {
                is DomainResult.Success -> {
                    val place = result.value
                    if (place.kind == MapPlaceKind.PIN || place.playlistId != null) valid += place
                }
                is DomainResult.Failure -> if (result.error != DomainError.NotFound &&
                    result.error != DomainError.Forbidden) valid += place
            }
        }
        val current = settings.preferences.first()
        return apply(current, valid.takeIf { identity == account.signInIdentity.value }.orEmpty())
    }

    private suspend fun selectZones(candidates: List<MapPlace>): List<MusicPlace> = buildList {
        for (candidate in candidates) {
            if (size == MAX_ACTIVE_ZONES) break
            when (candidate.kind) {
                MapPlaceKind.PIN -> (publicPin(candidate.id) as? DomainResult.Success)?.value?.let { add(it) }
                MapPlaceKind.CITY -> if (candidate.playlistId != null) {
                    add(MusicPlace(
                        candidate.id, candidate.title, candidate.coordinates, playlistId = candidate.playlistId,
                    ))
                }
            }
        }
    }

    private fun eligible(preferences: DiscoveryPreferences) =
        preferences.geofencingEnabled && context.canMonitorPlaces()

    private suspend fun apply(preferences: DiscoveryPreferences, places: List<MusicPlace>) = update(
        preferences,
        if (places.isNotEmpty() && context.canMonitorPlaces()) DeviceAccess.AVAILABLE else DeviceAccess.UNAVAILABLE,
        places,
    )

    private companion object {
        const val ZONE_SEARCH_RADIUS = 50_000
        const val MAX_SERVER_CANDIDATES = 100
    }
}
