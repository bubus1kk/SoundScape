package com.soundscape.app.navigation

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SyncOutbox
import com.soundscape.app.presentation.editor.EditorPhase
import com.soundscape.app.presentation.editor.EditorTrack
import com.soundscape.app.presentation.editor.PlaylistEditorForm
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import com.soundscape.app.device.hapticsDebug
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class EditorSession(val account: UUID, val identity: UUID) {
    val scope get() = LocalAccountScope.Account(account)
}

internal data class EditorSnapshot(
    val owner: EditorSession? = null,
    val form: PlaylistEditorForm = PlaylistEditorForm(),
    val phase: EditorPhase = EditorPhase.Loading,
    val draft: LocalContentDraft? = null,
    val revision: Long? = null,
    val serverInput: PlaylistInput? = null,
    val initialInput: PlaylistInput? = null,
    val staged: File? = null,
    val stagedChanged: Boolean = false,
    val operation: SyncOperation? = null,
    val conflict: Playlist? = null,
) {
    val dirty get() = (initialInput != null && form.input != initialInput) || stagedChanged
    val changed get() = staged != null || form.input != serverInput
    val editable get() = phase == EditorPhase.Ready || (phase == EditorPhase.SaveFailed && operation == null)
}

@HiltViewModel
internal class PlaylistEditorViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val session: ProfileSession,
    private val reader: PlaylistReader,
    private val drafts: LocalContentDrafts,
    private val outbox: SyncOutbox,
    private val storage: PlaylistEditorStorage,
    private val delivery: PlaylistEditorDelivery,
    private val haptics: HapticFeedbackController,
) : ViewModel() {
    val editing = handle.get<Boolean>("editing") == true
    val id = handle.get<String>("playlistId")?.let(UUID::fromString)
        ?: handle.get<String>("createdPlaylist")?.let(UUID::fromString)
        ?: UUID.randomUUID().also { handle["createdPlaylist"] = it.toString() }
    val account = session.accountId
    val signIn = session.signInIdentity
    private val mutable = MutableStateFlow(EditorSnapshot())
    val state = mutable.asStateFlow()
    private val saved = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val exits = saved.asSharedFlow()
    private val reloads = MutableStateFlow(0)
    private var mutation: Job? = null

    init {
        viewModelScope.launch {
            session.restore()
            combine(account, signIn, reloads) { accountId, identity, reload ->
                val owner = if (accountId != null && identity != null) EditorSession(accountId, identity) else null
                owner to reload
            }.collectLatest { (owner, _) ->
                mutation?.cancel()
                mutable.value = EditorSnapshot(owner = owner)
                if (owner == null) mutable.value = EditorSnapshot(phase = EditorPhase.SignIn)
                else load(owner)
            }
        }
    }

    fun owns(owner: EditorSession): Boolean = account.value == owner.account && signIn.value == owner.identity

    fun reload() { reloads.update { it + 1 } }

    fun change(transform: (PlaylistEditorForm) -> PlaylistEditorForm) {
        val now = mutable.value
        val owner = now.owner ?: return
        if (now.editable && owns(owner)) mutable.value = now.copy(form = transform(now.form))
    }

    fun stage(bitmap: Bitmap?) = act { owner, before ->
        if (!before.editable) return@act
        if (bitmap == null) {
            storage.clearCover(owner.account, id)
            update(owner) { copy(staged = null, stagedChanged = true,
                form = form.copy(input = form.input.copy(coverPath = null))) }
        } else if (storage.stage(owner.account, id, bitmap)) {
            update(owner) { copy(staged = storage.cover(owner.account, id), stagedChanged = true) }
        } else update(owner) { copy(phase = EditorPhase.SaveFailed) }
    }

    fun back(keep: Boolean, discard: Boolean = false) = act { owner, before ->
        if (before.phase == EditorPhase.Saving) return@act
        val result = if (keep) delivery.persist(owner, id, before) else null
        if (!owns(owner)) return@act
        if (result is DomainResult.Failure) update(owner) { copy(phase = EditorPhase.SaveFailed) }
        else {
            if (result is DomainResult.Success) haptics.play(HapticEffect.Success)
            if (discard && before.stagedChanged) storage.clearCover(owner.account, id)
            if (owns(owner)) saved.tryEmit(false)
        }
    }

    fun save(offline: Boolean) = act { owner, initial ->
        when {
            initial.operation?.state is SyncOperationState.Retryable -> delivery.retry(owner)
            initial.editable && initial.form.valid -> saveInput(owner, initial, offline)
        }
    }

    fun resolve(keepLocal: Boolean) = act { owner, before ->
        val remote = before.conflict ?: return@act
        val operation = before.operation
        if (operation != null) {
            if (delivery.resolveQueued(owner, operation, remote, keepLocal) && !keepLocal && owns(owner)) reload()
        } else if (keepLocal) {
            saveInput(owner, before.copy(revision = remote.revision), offline = false)
        } else {
            delivery.discard(owner, id, before.draft)
            if (owns(owner)) reload()
        }
    }

    private suspend fun load(owner: EditorSession) {
        val draft = drafts.observe(owner.scope).first()
            .firstOrNull { it.id == id && it.input is LocalContentInput.Playlist }
        val remote = if (editing || draft?.basedOnServerRevision != null) reader.read(id).result else null
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (!owns(owner)) return
        val snapshot = editorLoaded(owner, id, remote, draft)
        val missing = snapshot.form.input.trackIds.filterNot(snapshot.form.tracks::containsKey)
        val tracks = snapshot.form.tracks + storage.metadata(missing)
        update(owner) {
            snapshot.copy(form = snapshot.form.copy(tracks = tracks),
                staged = storage.cover(owner.account, id).takeIf { snapshot.editable && it.isFile })
        }
        combine(drafts.observe(owner.scope), outbox.observe(owner.account)) { drafts, operations ->
            val stored = drafts.firstOrNull { it.id == id }
            stored to operations.firstOrNull { it.identity.idempotencyKey == stored?.queuedOperation }
        }.collectLatest { (stored, operation) ->
            val before = mutable.value
            if (!before.acceptsQueue(owner) || !owns(owner)) return@collectLatest
            if (operation != null) {
                val conflict = if (operation.state is SyncOperationState.Conflict) {
                    delivery.conflict(owner, id, operation)
                } else null
                update(owner) { copy(draft = stored, operation = operation, phase = operation.editorPhase(),
                    conflict = conflict) }
            } else if (before.wasDelivered(stored) && stored != null) {
                update(owner) { copy(draft = stored, operation = null, revision = stored.basedOnServerRevision,
                    phase = EditorPhase.Ready, serverInput = form.input, initialInput = form.input) }
                if (before.staged == null && owns(owner)) saved.tryEmit(true)
            }
        }
    }

    private suspend fun saveInput(owner: EditorSession, initial: EditorSnapshot, offline: Boolean) {
        update(owner) { copy(phase = EditorPhase.Saving) }
        val result = delivery.save(owner, id, initial, offline)
        hapticsDebug("PlaylistEditor save result=${result.javaClass.simpleName}")
        if (!owns(owner)) return
        result.confirmSave(haptics)
        if (!owns(owner)) return
        when (result) {
            EditorDeliveryResult.Saved -> saved.tryEmit(true)
            is EditorDeliveryResult.Queued -> {
                update(owner) {
                    copy(draft = result.draft, operation = result.operation, phase = EditorPhase.Queued,
                        initialInput = form.input)
                }
                delivery.retry(owner)
            }
            is EditorDeliveryResult.Failed -> update(owner) {
                val phase = if (result.conflict == null) EditorPhase.SaveFailed else EditorPhase.Conflict
                copy(draft = result.draft ?: draft, revision = initial.revision, phase = phase,
                    conflict = result.conflict)
            }
        }
    }

    private fun act(block: suspend (EditorSession, EditorSnapshot) -> Unit) {
        val before = mutable.value
        val owner = before.owner ?: return
        if (!owns(owner) || mutation?.isActive == true) return
        mutation = viewModelScope.launch { block(owner, before) }
    }

    private fun update(owner: EditorSession, change: EditorSnapshot.() -> EditorSnapshot) {
        if (owns(owner)) mutable.update { if (it.owner == owner) it.change() else it }
    }
}

