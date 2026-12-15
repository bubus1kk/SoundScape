package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import coil3.ImageLoader
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.presentation.search.GlobalSearchScreen
import com.soundscape.app.presentation.search.GlobalSearchViewModel
import com.soundscape.app.BuildConfig
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.media.CityPhoto
import com.soundscape.app.media.HomePlaylistCover
import com.soundscape.app.media.coverModel
import com.soundscape.app.presentation.home.HomeUiState
import com.soundscape.app.device.DiscoveryPlayback
import com.soundscape.app.playback.HomePlaybackBar
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeScreen
import com.soundscape.app.presentation.home.HomeAction
import com.soundscape.app.presentation.home.HomeFeed
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.home.HomeRecording
import com.soundscape.app.presentation.home.HomeViewModel
import androidx.compose.runtime.State
import com.soundscape.app.core.domain.model.MapPlaceKind
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

internal const val SEARCH_ROUTE = "search/{origin}"

@Composable
internal fun SoundScapeNavHost(
    imageLoader: ImageLoader,
    offline: Flow<Boolean>? = null,
    placeRequest: State<Pair<UUID, MapPlaceKind>?>? = null,
    consumePlace: () -> Unit = {},
    sharedPlaylist: State<PlaylistLinkRequest?>? = null,
    consumeShare: () -> Unit = {},
) {
    SoundScapeNavHost(
        homeContent = { HomeRoute(it, imageLoader, offline) },
        imageLoader = imageLoader,
        offline = offline,
        mapTilerKey = BuildConfig.MAPTILER_API_KEY,
        playback = hiltViewModel(),
        placeRequest = placeRequest,
        consumePlace = consumePlace,
        sharedPlaylist = sharedPlaylist,
        consumeShare = consumeShare,
    )
}

@Composable
internal fun SoundScapeNavHost(
    homeContent: @Composable ((HomeAction) -> Unit) -> Unit,
    libraryContent: (@Composable () -> Unit)? = null,
    imageLoader: ImageLoader? = null,
    personalContent: @Composable ((() -> Unit) -> Unit)? = null,
    offline: Flow<Boolean>? = null,
    mapTilerKey: String = "",
    playback: PlaybackViewModel? = null,
    placeRequest: State<Pair<UUID, MapPlaceKind>?>? = null,
    consumePlace: () -> Unit = {},
    sharedPlaylist: State<PlaylistLinkRequest?>? = null,
    consumeShare: () -> Unit = {},
) {
    val controller = rememberNavController()
    val entry by controller.currentBackStackEntryAsState()
    NavigateFromNotification(controller, placeRequest?.value, consumePlace)
    NavigateFromSharedPlaylist(controller, sharedPlaylist?.value, consumeShare)
    val snackbar = remember { SnackbarHostState() }
    val layout = currentHomeLayout()
    PlaylistFailureNotice(playback, snackbar)
    val resultTabRequests = remember { MutableSharedFlow<String>(extraBufferCapacity = 1) }
    var generatorChrome by remember { mutableStateOf(true) }
    val route = entry?.destination?.route
    val ownsTabChrome = ownsNavigationChrome(route, layout)
    PlaybackUiBindings(controller, playback) {
        Scaffold(
            containerColor = homeScaffoldColor(ownsTabChrome, layout),
            contentWindowInsets = if (ownsTabChrome) {
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            } else ScaffoldDefaults.contentWindowInsets,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!ownsTabChrome) DefaultBottomChrome(
                    entry, playback, generatorChrome, controller, layout, snackbar) {
                    resultTabRequests.tryEmit(it)
                }
            },
        ) { padding ->
            val navigationModifier = Modifier.padding(padding).then(
                if (ownsTabChrome) Modifier.consumeWindowInsets(padding) else Modifier,
            )
            NavHost(controller, startDestination = AppDestination.Music.route, modifier = navigationModifier) {
                composable(AppDestination.Music.route) {
                    HomeDestination(controller, layout, playback, snackbar, homeContent)
                }
                installMapRoutes(controller, offline, mapTilerKey, playback, imageLoader)
                composable(AppDestination.Library.route) { libraryEntry ->
                    LibraryDestination(controller, libraryEntry, layout, playback, snackbar, offline,
                        imageLoader, libraryContent)
                }
                composable(SEARCH_ROUTE, arguments = listOf(navArgument("origin") { type = NavType.StringType })) {
                    SearchRoute(controller, imageLoader, offline, playback,
                        origin = it.arguments?.getString("origin") ?: AppDestination.Music.route)
                }
                installPlaylistScreens(controller, layout, playback, offline, imageLoader, snackbar)
                installFullPlayer(controller, playback, layout, offline, snackbar)
                installArtistPage(controller, playback, layout, snackbar)
                installWorkshopRoutes(controller, offline, generatorChrome = { generatorChrome = it },
                    previewFor = { state -> playback?.let { workshopPreview(state, it) } },
                    resultTabRequests = resultTabRequests)
                composable("$DIARY_ROUTE/{entryId}") {
                    DiaryEntryRoute(controller, snackbar, imageLoader, mapTilerKey, it)
                }
                installDiaryEditor(controller)
                composable(DIARY_ROUTE) { DiaryRoute(controller, imageLoader, mapTilerKey) }
                installProfileWithChrome(controller, imageLoader, personalContent, layout, playback, snackbar)
                installSettingsRoutes(controller, offline)
            }
        }
    }
}

