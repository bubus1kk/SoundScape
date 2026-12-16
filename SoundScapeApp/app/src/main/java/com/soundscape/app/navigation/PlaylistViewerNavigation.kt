package com.soundscape.app.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.media.coverModel
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.playback.HomeFavorite
import com.soundscape.app.playback.HomeFavoriteKey
import com.soundscape.app.playback.HomeFavoriteViewModel
import com.soundscape.app.playback.FullPlayerMenuRow
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.playlist.PlaylistViewer
import com.soundscape.app.presentation.playlist.PlaylistOccurrence
import com.soundscape.app.presentation.playlist.PlaylistViewerActions
import com.soundscape.app.presentation.playlist.PlaylistViewerContent
import com.soundscape.app.presentation.playlist.PlaylistViewerControls
import java.util.UUID
import kotlinx.coroutines.flow.Flow

internal const val PLAYLIST_VIEWER_ROUTE = "playlist/{playlistId}?origin={origin}&shareRequestId={shareRequestId}"

internal fun playlistViewerRoute(id: UUID, origin: String, shareRequest: UUID? = null): String =
    "playlist/$id?origin=$origin" + (shareRequest?.let { "&shareRequestId=$it" } ?: "")

internal fun NavGraphBuilder.installPlaylistViewer(
    controller: NavHostController,
    layout: HomeLayout,
    playback: PlaybackViewModel?,
    offline: Flow<Boolean>?,
    imageLoader: ImageLoader?,
    snackbar: SnackbarHostState,
) {
    composable(PLAYLIST_VIEWER_ROUTE, arguments = listOf(
        navArgument("playlistId") { type = NavType.StringType },
        navArgument("origin") { type = NavType.StringType; defaultValue = AppDestination.Music.route },
        navArgument("shareRequestId") { type = NavType.StringType; nullable = true; defaultValue = null },
    )) { entry ->
        val origin = activeTab(entry.destination.route, entry.arguments?.getString("origin"))
        PlaylistDestination(controller, layout, origin, playback, offline, imageLoader, snackbar)
    }
}

@Composable
private fun PlaylistDestination(
    controller: NavHostController,
    layout: HomeLayout,
    origin: AppDestination,
    playback: PlaybackViewModel?,
    offline: Flow<Boolean>?,
    imageLoader: ImageLoader?,
    snackbar: SnackbarHostState,
) {
    val model: PlaylistViewerViewModel = hiltViewModel()
    val player: PlaylistViewerPlayback = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val signIn by model.signIn.collectAsStateWithLifecycle()
    val owner = PlaylistViewerAccount(account, signIn)
    val session by model.state.collectAsStateWithLifecycle()
    val state = session.takeIf { it.account == owner && model.owns(owner) } ?: PlaylistViewerSession()
    val disconnected = offline?.collectAsStateWithLifecycle(initialValue = false)?.value == true
    val signInAction = { controller.openProfileRoute(ProfileNavigation.SignIn) }
    val back: () -> Unit = { controller.popBackStack() }
    val failure = stringResource(R.string.playlist_viewer_action_failed)
    PlaylistMessages(model, player, snackbar)
    SchedulerForPlaylistRefresh(model, owner, disconnected)
    PlaylistChrome(controller, layout, origin, playback, signInAction, { controller.goToTab(it.route) },
        { snackbar.showSnackbar(failure) }) {
        key(owner) {
            PlaylistRouteContent(model, player, PlaylistViewerAccess(owner, disconnected, state),
                layout, playback != null, imageLoader, back, signInAction) {
                controller.navigate(playlistEditorRoute(it))
            }
        }
    }
}

@Composable
private fun PlaylistMessages(
    model: PlaylistViewerViewModel, player: PlaylistViewerPlayback, snackbar: SnackbarHostState,
) {
    val failure = stringResource(R.string.playlist_viewer_action_failed)
    val copied = stringResource(R.string.playlist_viewer_copied)
    LaunchedEffect(model, failure, copied) {
        model.messages.collect { snackbar.showSnackbar(if (it == PlaylistViewerNotice.Copied) copied else failure) }
    }
    LaunchedEffect(player, failure) { player.failures.collect { snackbar.showSnackbar(failure) } }
}

private data class PlaylistViewerAccess(
    val owner: PlaylistViewerAccount, val offline: Boolean, val state: PlaylistViewerSession,
) {
    val content = state.viewer.content
    val saved = content?.let { SocialTarget(SocialKind.SAVED_PLAYLIST, it.id) }
    val liked = content?.let { SocialTarget(SocialKind.PLAYLIST_LIKE, it.id) }
}

@Composable
private fun PlaylistRouteContent(
    model: PlaylistViewerViewModel,
    player: PlaylistViewerPlayback,
    access: PlaylistViewerAccess,
    layout: HomeLayout,
    playbackAvailable: Boolean,
    imageLoader: ImageLoader?,
    back: () -> Unit,
    signIn: () -> Unit,
    edit: (UUID) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val active by player.state.collectAsStateWithLifecycle()
    val miniFavorite: HomeFavoriteViewModel = hiltViewModel()
    val miniHeart by miniFavorite.state.collectAsStateWithLifecycle()
    val owner = access.owner
    val playlist = access.content
    val heartKey = miniHeart.key?.takeIf {
        it.account == owner.account && it.identity == owner.identity && it.track == active.queue.current?.trackId
    }
    val allowed = { playlist != null && model.currentPlaylist(owner)?.occurrences == playlist.occurrences }
    ObservePlaylistSocial(model, access)
    val actions = playlistActions(model, player, access, allowed, back, { query = it }, signIn, edit) { track ->
        if (heartKey != null && heartKey.track == track) miniFavorite.toggle(heartKey)
        else model.toggleSocial(owner, SocialTarget(SocialKind.FAVORITE, track))
    }
    PlaylistExternalDialog(player, allowed)
    PlaylistViewer(access.state.viewer, layout, access.offline, query,
        playlistControls(access, active, playbackAvailable), favoriteStates(access, miniHeart, heartKey), actions,
    ) { modifier ->
        key(owner, access.offline, playlist?.revision) {
            PlaylistRouteArtwork(playlist, model, imageLoader, modifier)
        }
    }
}

