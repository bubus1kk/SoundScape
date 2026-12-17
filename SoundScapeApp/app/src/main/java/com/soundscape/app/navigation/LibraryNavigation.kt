package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.media.coverModel
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.device.DiscoveryPlayback
import com.soundscape.app.playback.HomeFavoriteViewModel
import com.soundscape.app.playback.HomePlaybackBar
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.library.LibraryActions
import com.soundscape.app.presentation.library.LibraryOwner
import com.soundscape.app.presentation.library.LibraryItem
import com.soundscape.app.presentation.library.LibraryScreen
import com.soundscape.app.presentation.library.LibrarySource
import com.soundscape.app.presentation.library.LibraryState
import kotlinx.coroutines.flow.Flow

internal fun routeOwnsTabChrome(route: String?) = route in setOf(
    AppDestination.Music.route, AppDestination.Library.route, PLAYLIST_VIEWER_ROUTE, PLAYLIST_EDITOR_ROUTE,
    ARTIST_PAGE_ROUTE,
)

@Composable
internal fun LibraryDestination(
    controller: NavHostController,
    entry: NavBackStackEntry,
    layout: HomeLayout,
    playback: PlaybackViewModel?,
    snackbar: SnackbarHostState,
    offline: Flow<Boolean>?,
    imageLoader: ImageLoader?,
    content: (@Composable () -> Unit)?,
) {
    if (content != null) {
        content()
        return
    }
    val model: LibraryViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val signIn by model.signIn.collectAsStateWithLifecycle()
    val current by model.state.collectAsStateWithLifecycle()
    val disconnected = offline?.collectAsStateWithLifecycle(initialValue = false)?.value == true
    val owner = libraryOwner(account, signIn)
    val state = current.takeIf { it.owner == owner } ?: LibraryState(owner = owner)
    val signInAction = { controller.openProfileRoute(ProfileNavigation.SignIn) }
    val failed = stringResource(R.string.library_action_failed)
    val play = libraryPlayback(playback, snackbar, failed)
    val editor = libraryEditorNavigation(controller, model, owner)
    RefreshEditedLibrary(entry, model, owner)
    LaunchedEffect(model, failed) { model.failures.collect { snackbar.showSnackbar(failed) } }
    SyncLibraryFavorite(model, state)
    val actions = LibraryActions(
        profile = { controller.openProfileRoute(ProfileNavigation.Own) },
        search = { controller.openNested("search/library") },
        signIn = signInAction,
        retry = { owner?.let(model::refresh) },
        loadMore = { source -> owner?.let { model.loadMore(it, source) } },
        play = { item -> if (owner != null && model.owns(owner)) play(item) },
        openSaved = { item ->
            if (owner != null && model.owns(owner)) {
                controller.openNested(playlistViewerRoute(item.id, AppDestination.Library.route))
            }
        },
        mutate = { item, mutation -> if (owner != null && !disconnected) model.mutate(owner, item, mutation) },
        createPlaylist = { editor(playlistEditorRoute()) },
        editPlaylist = { editor(playlistEditorRoute(it.id)) },
        openJourney = { editor("$JOURNEYS_ROUTE/$it") },
        openDraft = {
            val journey = it.draft.input is com.soundscape.app.core.domain.model.LocalContentInput.Journey
            editor(if (journey) "$JOURNEYS_ROUTE/draft/${it.id}" else it.editorRoute())
        },
    )
    LibraryChrome(layout, playback, signInAction, { snackbar.showSnackbar(failed) },
        navigate = { controller.goToTab(it.route) }) {
        key(owner) {
            val covers = remember(state.collections) {
                state.collections.values.asSequence().flatMap { it.items }
                    .filterIsInstance<LibraryItem.Playlist>().filter { it.summary.isEditorial }
                    .associate { it.id to it.summary.coverPath }
            }
            LibraryScreen(state, layout, disconnected, actions, playlistCover = { id, modifier ->
                if (imageLoader != null) {
                    val request = MediaImageRequest(MediaObjectType.PLAYLIST, id)
                    key(disconnected) {
                        AsyncImage(request.coverModel(covers[id]),
                            null, imageLoader, modifier, contentScale = ContentScale.Crop)
                    }
                }
            }, playbackAvailable = playback != null)
        }
    }
}