@Composable
private fun NavigateFromNotification(
    controller: NavHostController,
    notificationPlace: Pair<UUID, MapPlaceKind>?,
    consume: () -> Unit,
) {
    LaunchedEffect(notificationPlace) {
        if (notificationPlace != null) {
            val (id, kind) = notificationPlace
            controller.navigate("map/place/$id?musicOnly=true&targetKind=${kind.name}") { launchSingleTop = true }
            consume()
        }
    }
}

internal fun NavHostController.goToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun SearchRoute(
    controller: NavHostController, imageLoader: ImageLoader?, offline: Flow<Boolean>?, playback: PlaybackViewModel?,
    origin: String,
) {
    val model: GlobalSearchViewModel = hiltViewModel()
    val playbackState = playback?.searchState?.collectAsStateWithLifecycle(initialValue = null)?.value
    val uriHandler = LocalUriHandler.current
    val state by model.state.collectAsStateWithLifecycle()
    val isOffline = offline?.collectAsStateWithLifecycle(initialValue = false)?.value ?: false
    GlobalSearchScreen(state, model, isOffline, { controller.popBackStack() },
        { hit ->
            when (hit.category) {
                SearchCategory.USER -> controller.openProfileRoute(ProfileNavigation.public(hit.id))
                SearchCategory.PLACE -> controller.navigate("map/place/${hit.id}") { launchSingleTop = true }
                SearchCategory.PLAYLIST -> controller.navigate(playlistViewerRoute(hit.id, origin))
                SearchCategory.ARTIST -> controller.openArtist(hit)
                else -> Unit
            }
        },
        playbackState, { hit -> playback?.search(hit) { runCatching { uriHandler.openUri(it.toString()) } } },
        onQueueTrack = playback?.let { it::enqueue },
    ) { hit, modifier ->
        val type = when (hit.category) {
            SearchCategory.PLACE -> MediaObjectType.PLACE
            SearchCategory.PLAYLIST -> MediaObjectType.PLAYLIST
            else -> null
        }
        if (type != null && imageLoader != null) {
            key(isOffline, hit.coverPath) {
                AsyncImage(MediaImageRequest(type, hit.id).coverModel(hit.coverPath), null, imageLoader, modifier,
                    contentScale = ContentScale.Crop)
            }
        }
    }
}

@Composable
internal fun PendingScreen(title: String, back: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(SoundScapeTheme.spacing.space24)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.home_pending),
            modifier = Modifier.padding(vertical = SoundScapeTheme.spacing.space16))
        SoundScapeButton(stringResource(R.string.home_back), back)
    }
}

