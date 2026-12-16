package com.soundscape.app.navigation

import android.net.Uri
import androidx.compose.runtime.LaunchedEffect
import com.soundscape.app.presentation.editor.EditorTrackPicker
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.soundscape.app.R
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import com.soundscape.app.core.domain.model.DiaryDraft
import com.soundscape.app.core.domain.model.DiaryDraftInput
import com.soundscape.app.core.domain.model.DiaryDraftPhoto
import com.soundscape.app.core.domain.model.DiaryDraftScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.DiaryDraftRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Owns the minimal UI for the existing Room diary draft repository. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
internal class OfflineDiaryViewModel @Inject constructor(
    profile: ProfileSession,
    private val repository: DiaryDraftRepository,
    private val files: DiaryDraftPhotoStore,
    private val publisher: com.soundscape.app.core.data.offline.DraftPublisher,
    connectivity: com.soundscape.app.core.domain.repository.ProfileRepository,
) : ViewModel() {
    val account = profile.accountId
    val offline = connectivity.offline
    val busy = MutableStateFlow(false)
    val published = MutableStateFlow<UUID?>(null)
    val error = MutableStateFlow<DiaryDraftScope?>(null)
    val state = account.flatMapLatest { owner ->
        val scope = owner.diaryScope()
        repository.observe(scope).map { scope to it }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    fun create(scope: DiaryDraftScope) = change(scope) {
        repository.save(scope, UUID.randomUUID(), DiaryDraftInput(), null)
    }

    fun save(draft: DiaryDraft, input: DiaryDraftInput) = change(draft.scope) { saveDraft(draft, input) }
    fun delete(draft: DiaryDraft) = change(draft.scope) { repository.delete(draft.scope, draft.id, draft.revision) }

    fun submit(draft: DiaryDraft, input: DiaryDraftInput) = change(draft.scope) {
        val saved = if (input == draft.input) DomainResult.Success(draft) else saveDraft(draft, input)
        when (saved) {
            is DomainResult.Failure -> saved
            is DomainResult.Success -> publisher.publishDiary(saved.value).also {
                if (it is DomainResult.Success) published.value = draft.id
            }
        }
    }

    fun attach(draft: DiaryDraft, uri: Uri) = change(draft.scope) {
        val photo = files.import(uri)
        var retained = false
        try {
            if (draft.scope != account.value.diaryScope()) return@change DomainResult.Success(Unit)
            saveDraft(draft, draft.input.copy(photos = draft.input.photos + DiaryDraftPhoto(photo))).also {
                retained = it is DomainResult.Success
            }
        } finally {
            if (!retained) withContext(NonCancellable) { files.release(listOf(photo)) }
        }
    }

    fun remove(draft: DiaryDraft, photo: DiaryDraftPhoto) =
        save(draft, draft.input.copy(photos = draft.input.photos - photo))

    private suspend fun saveDraft(draft: DiaryDraft, input: DiaryDraftInput) =
        repository.save(draft.scope, draft.id, input, draft.revision)

    private fun change(scope: DiaryDraftScope, action: suspend () -> DomainResult<*>) {
        viewModelScope.launch {
            if (scope != account.value.diaryScope() || !busy.compareAndSet(false, true)) return@launch
            val failed = try {
                action() is DomainResult.Failure
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                true
            } finally {
                busy.value = false
            }
            error.value = scope.takeIf { failed }
        }
    }
}

/** Shows local diary drafts and their imported photos. */
@Composable
internal fun OfflineDiaryRoute(draftId: String? = null, back: () -> Unit) {
    val model: OfflineDiaryViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val loaded by model.state.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val published by model.published.collectAsStateWithLifecycle()
    LaunchedEffect(published) { if (published != null) back() }
    val scope = account.diaryScope()
    val state = loaded?.takeIf { it.first == scope }?.second
    LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OfflineAction(R.string.offline_back, onClick = back)
            Text(stringResource(R.string.offline_diary))
            if (draftId == null) OfflineAction(R.string.offline_diary_create) { model.create(scope) }
            if (error == scope || state is DomainResult.Failure) Text(stringResource(R.string.offline_action_failed))
        }
        val drafts = (state as? DomainResult.Success)?.value.orEmpty()
            .filter { draftId == null || it.id.toString() == draftId }
        items(drafts, key = { it.id }) { draft -> DiaryDraftEditor(draft, model) }
    }
}

