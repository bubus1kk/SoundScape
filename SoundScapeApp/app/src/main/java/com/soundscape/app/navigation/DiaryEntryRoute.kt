package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.diary.DiaryEntryScreen
import com.soundscape.app.presentation.diary.EntryActions
import com.soundscape.app.presentation.diary.EntryDeletion
import com.soundscape.app.presentation.diary.EntryProblem
import com.soundscape.app.presentation.diary.EntryUi
import com.soundscape.app.presentation.home.HomeRecording
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
internal fun DiaryEntryRoute(
    controller: NavHostController, snackbar: SnackbarHostState, loader: ImageLoader?, mapKey: String,
    destination: NavBackStackEntry,
) {
    val id = remember(destination) { UUID.fromString(destination.arguments?.getString("entryId")) }
    val model: DiaryEntryViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val identity by model.identity.collectAsStateWithLifecycle()
    val owner = diaryOwner(account, identity)
    val parent = remember(destination) {
        controller.previousBackStackEntry?.takeIf { it.destination.route == DIARY_ROUTE }
    }
    val list = parent?.let { hiltViewModel<DiaryViewModel>(it) }
    val offline by model.offline.collectAsState(false)
    val operations by model.operations.collectAsStateWithLifecycle()
    val operation = operations.firstOrNull { it.identity.objectId == id && it.accountId == account }
    val read by model.read.collectAsStateWithLifecycle()
    val deletion by model.deletion.collectAsStateWithLifecycle()
    val edited by destination.savedStateHandle.getStateFlow(DIARY_ENTRY_EDITED, false).collectAsStateWithLifecycle()
    key(owner, id) {
        val cached = remember {
            list?.state?.value?.takeIf { it.owner == owner }?.load?.entries
                ?.firstOrNull { it.id == id && it.ownerId == account }
        }
        var attempt by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(true) }
        OnDiaryEdited(destination, edited) { attempt++ }
        LaunchedEffect(owner, offline, attempt, operation) {
            model.bind(owner)
            loading = true
            if (owner != null) model.load(owner, id, cached)
            loading = false
        }
        val active = owner != null && model.owns(owner)
        val entry = visibleEntry(active, read, cached, loading)
        val playback by model.player.state.collectAsStateWithLifecycle()
        val playing = playback.queue.current?.trackId?.takeIf { playback.status == PlaybackStatus.PLAYING }
        val state = EntryUi(entry, problem(owner, read?.error, offline, loading),
            notice(operation?.state, offline, loading, read?.error), deletion,
            canModify(active, operation == null, read, loading), playing)
        val actions = entryActions(model, owner, entry, controller, snackbar, offline) { attempt++ }
        LaunchedEffect(deletion) {
            if (active && deletion in listOf(EntryDeletion.Pending, EntryDeletion.Done)) {
                if (controller.currentBackStackEntry == destination) controller.popBackStack()
            }
        }
        key(entry?.revision, attempt, offline) {
            DiaryEntryScreen(state, actions, mapKey, offline, photo = { index, modifier, fit ->
                owner?.let {
                    EntryPhoto(loader, index, modifier, fit, { model.owns(it) }) { model.photos(it, id) }
                }
            }, track = { trackId ->
                val track by produceState<Track?>(null, trackId) {
                    if (owner != null) value = model.track(owner, trackId)
                }
                track
            })
        }
    }
}

private fun visibleEntry(active: Boolean, read: EntryRead?, cached: DiaryEntry?, loading: Boolean) =
    if (active && read != null) read.entry else cached.takeIf { loading && read == null }

private fun canModify(active: Boolean, idle: Boolean, read: EntryRead?, loading: Boolean) =
    active && idle && read?.entry != null && !loading

private fun problem(owner: DiaryOwner?, error: DomainError?, offline: Boolean, loading: Boolean) = when {
    owner == null || error == DomainError.Unauthenticated ||
        error is DomainError.SessionUnavailable -> EntryProblem.Guest
    loading -> null
    error == DomainError.Forbidden || error == DomainError.NotFound -> EntryProblem.Missing
    offline -> EntryProblem.Offline
    else -> EntryProblem.Failed
}

private fun notice(sync: SyncOperationState?, offline: Boolean, loading: Boolean, error: DomainError?) = when {
    sync is SyncOperationState.Conflict -> R.string.diary_conflict
    sync is SyncOperationState.Rejected -> R.string.diary_rejected
    sync != null -> R.string.diary_pending
    offline -> R.string.diary_offline
    loading -> R.string.entry_refresh
    error != null -> R.string.entry_cached
    else -> null
}

@Composable
private fun entryActions(
    model: DiaryEntryViewModel, owner: DiaryOwner?, entry: DiaryEntry?, controller: NavHostController,
    snackbar: SnackbarHostState, offline: Boolean, retry: () -> Unit,
): EntryActions {
    val scope = rememberCoroutineScope()
    val start = rememberHomeRecordingAction(snackbar) { owner != null && model.owns(owner) }
    return EntryActions(
        back = { controller.popBackStack() },
        retry = retry,
        signIn = { controller.openProfileRoute(ProfileNavigation.SignIn) },
        edit = { if (it.entryId == entry?.id && owner != null && model.owns(owner)) {
            controller.openProfileRoute(diaryEditorRoute(it.entryId))
        } },
        delete = { if (owner != null && entry != null) model.delete(owner, entry, offline) },
        cancel = { model.deletion.value = EntryDeletion.None },
        play = { track ->
            if (owner != null && model.owns(owner)) {
                val player = model.player
                val current = player.state.value
                if (track.availability == TrackAvailability.IN_APP && current.queue.current?.trackId == track.id &&
                    current.status in listOf(PlaybackStatus.PLAYING, PlaybackStatus.PAUSED)) {
                    scope.launch { if (current.status == PlaybackStatus.PLAYING) player.pause() else player.resume() }
                } else start(HomeRecording(track.id, track))
            }
        },
    )
}

@Composable
internal fun EntryPhoto(
    loader: ImageLoader?, index: Int, modifier: Modifier, fit: Boolean, owns: () -> Boolean,
    load: suspend () -> List<MediaImageRequest>?,
) {
    var retry by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val photos by key(retry) {
        produceState<List<MediaImageRequest>?>(null) {
            value = load().orEmpty()
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        key(index, retry) {
            val request = photos?.getOrNull(index)
            var failed by remember { mutableStateOf(false) }
            var loading by remember { mutableStateOf(true) }
            when {
                photos == null -> CircularProgressIndicator()
                request == null || loader == null || failed ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.entry_photo_error))
                        TextButton({ retry++ }) { Text(stringResource(R.string.diary_retry)) }
                    }
                owns() -> {
                    if (loading) CircularProgressIndicator()
                    AsyncImage(request, stringResource(R.string.entry_photos), loader, Modifier.fillMaxSize(),
                        contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                        onSuccess = { loading = false }, onError = { failed = true })
                }
            }
        }
    }
}

@Composable
private fun OnDiaryEdited(destination: NavBackStackEntry, edited: Boolean, refresh: () -> Unit) {
    LaunchedEffect(edited) {
        if (edited) {
            destination.savedStateHandle[DIARY_ENTRY_EDITED] = false
            refresh()
        }
    }
}