private fun EditorSnapshot.wasDelivered(stored: LocalContentDraft?) =
    operation != null && stored?.syncedLocalRevision != null && stored.syncedLocalRevision == draft?.revision

private fun EditorSnapshot.acceptsQueue(owner: EditorSession) = this.owner == owner && phase != EditorPhase.Forbidden

internal fun editorLoaded(
    owner: EditorSession, id: UUID, remote: DomainResult<Playlist>?, draft: LocalContentDraft?,
): EditorSnapshot {
    val playlist = (remote as? DomainResult.Success)?.value
    val failure = (remote as? DomainResult.Failure)?.error
    val invalid = playlist != null && (playlist.id != id || playlist.ownerId != owner.account || playlist.isEditorial)
    val currentDraft = draft?.takeUnless { playlist != null && it.syncedLocalRevision == it.revision }
    val draftInput = (currentDraft?.input as? LocalContentInput.Playlist)?.input
    val blocked = when {
        invalid || failure in setOf(DomainError.NotFound, DomainError.Forbidden, DomainError.Unauthenticated) ->
            EditorPhase.Forbidden
        failure != null && draftInput == null -> EditorPhase.LoadFailed
        else -> null
    }
    if (blocked != null) return EditorSnapshot(owner = owner, phase = blocked)
    val server = playlist?.editorInput()
    val input = draftInput ?: server ?: PlaylistEditorForm().input
    val metadata = playlist?.items.orEmpty().associate {
        it.track.id to EditorTrack(it.track.id, it.track.title, it.track.artist)
    }
    val revision = if (currentDraft != null) currentDraft.basedOnServerRevision else playlist?.revision
    return EditorSnapshot(owner, PlaylistEditorForm(input, metadata), EditorPhase.Ready, draft,
        revision, server, input)
}

internal fun Playlist.editorInput() =
    PlaylistInput(title, visibility, items.map { it.track.id }, description, coverPath, genreIds, tagIds)

private fun SyncOperation.editorPhase() = when (state) {
    is SyncOperationState.Conflict -> EditorPhase.Conflict
    is SyncOperationState.Retryable, is SyncOperationState.Rejected -> EditorPhase.SaveFailed
    SyncOperationState.Pending, SyncOperationState.Running -> EditorPhase.Queued
}