@Composable
private fun DiaryDraftEditor(draft: DiaryDraft, model: OfflineDiaryViewModel) {
    val input = draft.input
    val editable = !model.busy.collectAsStateWithLifecycle().value
    val offline by model.offline.collectAsStateWithLifecycle(initialValue = true)
    val key = "${draft.scope}/${draft.id}"
    var title by rememberSaveable(key) { mutableStateOf(input.title) }
    var date by rememberSaveable(key) { mutableStateOf(input.eventDate?.toString().orEmpty()) }
    var place by rememberSaveable(key) { mutableStateOf(input.locationName.orEmpty()) }
    var body by rememberSaveable(key) { mutableStateOf(input.body) }
    var invalid by rememberSaveable(key) { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { model.attach(draft, it) }
    }
    OutlinedTextField(title, { title = it }, enabled = editable,
        label = { Text(stringResource(R.string.offline_title)) })
    OutlinedTextField(date, { date = it }, enabled = editable,
        label = { Text(stringResource(R.string.offline_diary_date)) })
    OutlinedTextField(place, { place = it }, enabled = editable,
        label = { Text(stringResource(R.string.offline_diary_place)) })
    OutlinedTextField(body, { body = it }, enabled = editable,
        label = { Text(stringResource(R.string.offline_diary_body)) })
    if (invalid) Text(stringResource(R.string.offline_invalid_fields))
    fun fields(): DiaryDraftInput? {
        val parsed = runCatching { date.takeIf(String::isNotBlank)?.let(LocalDate::parse) }
        invalid = parsed.isFailure
        return if (invalid) null else input.copy(title = title, eventDate = parsed.getOrNull(),
            locationName = place.takeIf(String::isNotBlank), body = body)
    }
    if (editable) {
        DiaryTracks(draft, model, offline)
        Row {
            OfflineAction(R.string.save_to_device) {
                fields()?.let { model.save(draft, it) }
            }
            OfflineAction(R.string.offline_delete) { model.delete(draft) }
        }
        OfflineAction(R.string.offline_diary_photo) { pick.launch("image/*") }
        input.photos.forEachIndexed { index, photo ->
            TextButton(onClick = { model.remove(draft, photo) }) {
                Text(stringResource(R.string.offline_diary_remove_photo, index + 1))
            }
        }
        if (draft.scope is DiaryDraftScope.Account) OfflineAction(R.string.offline_publish, !offline) {
            fields()?.let { model.submit(draft, it) }
        }
    }
}

private fun UUID?.diaryScope(): DiaryDraftScope =
    this?.let { DiaryDraftScope.Account(it) } ?: DiaryDraftScope.DeviceLocal

@Composable
private fun DiaryTracks(draft: DiaryDraft, model: OfflineDiaryViewModel, offline: Boolean) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val ids = draft.input.trackIds
    OfflineAction(R.string.diary_add_music) { choosing = true }
    ids.forEachIndexed { index, id ->
        TextButton(onClick = { model.save(draft, draft.input.copy(trackIds = ids - id)) }) {
            Text(stringResource(R.string.diary_remove_music, index + 1))
        }
    }
    if (choosing) {
        val search: PlaylistEditorSearch = hiltViewModel()
        val result by search.state.collectAsStateWithLifecycle()
        LaunchedEffect(search, draft.scope) { search.query("", browse = true) }
        EditorTrackPicker(result, ids, offline, { search.query(it, browse = true) }, { track ->
            if (track.id !in ids) model.save(draft, draft.input.copy(trackIds = ids + track.id))
            choosing = false
        }, search::more, retry = { search.query(result.query, browse = true) }, close = { choosing = false })
    }
}

@Composable
private fun OfflineAction(@androidx.annotation.StringRes title: Int, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) { Text(stringResource(title)) }
}
