package com.soundscape.app.navigation

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DiaryDraft
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.diary.DiaryActions
import com.soundscape.app.presentation.diary.DiaryDestination
import com.soundscape.app.presentation.diary.DiaryRecord
import com.soundscape.app.presentation.diary.DiaryRecordStatus
import com.soundscape.app.presentation.diary.DiaryScreen
import com.soundscape.app.presentation.diary.DiaryScreenState
import java.util.UUID
import kotlinx.coroutines.launch

internal const val DIARY_ROUTE = "profile/diary"
internal const val OFFLINE_DIARY_ROUTE = "settings/offline-diary"

@Composable
internal fun DiaryRoute(
    controller: NavHostController, snackbar: SnackbarHostState, imageLoader: ImageLoader?, mapKey: String,
) {
    val model: DiaryViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val identity by model.identity.collectAsStateWithLifecycle()
    val current by model.state.collectAsStateWithLifecycle()
    val owner = diaryOwner(account, identity)
    val snapshot = current?.takeIf { it.owner == owner && model.owns(it.owner) }
    val sessionBlocked = snapshot?.load?.error?.blocksDiary() == true
    val drafts = if (sessionBlocked) emptyList() else snapshot?.localDrafts().orEmpty()
    val ui = snapshot?.screenState(drafts) ?: DiaryScreenState(loading = owner != null, guest = owner == null)
    val scope = rememberCoroutineScope()
    val unavailable = stringResource(R.string.entry_edit_later)
    val actions = DiaryActions(
        back = { controller.popBackStack() },
        signIn = { controller.openProfileRoute(ProfileNavigation.SignIn) },
        retry = model::refresh,
        navigate = { action ->
            if (owner != null && !sessionBlocked && model.owns(owner)) {
                when (action) {
                    DiaryDestination.Create -> controller.openProfileRoute(OFFLINE_DIARY_ROUTE)
                    is DiaryDestination.ResumeDraft ->
                        controller.openProfileRoute("$OFFLINE_DIARY_ROUTE?draftId=${action.draftId}")
                    is DiaryDestination.Open -> controller.openProfileRoute("$DIARY_ROUTE/${action.entryId}")
                    is DiaryDestination.Edit ->
                        scope.launch { snackbar.showSnackbar(unavailable) }
                }
            }
        },
    )
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refresh() }
    key(account, identity) {
        DiaryScreen(ui, actions, mapKey, cover = { record, modifier ->
            if (owner != null) {
                val draft = drafts.firstOrNull { it.id == record.id }
                DiaryCover(model, owner, record, draft, imageLoader, ui.offline, modifier)
            }
        }, track = { record ->
            if (owner != null) diaryTrack(model, owner, record.tracks.firstOrNull(), ui.offline) else null
        })
    }
}

private fun DiarySnapshot.localDrafts() = (drafts as? DomainResult.Success)?.value.orEmpty()

private fun DiarySnapshot.screenState(drafts: List<DiaryDraft>): DiaryScreenState {
    val states = operations.filter { it.isDiaryChange() }.associate { it.identity.objectId to it.state }
    val local = drafts.map { it.record(states[it.id]) }
    return DiaryScreenState(
        records = (local + load.entries.map { it.record(states[it.id]) }).distinctBy(DiaryRecord::id),
        loading = load.loading,
        failed = load.error != null || this.drafts is DomainResult.Failure,
        offline = offline,
        guest = load.error?.blocksDiary() == true,
    )
}

private fun DiaryEntry.record(sync: SyncOperationState?) = DiaryRecord(
    id, title, date, locationName, body, coordinates, trackIds, photos.size, visibility,
    when (sync) {
        is SyncOperationState.Conflict -> DiaryRecordStatus.Conflict
        is SyncOperationState.Rejected -> DiaryRecordStatus.Rejected
        null -> DiaryRecordStatus.Saved
        else -> DiaryRecordStatus.Pending
    },
    saved = true,
)

private fun DiaryDraft.record(state: SyncOperationState?) = DiaryRecord(
    id, input.title, input.eventDate, input.locationName, input.body, input.coordinates, input.trackIds,
    input.photos.size, input.visibility,
    when (state) {
        is SyncOperationState.Conflict -> DiaryRecordStatus.Conflict
        is SyncOperationState.Rejected -> DiaryRecordStatus.Rejected
        null -> if (queuedOperation == null) DiaryRecordStatus.Draft else DiaryRecordStatus.Pending
        else -> DiaryRecordStatus.Pending
    },
)

@Composable
private fun DiaryCover(
    model: DiaryViewModel, owner: DiaryOwner, record: DiaryRecord, draft: DiaryDraft?, loader: ImageLoader?,
    offline: Boolean, modifier: Modifier,
) {
    val request by produceState<com.soundscape.app.core.domain.model.MediaImageRequest?>(
        null, owner, record.id, record.photoCount, offline, draft != null,
    ) {
        value = if (draft == null && !offline) model.cover(owner, record.id) else null
    }
    val thumbnail by produceState<android.graphics.Bitmap?>(null, owner, draft) {
        value = draft?.let { model.draftCover(owner, it) }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (model.owns(owner)) {
            Icon(painterResource(R.drawable.ic_image_plus), null, tint = SoundScapeTheme.colors.primary)
            val bitmap = thumbnail
            if (bitmap != null) Image(bitmap.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
            else if (request != null && loader != null) {
                AsyncImage(request, null, loader, modifier, contentScale = ContentScale.Crop)
            }
        }
    }
}

@Composable
private fun diaryTrack(model: DiaryViewModel, owner: DiaryOwner, id: UUID?, offline: Boolean): String? {
    val track by produceState<com.soundscape.app.core.domain.repository.TrackMetadata?>(null, owner, id, offline) {
        value = id?.takeUnless { offline }?.let { model.track(owner, it) }
    }
    return track?.takeIf { model.owns(owner) }?.let { listOfNotNull(it.title, it.artists).joinToString(" · ") }
}
