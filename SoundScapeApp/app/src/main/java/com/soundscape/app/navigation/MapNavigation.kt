package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.device.DevicePermission
import com.soundscape.app.device.DevicePermissionGate
import com.soundscape.app.device.DiscoveryPlayback
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.map.MapScreen
import com.soundscape.app.presentation.map.MapViewModel
import java.util.UUID
import kotlinx.coroutines.flow.Flow

internal const val MAP_PLACE_ROUTE = "map/place/{placeId}?musicOnly={musicOnly}&targetKind={targetKind}"

internal fun NavGraphBuilder.installMapRoutes(
    controller: NavHostController, offline: Flow<Boolean>?, mapTilerKey: String, playback: PlaybackViewModel?,
) {
    composable(AppDestination.Map.route) { MapRoute(controller, offline, mapTilerKey, playback) }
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
        MapRoute(controller, offline, mapTilerKey, playback, placeId, musicOnly, kind)
    }
}

@Composable
private fun MapRoute(
    controller: NavHostController, offline: Flow<Boolean>?, mapTilerKey: String, playback: PlaybackViewModel?,
    placeId: UUID? = null,
    musicOnly: Boolean = false,
    targetKind: MapPlaceKind = MapPlaceKind.CITY,
) {
    val model = if (playback == null && mapTilerKey.isBlank()) null else hiltViewModel<MapViewModel>()
    val isOffline = offline?.collectAsStateWithLifecycle(initialValue = false)?.value ?: false
    val uriHandler = LocalUriHandler.current
    val discoveryPlayback = if (playback == null) null else hiltViewModel<DiscoveryPlayback>()
    val snackbar = remember { SnackbarHostState() }
    val unavailable = stringResource(R.string.map_discovery_unavailable)
    LaunchedEffect(discoveryPlayback) {
        discoveryPlayback?.failures?.collect { snackbar.showSnackbar(unavailable) }
    }
    val play: ((Track) -> Unit)? = discoveryPlayback?.let { player ->
        { track -> player.play(track) { target -> runCatching { uriHandler.openUri(target.toString()) } } }
    }
    DevicePermissionGate(onGranted = { model?.loadNearby() }, onDenied = { model?.loadNearby() }) { request, dialog ->
        Box {
            MapScreen(mapTilerKey, model, isOffline,
                onSearch = { controller.navigate("search/map") { launchSingleTop = true } },
                onProfile = { controller.openProfileRoute(ProfileNavigation.Own) },
                placeId = placeId,
                requireMusicPlaylist = musicOnly,
                targetKind = targetKind,
                requestNearby = model?.let { { request(DevicePermission.Nearby) } },
                playTrack = play,
                permissionDialogVisible = dialog,
                openPlaylist = { controller.navigate(playlistViewerRoute(it, AppDestination.Map.route)) },
            )
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

