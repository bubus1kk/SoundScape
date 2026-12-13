package com.soundscape.app.presentation.map

import androidx.compose.material3.TextButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainError
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.rememberHapticAction
import java.util.UUID
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val NEARBY_PANEL_WIDTH = 0.75f
private const val DISCOVERY_NOTICE_DURATION_MS = 6_000L

@Composable
internal fun PrepareDiscovery(model: MapDiscovery, own: Boolean, offline: Boolean, account: MapAccount?) {
    LaunchedEffect(model, own, offline, account) {
        if (!own && !offline) model.prepare()
    }
}

@Composable
internal fun selectedDiscoveryMusic(model: MapDiscovery, place: MapPlace?): DiscoveryMusic? =
    model.music.state.collectAsStateWithLifecycle().value?.takeIf { it.place === place }

internal fun mapMarkers(
    nearby: NearbyPlaces, viewport: List<MapPlace>, citiesOnly: Boolean, focus: UUID?,
): List<MapPlace> {
    val results = nearby.resultMarkers()
    return (results ?: viewport).filter {
        it.id != focus && (results != null || !citiesOnly || it.kind == MapPlaceKind.CITY)
    }
}

@Composable
internal fun ShakeEffect(model: MapDiscovery, blocked: ShakeBlock?) {
    val shakePreference = remember(model) {
        model.discoveryPreferences?.map { it.shakeEnabled }?.distinctUntilChanged()
    }
    val enabled = shakePreference?.collectAsStateWithLifecycle(initialValue = null)?.value
    val owner = LocalLifecycleOwner.current
    val play = rememberHapticAction()
    val latestBlock = rememberUpdatedState(blocked)
    LaunchedEffect(model, owner, blocked, enabled) {
        when {
            blocked != null -> shakeDebug { "subscription blocked: $blocked" }
            enabled == null -> shakeDebug { "subscription blocked: preferences unavailable or loading" }
            !enabled -> shakeDebug { "subscription blocked: shake disabled" }
            else -> {
                if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    shakeDebug { "subscription waiting for RESUMED" }
                }
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    try {
                        model.collectShakes(DiscoveryPreferences(), allowed = {
                            latestBlock.value == null && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        }) { play(HapticEffect.Medium) }
                    } finally {
                        shakeDebug { "map subscription stopped" }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NearbyCancellation(model: MapDiscovery) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(model, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                awaitCancellation()
            } finally {
                model.dismissNearby()
            }
        }
    }
}

@Composable
internal fun BoxScope.NearbyPanel(
    nearby: NearbyPlaces,
    retry: (() -> Unit)?,
    close: () -> Unit,
    select: (UUID) -> Unit,
) {
    if (nearby == NearbyPlaces.Loading || nearby == NearbyPlaces.Idle) return
    Surface(Modifier.align(Alignment.BottomStart).fillMaxWidth(NEARBY_PANEL_WIDTH).heightIn(max = 180.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
            TextButton(onClick = close) { Text(stringResource(R.string.map_nearby_close)) }
            when (nearby) {
                is NearbyPlaces.Results -> {
                    nearby.places.forEach { place -> TextButton({ select(place.id) }) { Text(place.title) } }
                    if (nearby.hasMore) Text(stringResource(R.string.map_nearby_limited))
                }
                is NearbyPlaces.Failed -> MapMessage(stringResource(nearby.error.nearbyMessage()), retry)
                NearbyPlaces.Loading, NearbyPlaces.Idle -> Unit
            }
        }
    }
}

private fun DomainError.nearbyMessage() = when (this) {
    DomainError.LocationPermissionDenied -> R.string.map_nearby_permission
    DomainError.LocationUnavailable -> R.string.map_nearby_location
    DomainError.Timeout -> R.string.map_nearby_timeout
    else -> R.string.map_nearby_failed
}

@Composable
internal fun MapDiscoveryCameraEffects(
    model: MapDiscovery,
    random: RandomPlace,
    zoom: MapZoomControls,
    status: BaseMapStatus,
) {
    DisposableEffect(model) { onDispose(model::cancelRandom) }
    LaunchedEffect(model, zoom, status) {
        if (status == BaseMapStatus.Ready) model.nearbyFocusRequests.collect(zoom::centerOnNearby)
    }
    val latestStatus = rememberUpdatedState(status)
    LaunchedEffect(random == RandomPlace.Loading) {
        if (random == RandomPlace.Loading) model.trace("UiFeedbackShown")
    }
    LaunchedEffect(random) {
        when (random) {
            is RandomPlace.Flight -> {
                val ready = snapshotFlow { latestStatus.value }.first { it != BaseMapStatus.Loading }
                val arrived = finishCameraFlight(ready) {
                    val start = kotlin.time.TimeSource.Monotonic.markNow()
                    model.trace("FlightStarted")
                    try {
                        zoom.flyTo(random.place)
                    } finally {
                        model.trace("FlightFinished durationMs=${start.elapsedNow().inWholeMilliseconds}")
                    }
                }
                model.finishRandomFlight(random, arrived)
            }
            RandomPlace.PlaceUnavailable, RandomPlace.Empty, RandomPlace.Failed -> {
                kotlinx.coroutines.delay(DISCOVERY_NOTICE_DURATION_MS)
                model.dismissRandomNotice()
            }
            else -> Unit
        }
    }
}

private const val FLIGHT_TIMEOUT_MS = 5_000L

internal suspend fun finishCameraFlight(status: BaseMapStatus, fly: suspend () -> Boolean): Boolean {
    if (status == BaseMapStatus.Failed) return true
    return withTimeoutOrNull(FLIGHT_TIMEOUT_MS) { fly() } ?: run {
        shakeDebug { "camera flight timed out, showing result card" }
        true
    }
}

@Composable
internal fun MapDialogs(
    places: MapPlacesState, play: ((Track) -> Unit)?, openPlaylist: ((UUID) -> Unit)?,
    artwork: @Composable (MapPlace, Modifier) -> Unit, music: DiscoveryMusic?,
    editPin: ((UUID) -> Unit)?, close: () -> Unit,
) {
    places.selected?.let { place ->
        val playlist = place.playlistId
        val open = if (playlist != null && place.kind == MapPlaceKind.CITY && openPlaylist != null) {
            { openPlaylist(playlist) }
        } else null
        val edit = editPin?.takeIf { place.kind == MapPlaceKind.PIN }?.let { { it(place.id) } }
        MapPlaceCard(place, places.discoveryTrack, play, open, artwork, close, music, edit)
    }
}