private fun libraryEditorNavigation(
    controller: NavHostController, model: LibraryViewModel, owner: LibraryOwner?,
): (String) -> Unit = { route ->
    if (owner != null && model.owns(owner)) controller.navigate(route)
}

@Composable
private fun RefreshEditedLibrary(entry: NavBackStackEntry, model: LibraryViewModel, owner: LibraryOwner?) {
    LaunchedEffect(entry, owner) {
        entry.savedStateHandle.getStateFlow("journeyChanged", false).collect { changed ->
            if (changed && owner != null && model.owns(owner)) {
                model.refresh(owner, LibrarySource.Journeys)
                model.refresh(owner, LibrarySource.Own)
                entry.savedStateHandle["journeyChanged"] = false
            }
        }
    }
    LaunchedEffect(entry, model, owner) {
        entry.savedStateHandle.getStateFlow(PLAYLIST_EDITOR_RESULT, false).collect { saved ->
            if (saved && owner != null && model.owns(owner)) {
                model.refresh(owner, LibrarySource.Own)
                entry.savedStateHandle[PLAYLIST_EDITOR_RESULT] = false
            }
        }
    }
}

@Composable
private fun SyncLibraryFavorite(model: LibraryViewModel, state: LibraryState) {
    val favorite: HomeFavoriteViewModel = hiltViewModel()
    val heart by favorite.state.collectAsStateWithLifecycle()
    val owner = state.owner
    LaunchedEffect(owner, heart.key, heart.active, heart.loading) {
        val key = heart.key
        val matches = key?.let { LibraryOwner(it.account, it.identity) } == owner
        if (owner != null && matches && !heart.loading) {
            model.refresh(owner, LibrarySource.Favorites)
        }
    }
}

@Composable
internal fun LibraryChrome(layout: HomeLayout, playback: PlaybackViewModel?, signIn: () -> Unit,
    playbackError: suspend () -> Unit, navigate: (AppDestination) -> Unit, content: @Composable () -> Unit) {
    val portrait = layout == HomeLayout.Portrait
    val padding = if (portrait) Modifier else Modifier.navigationBarsPadding()
    Row(padding.fillMaxSize()) {
        if (!portrait) HomeNavigationRail(layout, AppDestination.Library, navigate)
        Column(Modifier.weight(1f)) {
            Box(Modifier.weight(1f)) { content() }
            if (playback != null) HomePlaybackBar(playback, layout, signIn, playbackError)
            if (portrait) AppBottomBar(AppDestination.Library.route, navigate = navigate)
        }
    }
}

@Composable
private fun libraryPlayback(
    playback: PlaybackViewModel?,
    snackbar: SnackbarHostState,
    error: String,
): (LibraryItem) -> Unit {
    val discovery = if (playback == null) null else hiltViewModel<DiscoveryPlayback>()
    val uri = LocalUriHandler.current
    LaunchedEffect(discovery, error) { discovery?.failures?.collect { snackbar.showSnackbar(error) } }
    return { item ->
        when (item) {
            is LibraryItem.Playlist -> playback?.playPlaylist(item.id)
            is LibraryItem.Favorite -> discovery?.play(item.track) { runCatching { uri.openUri(it.toString()) } }
            is LibraryItem.Journey -> item.journey.playlistId?.let { playback?.playPlaylist(it) }
            is LibraryItem.Draft -> Unit
        }
    }
}

private fun LibraryItem.Draft.editorRoute(): String {
    val editing = draft.basedOnServerRevision != null
    return if (draft.input is com.soundscape.app.core.domain.model.LocalContentInput.Pin) pinEditorRoute(id, editing)
    else playlistEditorRoute(id, editing)
}