private fun playlistControls(
    access: PlaylistViewerAccess, active: PlaybackState, playbackAvailable: Boolean,
): PlaylistViewerControls {
    val occurrence = access.content?.currentPosition(active.queue.currentId)
    val playing = occurrence != null && active.status in setOf(PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING)
    return PlaylistViewerControls(
        owner = access.content?.canEdit(access.owner.account) == true,
        saved = access.saved?.let(access.state.social::get),
        liked = access.liked?.let(access.state.social::get),
        playback = playbackAvailable,
        playing = playing,
        shuffling = occurrence != null && active.queue.shuffleOrder != null,
        currentPosition = occurrence,
        signedIn = access.owner.signedIn,
        socialOnline = !access.offline,
    )
}

private fun favoriteStates(
    access: PlaylistViewerAccess, miniHeart: HomeFavorite, heartKey: HomeFavoriteKey?,
): Map<UUID, Boolean> {
    val favorites = access.state.social.filterKeys { it.kind == SocialKind.FAVORITE }.mapKeys { it.key.id }
    if (heartKey == null) return favorites
    return miniHeart.active?.let { favorites + (heartKey.track to it) } ?: (favorites - heartKey.track)
}

@Composable
private fun ObservePlaylistSocial(model: PlaylistViewerViewModel, access: PlaylistViewerAccess) {
    val playlist = access.content
    LaunchedEffect(playlist?.id, playlist?.visibility, access.offline) {
        if (!access.offline && playlist?.visibility == Visibility.PUBLIC) {
            access.liked?.let { model.readSocial(access.owner, it) }
            if (!playlist.canEdit(access.owner.account)) access.saved?.let { model.readSocial(access.owner, it) }
        }
    }
}

private fun playlistActions(
    model: PlaylistViewerViewModel, player: PlaylistViewerPlayback, access: PlaylistViewerAccess,
    allowed: () -> Boolean, back: () -> Unit, query: (String) -> Unit, signIn: () -> Unit,
    edit: (UUID) -> Unit, favorite: (UUID) -> Unit,
): PlaylistViewerActions {
    val owner = access.owner
    fun signedIn(action: () -> Unit) {
        if (!owner.signedIn) signIn() else if (!access.offline) action()
    }
    val playTrack: (PlaylistOccurrence) -> Unit = { track ->
        access.content?.let { player.play(it, track, allowed = allowed) }
    }
    return PlaylistViewerActions(
        back, { model.refresh(owner) }, query,
        play = { access.content?.let { player.play(it, allowed = allowed) } },
        shuffle = { access.content?.let { player.play(it, shuffle = true, allowed = allowed) } },
        track = playTrack, external = playTrack,
        download = { id ->
            AudioDownloadControl(id) { start ->
                FullPlayerMenuRow(com.soundscape.app.presentation.R.drawable.ic_ss05_download,
                    com.soundscape.app.R.string.full_player_download) { if (allowed()) start() }
            }
        },
        next = { player.enqueue(it, next = true, allowed = allowed) },
        append = { player.enqueue(it, next = false, allowed = allowed) },
        favorite = { signedIn { favorite(it.id) } },
        observeFavorite = { if (!access.offline) model.readSocial(owner, SocialTarget(SocialKind.FAVORITE, it.id)) },
        save = { signedIn { access.saved?.let { model.toggleSocial(owner, it) } } },
        like = { signedIn { access.liked?.let { model.toggleSocial(owner, it) } } },
        copy = { signedIn { model.copy(owner) } },
        edit = access.content?.takeIf { it.canEdit(owner.account) }?.let { { if (allowed()) edit(it.id) } },
    )
}

@Composable
private fun PlaylistRouteArtwork(
    playlist: PlaylistViewerContent?, model: PlaylistViewerViewModel, imageLoader: ImageLoader?, modifier: Modifier,
) {
    if (playlist != null && imageLoader != null) {
        val request = MediaImageRequest(MediaObjectType.PLAYLIST, playlist.id, shareToken = model.shareToken)
        val path = playlist.coverPath.takeIf {
            playlist.editorial && playlist.visibility == Visibility.PUBLIC && !playlist.sharedOnly
        }
        AsyncImage(request.coverModel(path), null, imageLoader, modifier, contentScale = ContentScale.Crop)
    }
}

@Composable
private fun SchedulerForPlaylistRefresh(
    model: PlaylistViewerViewModel, owner: PlaylistViewerAccount, offline: Boolean,
) {
    LifecycleResumeEffect(model, owner) {
        model.refreshOnResume(owner)
        onPauseOrDispose {}
    }
    var wasOffline by remember(model, owner) { mutableStateOf(offline) }
    LaunchedEffect(offline, owner) {
        if (!offline && wasOffline) model.refresh(owner)
        wasOffline = offline
    }
}
