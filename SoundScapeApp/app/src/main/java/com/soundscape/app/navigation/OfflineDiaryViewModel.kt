package com.soundscape.app.navigation

import android.net.Uri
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
import com.soundscape.app.core.data.offline.OfflineSyncEngine
import com.soundscape.app.core.domain.model.DiaryDraft
import com.soundscape.app.core.domain.model.DiaryDraftInput
import com.soundscape.app.core.domain.model.DiaryDraftPhoto
import com.soundscape.app.core.domain.model.DiaryDraftScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.DiaryDraftRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.offline.OfflineWork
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
    private val engine: OfflineSyncEngine,
    private val work: OfflineWork,
) : ViewModel() {
    val account = profile.accountId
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

    fun submit(draft: DiaryDraft) = change(draft.scope) {
        engine.submitDiary(draft).also { result ->
            if (result is DomainResult.Success) work.enqueue(result.value.accountId)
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
            if (scope != account.value.diaryScope()) return@launch
            val failed = try {
                action() is DomainResult.Failure
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                true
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
    val editable = draft.queuedOperation == null
    val key = "${draft.scope}/${draft.id}/${draft.revision}"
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
    if (editable) {
        Row {
            OfflineAction(R.string.offline_save) {
                val parsed = runCatching { date.takeIf(String::isNotBlank)?.let(LocalDate::parse) }
                invalid = parsed.isFailure
                if (!invalid) model.save(draft, input.copy(title = title, eventDate = parsed.getOrNull(),
                    locationName = place.takeIf(String::isNotBlank), body = body))
            }
            OfflineAction(R.string.offline_delete) { model.delete(draft) }
        }
        OfflineAction(R.string.offline_diary_photo) { pick.launch("image/*") }
        input.photos.forEachIndexed { index, photo ->
            TextButton(onClick = { model.remove(draft, photo) }) {
                Text(stringResource(R.string.offline_diary_remove_photo, index + 1))
            }
        }
        if (draft.scope is DiaryDraftScope.Account) OfflineAction(R.string.offline_queue,
            enabled = title == input.title && date == input.eventDate?.toString().orEmpty() &&
                place == input.locationName.orEmpty() && body == input.body) { model.submit(draft) }
    } else Text(stringResource(R.string.offline_pending))
}

private fun UUID?.diaryScope(): DiaryDraftScope =
    this?.let { DiaryDraftScope.Account(it) } ?: DiaryDraftScope.DeviceLocal
