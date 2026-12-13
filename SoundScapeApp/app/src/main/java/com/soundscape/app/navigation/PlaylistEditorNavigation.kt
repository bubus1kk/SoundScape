package com.soundscape.app.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.playback.HomePlaybackBar
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.editor.EditorActions
import com.soundscape.app.presentation.editor.EditorDecisionDialog
import com.soundscape.app.presentation.editor.EditorPhase
import com.soundscape.app.presentation.editor.EditorScreenState
import com.soundscape.app.presentation.editor.EditorTrackPicker
import com.soundscape.app.presentation.editor.PlaylistEditorScreen
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID
import kotlinx.coroutines.flow.Flow

internal const val PLAYLIST_EDITOR_ROUTE = "playlist-editor?playlistId={playlistId}&editing={editing}"
internal const val PLAYLIST_EDITOR_RESULT = "playlistEditorSaved"

internal fun playlistEditorRoute(id: UUID? = null, editing: Boolean = id != null): String =
    if (id == null) "playlist-editor" else "playlist-editor?playlistId=$id&editing=$editing"

internal fun NavGraphBuilder.installPlaylistScreens(
    controller: NavHostController, layout: HomeLayout, playback: PlaybackViewModel?, offline: Flow<Boolean>?,
    imageLoader: ImageLoader?, snackbar: SnackbarHostState,
) {
    installPlaylistViewer(controller, layout, playback, offline, imageLoader, snackbar)
    composable(PLAYLIST_EDITOR_ROUTE, arguments = listOf(
        navArgument("playlistId") { type = NavType.StringType; nullable = true; defaultValue = null },
        navArgument("editing") { type = NavType.BoolType; defaultValue = false },
    )) {
        EditorDestination(controller, layout, playback, offline, imageLoader, snackbar)
    }
}

@Composable
private fun EditorDestination(
    controller: NavHostController, layout: HomeLayout, playback: PlaybackViewModel?, offline: Flow<Boolean>?,
    imageLoader: ImageLoader?, snackbar: SnackbarHostState,
) {
    val model: PlaylistEditorViewModel = hiltViewModel()
    val snapshot by model.state.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val identity by model.signIn.collectAsStateWithLifecycle()
    val visible = snapshot.takeIf {
        it.owner?.let { owner -> owner.account == account && owner.identity == identity && model.owns(owner) }
            ?: (account == null && identity == null)
    } ?: EditorSnapshot()
    val disconnected = offline?.collectAsStateWithLifecycle(initialValue = false)?.value == true
    val signIn = { controller.openProfileRoute(ProfileNavigation.SignIn) }
    var pendingTab by remember(visible.owner) { mutableStateOf<AppDestination?>(null) }
    val goBack: () -> Unit = {
        val tab = pendingTab
        if (tab == null) controller.popBackStack() else controller.goToTab(tab.route)
    }
    val latestBack by rememberUpdatedState(goBack)
    LaunchedEffect(model) {
        model.exits.collect { confirmed ->
            if (confirmed) controller.previousBackStackEntry?.savedStateHandle?.set(PLAYLIST_EDITOR_RESULT, true)
            latestBack()
        }
    }
    val error = stringResource(R.string.playlist_editor_error)
    key(visible.owner) {
        val navigate: (AppDestination) -> Unit = { tab ->
            when {
                visible.phase == EditorPhase.Saving -> Unit
                visible.dirty -> pendingTab = tab
                else -> controller.goToTab(tab.route)
            }
        }
        EditorShell(layout, playback, navigate, signIn, { snackbar.showSnackbar(error) }) {
            EditorContent(model, visible, disconnected, goBack, signIn, imageLoader,
                pendingTab != null, { pendingTab = null })
        }
    }
}

