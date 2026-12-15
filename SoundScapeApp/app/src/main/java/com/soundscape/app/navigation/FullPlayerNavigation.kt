package com.soundscape.app.navigation

import android.media.MediaRouter2
import android.os.Build
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.LocalOpenTrackArtists
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.soundscape.app.R
import com.soundscape.app.playback.FullPlayerActions
import com.soundscape.app.playback.FullPlayerDetailsViewModel
import com.soundscape.app.playback.FullPlayerScreen
import com.soundscape.app.playback.FullPlayerUi
import com.soundscape.app.playback.FullPlayerTrackSheet
import com.soundscape.app.playback.FullPlayerSignIn
import com.soundscape.app.playback.HomeFavoriteButton
import com.soundscape.app.playback.FullPlayerQueue
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.core.domain.model.PlaybackTrack
import java.util.UUID
import kotlinx.coroutines.flow.Flow

internal const val FULL_PLAYER_ROUTE = "full-player"

internal fun NavGraphBuilder.installFullPlayer(
    controller: NavHostController, playback: PlaybackViewModel?, layout: HomeLayout,
    offline: Flow<Boolean>?, snackbar: SnackbarHostState,
) {
    if (playback == null) return
    composable(FULL_PLAYER_ROUTE) {
        FullPlayerRoute(playback, layout, offline, snackbar, close = { controller.popBackStack() },
            signIn = { controller.openProfileRoute(ProfileNavigation.SignIn) },
            openPlaylist = { id -> controller.openFullPlayerPlaylist(id) })
    }
}

private fun NavHostController.openFullPlayerPlaylist(id: UUID) {
    if (currentDestination?.route != FULL_PLAYER_ROUTE) return
    val previous = previousBackStackEntry
    val tab = activeTab(previous?.destination?.route, previous?.arguments?.getString("origin")).route
    navigate(playlistViewerRoute(id, tab)) { launchSingleTop = true }
}

@Composable
internal fun FullPlayerRoute(
    playback: PlaybackViewModel, layout: HomeLayout, offline: Flow<Boolean>?, snackbar: SnackbarHostState,
    close: () -> Unit, signIn: () -> Unit, openPlaylist: (UUID) -> Unit,
) {
    val state by playback.state.collectAsStateWithLifecycle()
    val options: FullPlayerDetailsViewModel = hiltViewModel()
    val identity by options.identity.collectAsStateWithLifecycle()
    val disconnected = offline?.collectAsStateWithLifecycle(initialValue = false)?.value == true
    val origin = playback.origin.collectAsStateWithLifecycle(initialValue = null).value
    val track = state.queue.current?.trackId
    val cached by produceState(false, track, identity, disconnected) {
        value = disconnected && track != null && options.isCached(track)
    }
    val error = stringResource(R.string.full_player_action_failed)
    val saved = stringResource(R.string.full_player_download_saved)
    LaunchedEffect(options, error, saved) {
        options.downloadResults.collect { snackbar.showSnackbar(if (it) saved else error) }
    }
    key(identity) {
        val openSource = origin?.let { shown ->
            { if (playback.currentPlaylistOrigin == shown) openPlaylist(shown.id) }
        }
        FullPlayerContent(FullPlayerUi(state, origin?.title ?: stringResource(R.string.full_player_queue_title),
            outputName(), disconnected, cached), layout, playback, options, close, signIn, openSource, openPlaylist) {
            snackbar.showSnackbar(error)
        }
    }
}

@Composable
private fun FullPlayerContent(
    ui: FullPlayerUi, layout: HomeLayout, playback: PlaybackViewModel, options: FullPlayerDetailsViewModel,
    close: () -> Unit, signIn: () -> Unit, openSource: (() -> Unit)?,
    openSourcePlaylist: (UUID) -> Unit, onError: suspend () -> Unit,
) {
    val state = ui.state
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var queue by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable(state.queue.currentId) { mutableStateOf(false) }
    var auth by rememberSaveable { mutableStateOf(false) }
    val output: (() -> Unit)? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }
    } else null
    val actions = FullPlayerActions(close, { more = true }, playback::toggle, playback::skip,
        { occurrence, position -> playback.seek(position, occurrence) },
        playback::shuffle, playback::repeat, { queue = true }, output, openSource) {
        state.external?.uri?.let { link -> runCatching { uriHandler.openUri(link.toString()) } }
    }
    FullPlayerScreen(ui, layout, actions) { track ->
        HomeFavoriteButton(track, { auth = true }, onError, 26.dp, fullPlayer = true)
    }
    if (queue) FullPlayerQueue(state, playback, { queue = false }, { queue = false; auth = true }, onError)
    PlayerOptions(ui, options, playback, more, { more = false }, signIn, openSourcePlaylist)
    if (auth) FullPlayerSignIn({ auth = false }, { auth = false; signIn() })
}

@Composable
private fun PlayerOptions(
    ui: FullPlayerUi, options: FullPlayerDetailsViewModel, playback: PlaybackViewModel,
    more: Boolean, dismiss: () -> Unit, signIn: () -> Unit, openSourcePlaylist: (UUID) -> Unit,
) {
    val state = ui.state
    val playlists: PlayerPlaylistViewModel = hiltViewModel()
    val picker by playlists.state.collectAsStateWithLifecycle()
    var playlistLogin by rememberSaveable { mutableStateOf(false) }
    val identity by options.identity.collectAsStateWithLifecycle()
    picker?.takeIf { it.owner.identity == identity }?.let {
        PlayerPlaylistSheet(it, playlists, ui.offline, signIn, openSourcePlaylist)
    }
    if (playlistLogin) FullPlayerSignIn({ playlistLogin = false }, {
        playlistLogin = false
        signIn()
    }, R.string.player_playlist_login)
    if (more) {
        val occurrence = state.queue.current
        val open = LocalOpenTrackArtists.current
        val artist: (() -> Unit)? = if (occurrence != null && open != null && !ui.offline) {
            {
                if (playback.state.value.queue.current?.id == occurrence.id) {
                    dismiss()
                    open(occurrence.trackId, state.tracks[occurrence.trackId]?.credits.orEmpty())
                }
            }
        } else null
        FullPlayerTrackSheet(state, options, artist, addPlaylist = {
            if (occurrence != null && playback.state.value.queue.current?.id == occurrence.id) {
                dismiss()
                playlistLogin = !playlists.open(state.tracks[occurrence.trackId] ?: PlaybackTrack(occurrence.trackId))
            }
        }, close = dismiss)
    }
}

@Composable
private fun outputName(): String {
    val context = LocalContext.current
    val system = stringResource(R.string.full_player_this_device)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        MediaRouter2.getInstance(context).systemController.selectedRoutes.firstOrNull()
            ?.takeUnless { it.type == android.media.MediaRoute2Info.TYPE_BUILTIN_SPEAKER }
            ?.name?.toString()?.takeIf(String::isNotBlank) ?: system
    } else system
}
