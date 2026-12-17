package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.media.coverModel
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.device.DevicePermission
import com.soundscape.app.device.DevicePermissionGate
import com.soundscape.app.device.DiscoveryPlayback
import com.soundscape.app.device.hasLocationServices
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.map.MapAccountViewModel
import com.soundscape.app.presentation.map.MapPermissionSheet
import com.soundscape.app.presentation.map.MapScreen
import com.soundscape.app.presentation.map.MapViewModel
import java.util.UUID
import kotlinx.coroutines.flow.Flow

internal const val MAP_PLACE_ROUTE = "map/place/{placeId}?musicOnly={musicOnly}&targetKind={targetKind}"

internal fun NavGraphBuilder.installMapRoutes(
    controller: NavHostController, offline: Flow<Boolean>?, mapTilerKey: String, playback: PlaybackViewModel?,
    imageLoader: ImageLoader?,
) {
    composable(AppDestination.Map.route) {
        MapRoute(controller, it, offline, mapTilerKey, playback, imageLoader)
    }
    composable(MAP_PLACE_ROUTE, arguments = listOf(
        navArgument("placeId") { type = NavType.StringType },
        navArgument("targetKind") {
            type = NavType.StringType
            defaultValue = MapPlaceKind.CITY.name
        },
        navArgument("musicOnly") {
            type = NavType.BoolType
            defaultValue = false
        },
    )) {
        val placeId = it.arguments?.getString("placeId")?.let(UUID::fromString)
        val musicOnly = it.arguments?.getBoolean("musicOnly") == true
        val kind = it.arguments?.getString("targetKind")?.let(MapPlaceKind::valueOf) ?: MapPlaceKind.CITY
        MapRoute(controller, it, offline, mapTilerKey, playback, imageLoader, placeId, musicOnly, kind)
    }
    installCoordinatePicker(controller, mapTilerKey.trim(), offline)
    installPinEditor(controller, offline, imageLoader)
}

