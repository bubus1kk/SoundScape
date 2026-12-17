package com.soundscape.app.presentation.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.repository.TrackMetadata
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.presentation.home.HomeLayout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R
import java.util.UUID

@Composable
fun MapScreen(
    apiKey: String,
    model: MapViewModel?,
    offline: Boolean,
    onSearch: () -> Unit,
    onProfile: () -> Unit,
    placeId: UUID? = null,
    requestNearby: (() -> Unit)? = null,
    playTrack: ((Track) -> Unit)? = null,
    permissionDialogVisible: Boolean = false,
    requireMusicPlaylist: Boolean = false,
    targetKind: MapPlaceKind = MapPlaceKind.CITY,
    openPlaylist: ((UUID) -> Unit)? = null,
    locationEnabled: () -> Boolean = { true },
    accountModel: MapAccountViewModel? = null,
    onSignIn: () -> Unit = {},
    layout: HomeLayout = HomeLayout.Portrait,
    artwork: @Composable (MapPlace, Modifier) -> Unit = { _, _ -> },
    openCoordinatePicker: (() -> Unit)? = null,
    editPin: ((UUID) -> Unit)? = null,
    pinRefresh: Int = 0,
    shareBase: String = "",
    playPinTrack: ((TrackMetadata) -> Unit)? = null,
) {
    if (model == null) {
        Column(Modifier.fillMaxSize()) {
            MapHeader(onSearch, onProfile)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MapMessage(stringResource(R.string.map_config_missing))
            }
        }
    } else {
        ConfiguredMap(apiKey.trim(), model, offline, accountModel, MapDeviceActions(
            placeId, requestNearby, playTrack, permissionDialogVisible, requireMusicPlaylist, targetKind,
            openPlaylist, locationEnabled, onSignIn, layout, artwork, openCoordinatePicker, editPin, pinRefresh,
            shareBase, playPinTrack,
        ) { MapHeader(onSearch, onProfile) })
    }
}

