package com.soundscape.app.navigation

import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.soundscape.app.core.data.diary.importDiaryImage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.soundscape.app.R
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import com.soundscape.app.core.domain.model.DiaryDraft
import com.soundscape.app.core.domain.model.DiaryDraftInput
import com.soundscape.app.core.domain.model.DiaryDraftPhoto
import com.soundscape.app.core.domain.model.DiaryDraftScope
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.DiaryDraftRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import dagger.hilt.android.lifecycle.HiltViewModel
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

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
internal class OfflineDiaryViewModel @Inject constructor(
    profile: ProfileSession,
    private val repository: DiaryDraftRepository,
    val files: DiaryDraftPhotoStore,
    private val publisher: com.soundscape.app.core.data.offline.DraftPublisher,
    connectivity: com.soundscape.app.core.domain.repository.ProfileRepository,
) : ViewModel() {
    val identity = profile.signInIdentity
    val account = profile.accountId
    val offline = connectivity.offline
    val busy = MutableStateFlow(false)
    val published = MutableStateFlow<UUID?>(null)
    val error = MutableStateFlow<Pair<DiaryDraftScope, DomainError>?>(null)
    val state = account.flatMapLatest { owner ->
        val scope = owner.diaryScope()
        repository.observe(scope).map { scope to it }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)


    fun save(draft: DiaryDraft, input: DiaryDraftInput, local: Boolean) = change(draft.scope) {
        val result = store(draft, input)
        if (result is DomainResult.Success && !local) {
            publisher.publishDiary(result.value, input.visibility).also { finish(draft, it) }
        } else result.also { finish(draft, it) }
    }

    private fun finish(draft: DiaryDraft, result: DomainResult<*>) {
        if (result is DomainResult.Success && account.value.diaryScope() == draft.scope) published.value = draft.id
    }

    fun delete(draft: DiaryDraft) = change(draft.scope) {
        repository.delete(draft.scope, draft.id, draft.revision).also { finish(draft, it) }
    }

    fun attach(draft: DiaryDraft, input: DiaryDraftInput, uri: Uri) = change(draft.scope) {
        val photo = files.importDiaryImage(uri)
        var retained = false
        try {
            if (draft.scope != account.value.diaryScope()) return@change DomainResult.Success(Unit)
            store(draft, input.copy(photos = input.photos + DiaryDraftPhoto(photo))).also {
                retained = it is DomainResult.Success
            }
        } finally {
            if (!retained) withContext(NonCancellable) { files.release(listOf(photo)) }
        }
    }

    private suspend fun store(draft: DiaryDraft, input: DiaryDraftInput): DomainResult<DiaryDraft> {
        val privateInput = input.copy(visibility = com.soundscape.app.core.domain.model.Visibility.PRIVATE)
        if (draft.revision > 0 && privateInput == draft.input) return DomainResult.Success(draft)
        return repository.save(draft.scope, draft.id, privateInput, draft.revision.takeIf { it > 0 })
    }

    private fun change(scope: DiaryDraftScope, action: suspend () -> DomainResult<*>) {
        viewModelScope.launch {
            if (scope != account.value.diaryScope() || !busy.compareAndSet(false, true)) return@launch
            error.value = null
            val failed = try {
                (action() as? DomainResult.Failure)?.error
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                DomainError.Unexpected
            } finally {
                busy.value = false
            }
            error.value = failed?.let { scope to it }
        }
    }
}


private fun UUID?.diaryScope(): DiaryDraftScope =
    this?.let { DiaryDraftScope.Account(it) } ?: DiaryDraftScope.DeviceLocal

@Composable
internal fun OfflineDiaryRoute(draftId: String? = null, back: () -> Unit) {
    val model: OfflineDiaryViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val identity by model.identity.collectAsStateWithLifecycle()
    val loaded by model.state.collectAsStateWithLifecycle()
    val scope = account.diaryScope()
    androidx.compose.runtime.key(scope, identity, draftId) {
        val id = rememberSaveable { draftId ?: UUID.randomUUID().toString() }
        val state = loaded?.takeIf { it.first == scope }?.second
        val draft = (state as? DomainResult.Success)?.value?.find { it.id.toString() == id && it.scope == scope }
        val done by model.published.collectAsStateWithLifecycle()
        LaunchedEffect(done) { if (done?.toString() == id) back() }
        when {
            account == null || identity == null -> DiaryEditorMessage(R.string.saved_diary_editor_unavailable, back)
            state == null -> DiaryEditorMessage(R.string.saved_diary_editor_loading, back)
            state is DomainResult.Failure || (draft == null && draftId != null) ->
                DiaryEditorMessage(R.string.saved_diary_editor_unavailable, back)
            else -> DraftForm(draft ?: DiaryDraft(UUID.fromString(id), scope, DiaryDraftInput(),
                java.time.Instant.EPOCH, java.time.Instant.EPOCH, 0), model, back)
        }
    }
}

@Composable
private fun DraftForm(draft: DiaryDraft, model: OfflineDiaryViewModel, back: () -> Unit) {
    val busy by model.busy.collectAsStateWithLifecycle()
    val offline by model.offline.collectAsStateWithLifecycle(initialValue = true)
    val error by model.error.collectAsStateWithLifecycle()
    val form = rememberDiaryForm(draft.input)
    LaunchedEffect(draft.input.photos) { form.updatePhotos(draft.input.photos.map { it.id.toString() }) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) model.attach(draft, form.input(draft.input), uri)
    }
    val controls = DiaryFormActions(back, save = { local -> model.save(draft, form.input(draft.input), local) },
        addPhoto = { picker.launch("image/*") },
        delete = if (draft.revision > 0) ({ model.delete(draft) }) else null)
    val cause = error?.takeIf { it.first == draft.scope }?.second
    val status = DiaryFormStatus(busy, offline, cause != null, cause = cause)
    DiaryForm(form, controls, status, draft.input.photos.size) { index ->
        DiaryThumbnail(draft.input.photos[index].id, model.files)
    }
}

@Composable
internal fun DiaryThumbnail(id: UUID, files: DiaryDraftPhotoStore) {
    androidx.compose.runtime.key(id) {
        val bitmap by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, id) {
            value = files.thumbnail(id)
        }
        bitmap?.let {
            androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
    }
}