@Composable
private fun MapRoute(
    controller: NavHostController, entry: NavBackStackEntry, offline: Flow<Boolean>?, mapTilerKey: String,
    playback: PlaybackViewModel?,
    imageLoader: ImageLoader?,
    placeId: UUID? = null,
    musicOnly: Boolean = false,
    targetKind: MapPlaceKind = MapPlaceKind.CITY,
) {
    val model = if (playback == null && mapTilerKey.isBlank()) null else hiltViewModel<MapViewModel>()
    val accountModel = model?.let { hiltViewModel<MapAccountViewModel>() }
    val isOffline = offline?.collectAsStateWithLifecycle(initialValue = false)?.value ?: false
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val layout = currentHomeLayout()
    val discoveryPlayback = if (playback == null) null else hiltViewModel<DiscoveryPlayback>()
    val snackbar = remember { SnackbarHostState() }
    val pinRefresh = MapPinEditorResults(controller, entry, snackbar)
    LaunchedEffect(pinRefresh) { if (pinRefresh > 0) model?.retry() }
    val unavailable = stringResource(R.string.map_discovery_unavailable)
    LaunchedEffect(discoveryPlayback) {
        discoveryPlayback?.failures?.collect { snackbar.showSnackbar(unavailable) }
    }
    val pinPlaybackFailed = stringResource(R.string.map_pin_playback_failed)
    LaunchedEffect(discoveryPlayback, pinPlaybackFailed) {
        discoveryPlayback?.pinFailures?.collect { snackbar.showSnackbar(pinPlaybackFailed) }
    }
    val play: ((Track) -> Unit)? = discoveryPlayback?.let { player ->
        { track -> player.play(track) { target -> runCatching { uriHandler.openUri(target.toString()) } } }
    }
    DevicePermissionGate(
        onGranted = { model?.loadNearby() },
        locationPanel = { state, close, proceed -> MapPermissionSheet(state, close, proceed) },
    ) { request, dialog ->
        MapRouteChrome(controller, layout, playback, snackbar) {
            Box {
            MapScreen(mapTilerKey, model, isOffline,
                onSearch = { controller.openNested("search/map") },
                onProfile = { controller.openProfileRoute(ProfileNavigation.Own) },
                placeId = placeId,
                requireMusicPlaylist = musicOnly,
                targetKind = targetKind,
                requestNearby = model?.let { { request(DevicePermission.Nearby) } },
                playTrack = play,
                playPinTrack = discoveryPlayback?.let { player ->
                    { track ->
                        player.playPinTrack(track) { runCatching { uriHandler.openUri(it.toString()) }.isSuccess }
                    }
                },
                locationEnabled = context::hasLocationServices,
                accountModel = accountModel,
                layout = layout,
                artwork = { place, modifier ->
                    PlaceImage(place, modifier, imageLoader, accountModel, pinRefresh, isOffline)
                },
                onSignIn = { controller.openProfileRoute(ProfileNavigation.SignIn) },
                permissionDialogVisible = dialog,
                openPlaylist = { controller.openNested(playlistViewerRoute(it, AppDestination.Map.route)) },
                openCoordinatePicker = { controller.openCoordinatePicker() },
                editPin = { controller.navigate(pinEditorRoute(it, editing = true)) { launchSingleTop = true } },
                pinRefresh = pinRefresh,
                shareBase = com.soundscape.app.BuildConfig.SUPABASE_URL.trimEnd('/'),
            )
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun MapPinEditorResults(
    controller: NavHostController, entry: NavBackStackEntry, snackbar: SnackbarHostState,
): Int {
    val point by entry.coordinatePickerResults().collectAsStateWithLifecycle()
    val saved by entry.savedStateHandle.getStateFlow(PIN_EDITOR_SAVED, false).collectAsStateWithLifecycle()
    val current by controller.currentBackStackEntryAsState()
    var refresh by remember { mutableIntStateOf(0) }
    val message = stringResource(R.string.pin_saved)
    LaunchedEffect(point, current) {
        if (point != null && current == entry) entry.takeCoordinatePickerResult()?.let {
            controller.navigate(pinEditorRoute(it)) { launchSingleTop = true }
        }
    }
    LaunchedEffect(saved, current) {
        if (saved && current == entry) {
            entry.savedStateHandle[PIN_EDITOR_SAVED] = false
            refresh++
        }
    }
    LaunchedEffect(refresh) { if (refresh > 0) snackbar.showSnackbar(message) }
    return refresh
}


@Composable
private fun MapRouteChrome(
    controller: NavHostController, layout: HomeLayout, playback: PlaybackViewModel?,
    snackbar: SnackbarHostState,
    content: @Composable () -> Unit,
) {
    if (layout == HomeLayout.Portrait) {
        content()
    } else {
        Row(Modifier.fillMaxSize().navigationBarsPadding()) {
            HomeNavigationRail(layout, selectedTab = AppDestination.Map) { controller.goToTab(it.route) }
            Column(Modifier.weight(1f)) {
                Box(Modifier.weight(1f)) { content() }
                if (playback != null) RouteHomePlaybackBar(playback, layout, controller, snackbar)
            }
        }
    }
}

@Composable
private fun PlaceImage(
    place: com.soundscape.app.core.domain.model.MapPlace, modifier: Modifier, imageLoader: ImageLoader?,
    accountModel: MapAccountViewModel?, pinRefresh: Int, isOffline: Boolean,
) {
    if (place.kind == MapPlaceKind.PIN && imageLoader != null) {
        val photo = androidx.compose.runtime.produceState<MediaImageRequest?>(null, place.id, pinRefresh) {
            value = accountModel?.pinPhoto(place.id)
        }
        photo.value?.let {
            AsyncImage(it, null, imageLoader, modifier, contentScale = ContentScale.Crop)
        }
    } else if (place.coverPath != null && imageLoader != null) {
        androidx.compose.runtime.key(isOffline, place.coverPath) {
            val request = MediaImageRequest(MediaObjectType.PLACE, place.id)
            AsyncImage(request.coverModel(place.coverPath), null, imageLoader, modifier,
                contentScale = ContentScale.Crop)
        }
    }
}