@Composable
private fun HomeRoute(onAction: (HomeAction) -> Unit, imageLoader: ImageLoader, offline: Flow<Boolean>?) {
    val model: HomeViewModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val feedModel: HomeFeedViewModel = hiltViewModel()
    val playlists by feedModel.playlists.collectAsStateWithLifecycle()
    val account by feedModel.account.collectAsStateWithLifecycle()
    val identity by feedModel.identity.collectAsStateWithLifecycle()
    val recent by feedModel.recent.collectAsStateWithLifecycle()
    val owner = account to identity
    val isOffline = offline?.collectAsStateWithLifecycle(initialValue = false)?.value ?: false
    val snackbar = remember { SnackbarHostState() }
    val playRecording = rememberHomeRecordingAction(snackbar) { feedModel.owns(owner) }
    val feed = HomeFeed(recent?.takeIf { it.first == owner }?.second, playlists, isOffline)
    val covers = remember(playlists.items) {
        playlists.items.orEmpty().filter { it.isEditorial }.associate { it.id to it.coverPath }
    }
    val cities = remember(state) {
        (state as? HomeUiState.Content)?.cities.orEmpty().associate { it.id to it.coverPath }
    }
    Box {
        HomeScreen(state, { model.retry(); feedModel.retry() }, onAction,
            feed = feed, layout = currentHomeLayout(),
            playRecording = playRecording,
            playlistCover = { playlistId, modifier ->
                key(owner, isOffline, covers[playlistId]) {
                    HomePlaylistCover(playlistId, covers[playlistId], imageLoader, modifier)
                }
            },
        ) { cityId, modifier ->
            key(owner, isOffline) { CityPhoto(cityId, imageLoader, modifier, cities[cityId]) }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
internal fun rememberHomeRecordingAction(snackbar: SnackbarHostState, owns: () -> Boolean): (HomeRecording) -> Unit {
    val player: DiscoveryPlayback = hiltViewModel()
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val unavailable = stringResource(R.string.home_recording_unavailable)
    val external = stringResource(R.string.home_recording_external_source)
    val open = stringResource(R.string.home_open_external)
    LaunchedEffect(player, unavailable) { player.failures.collect { snackbar.showSnackbar(unavailable) } }
    return { recording ->
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            if (!owns()) return@launch
            val track = recording.track
            if (track == null) {
                player.playRecent(PlaybackTrack(recording.id, recording.title, recording.artist))
            } else {
                val confirmed = track.availability != TrackAvailability.EXTERNAL_ONLY ||
                    snackbar.showSnackbar(external, actionLabel = open) == SnackbarResult.ActionPerformed
                if (confirmed && owns()) player.play(track) { target ->
                    if (owns()) runCatching { uriHandler.openUri(target.toString()) }
                        .onFailure { scope.launch { snackbar.showSnackbar(unavailable) } }
                }
            }
        }
    }
}

@Composable
private fun HomeDestination(
    controller: NavHostController,
    layout: HomeLayout,
    playback: PlaybackViewModel?,
    snackbar: SnackbarHostState,
    homeContent: @Composable ((HomeAction) -> Unit) -> Unit,
) {
    val favoriteError = stringResource(com.soundscape.app.R.string.home_favorite_error)
    Surface(color = SoundScapeTheme.colors.surface) {
        val padding = if (layout == HomeLayout.Portrait) Modifier else Modifier.navigationBarsPadding()
        Row(padding.fillMaxSize()) {
            if (layout != HomeLayout.Portrait) HomeNavigationRail(layout) { controller.goToTab(it.route) }
            Column(Modifier.weight(1f)) {
                Box(Modifier.weight(1f)) {
                    homeContent { action -> controller.navigate(homeActionRoute(action)) { launchSingleTop = true } }
                }
                if (playback != null) HomePlaybackBar(playback, layout,
                    signIn = { controller.openProfileRoute(ProfileNavigation.SignIn) },
                    onError = { snackbar.showSnackbar(favoriteError) },
                )
                if (layout == HomeLayout.Portrait) {
                    AppBottomBar(AppDestination.Music.route) { controller.goToTab(it.route) }
                }
            }
        }
    }
}

internal fun homeActionRoute(action: HomeAction): String = when (action) {
    HomeAction.Profile -> ProfileNavigation.Own
    HomeAction.Search -> "search/music"
    HomeAction.CreatePlaylist -> GENERATOR_ROUTE
    is HomeAction.OpenPlaylist -> playlistViewerRoute(action.id, AppDestination.Music.route)
    is HomeAction.City -> "map/place/${action.cityId}?targetKind=${MapPlaceKind.CITY.name}"
}

@Composable
private fun PlaylistFailureNotice(playback: PlaybackViewModel?, snackbar: SnackbarHostState) {
    val playlistFailure = stringResource(com.soundscape.app.R.string.playback_playlist_unavailable)
    LaunchedEffect(playback, playlistFailure) {
        playback?.playlistFailures?.collect { snackbar.showSnackbar(playlistFailure) }
    }
}