@Composable
private fun EditorContent(
    model: PlaylistEditorViewModel, snapshot: EditorSnapshot, offline: Boolean,
    goBack: () -> Unit, signIn: () -> Unit, imageLoader: ImageLoader?,
    tabPending: Boolean, cancelTab: () -> Unit,
) {
    var picker by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val cover = rememberEditorCover(model::stage)
    val back: () -> Unit = {
        when {
            snapshot.phase == EditorPhase.Saving -> Unit
            snapshot.dirty && snapshot.editable -> discard = true
            else -> goBack()
        }
    }
    BackHandler(onBack = back)
    val input = snapshot.form.input
    val state = EditorScreenState(snapshot.form, snapshot.phase, model.editing, snapshot.changed,
        input.coverPath != null || snapshot.staged != null, offline, offline && snapshot.staged != null,
        locked = snapshot.operation != null,
        canRetryQueued = snapshot.operation?.state is SyncOperationState.Retryable)
    val actions = EditorActions(back, { model.change { form -> form.copy(input = it) } }, cover.openMenu,
        { picker = true }, { model.change { form -> form.remove(it) } },
        { from, to -> model.change { form -> form.move(from, to) } }, { model.save(offline) }, model::reload, signIn)
    PlaylistEditorScreen(state, actions) { modifier ->
        EditorArtworkImage(snapshot, model.id, imageLoader, modifier)
    }
    cover.Dialogs(state.hasCover)
    if (picker) TrackPickerRoute(snapshot, offline, model) { picker = false }
    EditorDecisions(model, snapshot, discard || tabPending, { discard = false }, cancelTab)
}

@Composable
private fun EditorArtworkImage(
    snapshot: EditorSnapshot, id: UUID, imageLoader: ImageLoader?, modifier: Modifier,
) {
    val image = snapshot.staged ?: snapshot.form.input.coverPath?.let {
        MediaImageRequest(MediaObjectType.PLAYLIST, id)
    }
    if (image != null && imageLoader != null) {
        AsyncImage(image, null, imageLoader, modifier, contentScale = ContentScale.Crop)
    }
}

@Composable
private fun EditorShell(
    layout: HomeLayout, playback: PlaybackViewModel?, navigate: (AppDestination) -> Unit,
    signIn: () -> Unit, error: suspend () -> Unit, content: @Composable () -> Unit,
) {
    val portrait = layout == HomeLayout.Portrait
    Row(Modifier.fillMaxSize().imePadding().then(if (portrait) Modifier else Modifier.navigationBarsPadding())) {
        if (!portrait) HomeNavigationRail(layout, AppDestination.Library, navigate)
        Column(Modifier.weight(1f)) {
            Box(Modifier.weight(1f)) { content() }
            if (playback != null) HomePlaybackBar(playback, layout, signIn, error)
            if (portrait) AppBottomBar(AppDestination.Library.route, navigate = navigate)
        }
    }
}

@Composable
private fun TrackPickerRoute(
    snapshot: EditorSnapshot, offline: Boolean, model: PlaylistEditorViewModel, close: () -> Unit,
) {
    val search: PlaylistEditorSearch = hiltViewModel()
    val results by search.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { search.query("") }
    val visible = if (results.query.isBlank()) results.copy(results = snapshot.form.tracks.values.toList()) else results
    EditorTrackPicker(visible, snapshot.form.input.trackIds, offline, search::query,
        { model.change { form -> form.add(it) } }, search::more, close = close)
}

@Composable
private fun EditorDecisions(
    model: PlaylistEditorViewModel, snapshot: EditorSnapshot, discard: Boolean, close: () -> Unit,
    cancelTab: () -> Unit,
) {
    val activeConflict = snapshot.phase == EditorPhase.Conflict
    var later by remember(snapshot.conflict?.revision, snapshot.operation?.identity?.idempotencyKey) {
        mutableStateOf(false)
    }
    if (activeConflict && !later) {
        EditorDecisionDialog(true, snapshot.form.input.title, snapshot.form.input.trackIds.size,
            snapshot.conflict?.title, snapshot.conflict?.items?.size ?: 0,
            { model.resolve(true) }, { model.resolve(false) }, { later = true })
    } else if (discard) {
        EditorDecisionDialog(false, snapshot.form.input.title, snapshot.form.input.trackIds.size,
            first = { close(); model.back(keep = true) }, second = { close(); cancelTab() },
            third = { close(); model.back(keep = false, discard = true) })
    }
}
