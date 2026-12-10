package com.soundscape.app.presentation.map

import androidx.compose.material3.TextButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalView
import android.view.HapticFeedbackConstants
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainError
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHostState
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
import java.util.UUID

private const val NEARBY_PANEL_WIDTH = 0.75f

internal fun mapMarkers(
    nearby: NearbyPlaces, viewport: List<MapPlace>, citiesOnly: Boolean, focus: UUID?,
): List<MapPlace> {
    val results = (nearby as? NearbyPlaces.Results)?.places
    return (results ?: viewport).filter {
        it.id != focus && (results != null || !citiesOnly || it.kind == MapPlaceKind.CITY)
    }
}

@Composable
internal fun ShakeEffect(model: MapDiscovery, enabled: Boolean) {
    val preferences = model.discoveryPreferences?.collectAsStateWithLifecycle(DiscoveryPreferences())?.value
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    LaunchedEffect(model, owner, enabled, preferences) {
        if (enabled && preferences != null) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.collectShakes(preferences) {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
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
                kotlinx.coroutines.awaitCancellation()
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
    Surface(Modifier.align(Alignment.BottomStart).fillMaxWidth(NEARBY_PANEL_WIDTH).heightIn(max = 180.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
            TextButton(onClick = close) { Text(stringResource(R.string.map_nearby_close)) }
            when (nearby) {
                NearbyPlaces.Loading -> CircularProgressIndicator()
                is NearbyPlaces.Results -> {
                    if (nearby.places.isEmpty()) Text(stringResource(R.string.map_nearby_empty))
                    nearby.places.forEach { place -> TextButton({ select(place.id) }) { Text(place.title) } }
                    if (nearby.hasMore) Text(stringResource(R.string.map_nearby_limited))
                }
                is NearbyPlaces.Failed -> MapMessage(stringResource(nearby.error.nearbyMessage()), retry)
                NearbyPlaces.Idle -> Unit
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
internal fun RandomPlaceEffects(
    model: MapDiscovery,
    random: RandomPlace,
    zoom: MapZoomControls,
    snackbar: SnackbarHostState,
    status: BaseMapStatus,
) {
    val empty = stringResource(R.string.map_random_empty)
    val failed = stringResource(R.string.map_random_failed)
    DisposableEffect(model) { onDispose(model::cancelRandom) }
    val retry = stringResource(R.string.map_discovery_retry)
    val missing = stringResource(R.string.map_discovery_unavailable)
    LaunchedEffect(random, status) {
        when (random) {
            is RandomPlace.Flight -> if (status != BaseMapStatus.Loading) {
                model.finishRandomFlight(random, status == BaseMapStatus.Failed || zoom.flyTo(random.place))
            }
            RandomPlace.PlaceUnavailable -> {
                snackbar.showSnackbar(missing)
                model.dismissRandomNotice()
            }
            RandomPlace.Empty, RandomPlace.Failed -> {
                val action = snackbar.showSnackbar(
                    if (random == RandomPlace.Empty) empty else failed,
                    actionLabel = retry.takeIf { random == RandomPlace.Failed },
                )
                model.dismissRandomNotice()
                if (action == androidx.compose.material3.SnackbarResult.ActionPerformed) model.chooseRandomPlace()
            }
            else -> Unit
        }
    }
}

@Composable
internal fun MapDialogs(
    model: MapViewModel, places: MapPlacesState, panel: MapPanel?, citiesOnly: Boolean, play: ((Track) -> Unit)?,
    openPlaylist: ((UUID) -> Unit)?,
    closePanel: () -> Unit, chooseLayer: (Boolean) -> Unit,
) {
    MapPanels(panel, citiesOnly, close = closePanel) { layer ->
        model.select(null)
        chooseLayer(layer)
    }
    places.selected?.let { place ->
        val playlist = place.playlistId
        val open = if (playlist != null && place.kind == MapPlaceKind.CITY && openPlaylist != null) {
            { openPlaylist(playlist) }
        } else null
        MapPlaceCard(place, places.discoveryTrack, play, open) { model.select(null) }
    }
}