@Composable
private fun MapHeader(onSearch: () -> Unit, onProfile: () -> Unit) {
    val spacing = SoundScapeTheme.spacing
    val colors = SoundScapeTheme.colors
    Surface(shape = SoundScapeTopBarShape, color = colors.surface) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .padding(start = spacing.space16, end = spacing.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.map_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
            )
            IconButton(onClick = onSearch) {
                Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search_title))
            }
            IconButton(onClick = onProfile) {
                Surface(shape = CircleShape, color = colors.primarySoft) {
                    Box(Modifier.size(spacing.space40), contentAlignment = Alignment.Center) {
                        Icon(
                            painterResource(R.drawable.ic_ss09_user),
                            stringResource(R.string.map_open_profile),
                            tint = colors.onPrimarySoft,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfiguredMap(
    apiKey: String, model: MapViewModel, offline: Boolean, accountModel: MapAccountViewModel?,
    actions: MapDeviceActions,
) {
    val accountId = accountModel?.accountId?.collectAsStateWithLifecycle()?.value
    val identity = accountModel?.signInIdentity?.collectAsStateWithLifecycle()?.value
    val session = MapSession(accountId, identity)
    key(session) { AccountMap(apiKey, model, offline, actions, session, accountModel) }
}

@Composable
private fun AccountMap(
    apiKey: String, model: MapViewModel, offline: Boolean, actions: MapDeviceActions,
    session: MapSession, accountModel: MapAccountViewModel?,
) {
    val account = session.account
    val nearby by model.discovery.nearbyPlaces.collectAsStateWithLifecycle()
    val publicPlaces by model.state.collectAsStateWithLifecycle()
    val random by model.discovery.randomPlace.collectAsStateWithLifecycle()
    var layer by rememberSaveable { mutableStateOf(MapLayer.Public) }
    var panel by remember { mutableStateOf<MapPanel?>(null) }
    val ownLayer = layer == MapLayer.Own
    val own = rememberOwnMap(account, accountModel, ownLayer, actions.pinRefresh)
    val markerLayer = layer.withNearbyResults(nearby)
    PrepareDiscovery(model.discovery, ownLayer, offline, account)
    val selection = if (markerLayer == MapLayer.Own) own.places else publicPlaces
    val music = selectedDiscoveryMusic(model.discovery, selection.selected)
    val places = selection.copy(discoveryTrack = music?.track ?: selection.discoveryTrack)
    val zoom = remember { MapZoomControls() }
    val focus = (random as? RandomPlace.Flight)?.place ?: places.selected
    val markers = mapMarkers(nearby, places.places, layer == MapLayer.Cities, focus?.id)
    val select = if (markerLayer == MapLayer.Own) own.select else model::select
    val retry = if (markerLayer == MapLayer.Own) own.retry else model::retry
    val modal = panel != null || actions.permissionDialogVisible ||
        places.selected != null
    val openPanel = { requested: MapPanel ->
        openAccountMapPanel(requested, model, random, actions.openCoordinatePicker, account) { panel = it }
    }
    NearbyCancellation(model.discovery)
    NearbyBackHandler(nearby, modal, places.selected, model.discovery)
    val mapModifier = if (places.selected == null) Modifier else Modifier.clearAndSetSemantics {}
    Column(mapModifier.fillMaxSize()) {
        actions.header()
        Box(Modifier.weight(1f)) {
            MapViewportLayout(actions.layout, details = {
                AccountMapDetails(places, actions, music, actions.editOwnPin(ownLayer, account), openPanel)
            }) { viewport ->
                MapNativeViewport(apiKey, model, viewport, offline, markerLayer, zoom, markers, focus, select) {
                        status, tilesMissing, retryTiles ->
                    MapDiscoveryCameraEffects(model.discovery, random, zoom, status)
                    MapLoadingEffects(status, actions, model, session)
                    val shakeBlock = mapShakeBlock(modal, ownLayer, nearby, random, status)
                    ShakeEffect(model.discovery, shakeBlock)
                    MapControls(layer, actions.layout == HomeLayout.Landscape, actions.requestNearby, openPanel)
                    if (!modal) MapContentOverlay(
                        status, places, nearby, random, actions, retry, offline, tilesMissing, markers.isEmpty(),
                        retryTiles,
                    )
                }
            }
        }
    }
    SessionPanels(model, actions, account, panel, layer, { panel = null }, { layer = it })
    SelectedPlacePage(places, music, actions, model, accountModel, session, ownLayer) { select(null) }
}

internal fun mapShakeBlock(
    modal: Boolean, own: Boolean, nearby: NearbyPlaces, random: RandomPlace, status: BaseMapStatus,
) = when {
    modal -> ShakeBlock.Modal
    own -> ShakeBlock.OwnLayer
    nearby.blocksShake -> ShakeBlock.Nearby
    random.busy -> ShakeBlock.RandomBusy
    status == BaseMapStatus.Loading -> ShakeBlock.MapLoading
    else -> null
}

internal enum class ShakeBlock { Modal, OwnLayer, Nearby, RandomBusy, MapLoading }

@Composable
private fun BoxScope.MapContentOverlay(
    status: BaseMapStatus, places: MapPlacesState, nearby: NearbyPlaces, random: RandomPlace,
    actions: MapDeviceActions, retryPlaces: () -> Unit,
    offline: Boolean, tilesMissing: Boolean, noMarkers: Boolean, retryTiles: () -> Unit,
) {
    if (random == RandomPlace.Loading) {
        MapNotice(R.string.map_places_loading, R.drawable.ic_refresh_cw,
            Modifier.align(Alignment.TopStart).padding(start = 12.dp, end = 72.dp, top = 75.dp))
        return
    }
    val notice = discoveryNotice(nearby, random, actions.locationEnabled)
    if (notice != null) {
        MapDiscoveryNotice(notice)
        return
    }
    if (nearby == NearbyPlaces.Idle) {
        if (!tilesMissing) {
            MapStatus(
                status, places, noMarkers && places.selected == null, offline, actions.layout == HomeLayout.Landscape,
                retryTiles, retryPlaces,
            )
        }
    } else if (nearby is NearbyPlaces.Failed) {
        MapNotice(nearby.error.nearbyMessage(), R.drawable.ic_alert,
            Modifier.align(Alignment.TopStart).padding(start = 12.dp, end = 72.dp, top = 75.dp))
    }
}

internal data class MapDeviceActions(
    val placeId: UUID?,
    val requestNearby: (() -> Unit)?,
    val playTrack: ((Track) -> Unit)?,
    val permissionDialogVisible: Boolean,
    val requireMusicPlaylist: Boolean,
    val targetKind: MapPlaceKind,
    val openPlaylist: ((UUID) -> Unit)?,
    val locationEnabled: () -> Boolean,
    val onSignIn: () -> Unit,
    val layout: HomeLayout,
    val artwork: @Composable (MapPlace, Modifier) -> Unit,
    val openCoordinatePicker: (() -> Unit)?,
    val editPin: ((UUID) -> Unit)?,
    val pinRefresh: Int,
    val shareBase: String,
    val playPinTrack: ((TrackMetadata) -> Unit)?,
    val header: @Composable () -> Unit,
) {
    fun editOwnPin(ownLayer: Boolean, account: MapAccount?) = editPin.takeIf { ownLayer && account != null }
}

@Composable
private fun MapLoadingEffects(
    status: BaseMapStatus, actions: MapDeviceActions, model: MapViewModel, session: MapSession,
) {
    val placeId = actions.placeId
    val ready = status != BaseMapStatus.Loading
    LaunchedEffect(ready, placeId, actions.requireMusicPlaylist, actions.targetKind, session) {
        if (ready && placeId != null) {
            model.openCity(placeId, actions.requireMusicPlaylist, actions.targetKind, session)
        }
    }

}

@Composable
private fun BoxScope.MapStatus(
    status: BaseMapStatus,
    places: MapPlacesState,
    noMarkers: Boolean,
    offline: Boolean,
    compact: Boolean,
    retryTiles: () -> Unit,
    retryPlaces: () -> Unit,
) {
    when (status) {
        BaseMapStatus.Loading -> CircularProgressIndicator()
        BaseMapStatus.Failed -> {
            MapMessage(stringResource(R.string.map_tiles_unavailable), retryTiles)
        }
        BaseMapStatus.Ready -> MapPlacesStatus(places, noMarkers, offline, compact, retryPlaces)
    }
}

@Composable
internal fun MapMessage(message: String, onRetry: (() -> Unit)? = null) {
    val spacing = SoundScapeTheme.spacing
    Surface(
        modifier = Modifier.padding(spacing.space24),
        color = SoundScapeTheme.colors.surface,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            Modifier.padding(spacing.space16),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.space12),
        ) {
            Text(message, color = SoundScapeTheme.colors.text, textAlign = TextAlign.Center)
            if (onRetry != null) SoundScapeButton(stringResource(R.string.map_retry), onRetry)
        }
    }
}

@Composable
internal fun MapPlacesError(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SoundScapeTheme.colors
    Surface(
        modifier.padding(horizontal = 26.dp).widthIn(max = 420.dp).fillMaxWidth(),
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Icon(painterResource(R.drawable.ic_alert), null, Modifier.size(32.dp), tint = colors.primary)
            Text(
                stringResource(R.string.map_places_error),
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.map_places_error_description),
                modifier = Modifier.widthIn(max = 270.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
                textAlign = TextAlign.Center,
            )
            SoundScapeButton(
                stringResource(R.string.map_retry), onRetry, Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            )
        }
    }
}

@Composable
internal fun BoxScope.MapAttribution() {
    val uri = LocalUriHandler.current
    val colors = SoundScapeTheme.colors
    val label = MaterialTheme.typography.labelSmall.copy(
        fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 15.sp,
    )
    Surface(
        Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 4.dp, end = 76.dp),
        shape = MaterialTheme.shapes.extraSmall,
        color = colors.surface,
    ) {
        Row(
            Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(R.string.map_attribution_provider),
                Modifier.clickable { uri.openUri("https://www.maptiler.com/copyright/") },
                style = label,
                color = colors.text,
            )
            Text(
                stringResource(R.string.map_attribution_osm),
                Modifier.clickable { uri.openUri("https://www.openstreetmap.org/copyright") },
                style = label,
                color = colors.text,
            )
        }
    }
}

internal enum class BaseMapStatus { Loading, Ready, Failed }
