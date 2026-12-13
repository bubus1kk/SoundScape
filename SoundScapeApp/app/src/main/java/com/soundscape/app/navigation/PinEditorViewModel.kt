package com.soundscape.app.navigation

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.ConflictChoice
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MAX_PIN_PHOTOS
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SyncOutbox
import com.soundscape.app.core.domain.usecase.validatedInput
import com.soundscape.app.presentation.editor.EditorPhase
import com.soundscape.app.presentation.editor.EditorTrack
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal data class PinEditorState(
    val owner: EditorSession? = null,
    val phase: EditorPhase = EditorPhase.Loading,
    val input: LocalContentInput.Pin = LocalContentInput.Pin(),
    val original: LocalContentInput.Pin = input,
    val draft: LocalContentDraft? = null,
    val revision: Long? = null,
    val tracks: Map<UUID, EditorTrack> = emptyMap(),
    val photos: Map<MediaReference, MediaImageRequest> = emptyMap(),
    val operation: SyncOperation? = null,
    val error: DomainError? = null,
    val completed: Boolean = false,
) {
    val editable get() = operation == null && phase in setOf(EditorPhase.Ready, EditorPhase.SaveFailed)
    val dirty get() = input != original
}

@HiltViewModel
internal class PinEditorViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val session: ProfileSession,
    private val storage: PinEditorStorage,
    private val outbox: SyncOutbox,
) : ViewModel() {
    val account = session.accountId
    val signIn = session.signInIdentity
    private val pinId = saved.get<String>("pinId")?.let(UUID::fromString)
    val editing = saved.get<Boolean>("editing") == true
    private val id = pinId ?: UUID.fromString(saved.get<String>("draftId") ?: UUID.randomUUID().toString()
        .also { saved["draftId"] = it })
    private val current = MutableStateFlow(PinEditorState())
    val state = current.asStateFlow()
    private var action: Job? = null
    private var watch: Job? = null

    init {
        viewModelScope.launch {
            combine(account, signIn) { owner, identity ->
                if (owner == null || identity == null) null else EditorSession(owner, identity)
            }.collectLatest { owner ->
                action?.cancel()
                watch?.cancel()
                current.value = when {
                    owner == null -> PinEditorState(phase = EditorPhase.SignIn)
                    !saved.claimPinEditor(owner) -> PinEditorState(phase = EditorPhase.Forbidden)
                    else -> storage.load(owner, id, editing, saved.initialPinInput())
                }
                if (owner != null && current.value.owner == owner) {
                    watch = viewModelScope.watchPinDelivery(owner, id, storage.drafts, outbox, current) {
                        session.ownsPinEditor(owner)
                    }
                }
            }
        }
    }

    fun change(update: (LocalContentInput.Pin) -> LocalContentInput.Pin) {
        val before = current.value
        if (before.editable && before.owner?.let(session::ownsPinEditor) == true) {
            current.value = before.copy(input = update(before.input), phase = EditorPhase.Ready, error = null)
        }
    }

    fun add(track: EditorTrack) {
        change { input ->
            if (track.id in input.trackIds || input.trackIds.size >= PIN_TRACK_LIMIT) input
            else input.copy(trackIds = input.trackIds + track.id)
        }
        val before = current.value
        if (before.editable && track.id in before.input.trackIds && before.owner?.let(session::ownsPinEditor) == true) {
            current.value = before.copy(tracks = before.tracks + (track.id to track))
        }
    }

    fun reload() = runEditorAction { owner, _ ->
        current.value = storage.load(owner, id, editing, saved.initialPinInput())
    }

    fun submit() = runEditorAction { owner, before ->
        val validation = before.input.validatedInput()
        if (validation is DomainResult.Failure) {
            current.value = before.copy(error = validation.error)
        } else if (before.editable) {
            val draft = persist(owner, before) ?: return@runEditorAction
            if (!session.ownsPinEditor(owner)) return@runEditorAction
            when (val result = storage.enqueue(draft)) {
                is DomainResult.Success -> {
                    current.value = before.copy(phase = EditorPhase.Queued, draft = draft,
                        operation = result.value, error = null)
                    storage.retry(owner)
                }
                is DomainResult.Failure -> current.value = before.copy(phase = EditorPhase.SaveFailed,
                    draft = draft, error = result.error)
            }
        }
    }

    fun addPhotos(uris: List<Uri>) = runEditorAction { owner, before ->
        if (!before.editable || uris.isEmpty()) return@runEditorAction
        val selected = uris.distinct()
        if (before.input.photos.size + selected.size > MAX_PIN_PHOTOS) {
            current.value = before.copy(error = DomainError.Validation("photos", "limit"))
            return@runEditorAction
        }
        var draft = persist(owner, before) ?: return@runEditorAction
        for (uri in selected) {
            if (!session.ownsPinEditor(owner)) return@runEditorAction
            val result = storage.attach(draft, uri)
            if (result is DomainResult.Failure) {
                current.value = current.value.copy(phase = EditorPhase.SaveFailed, error = result.error)
                return@runEditorAction
            }
            draft = (result as DomainResult.Success).value
            current.value = current.value.copy(draft = draft, input = draft.input as LocalContentInput.Pin)
        }
        current.value = current.value.copy(phase = EditorPhase.Ready)
    }

    suspend fun preview(draft: LocalContentDraft?, reference: MediaReference) =
        draft?.takeIf {
            it.scope == current.value.owner?.scope && current.value.owner?.let(session::ownsPinEditor) == true
        }
            ?.let { storage.preview(it, reference) }

    fun retry() = runEditorAction { owner, _ -> storage.retry(owner) }

    fun resolve(keepLocal: Boolean) = runEditorAction { owner, before ->
        val operation = before.operation ?: return@runEditorAction
        val choice = if (keepLocal) {
            val remote = (storage.pins.get(id) as? DomainResult.Success)?.value
            if (remote == null || remote.id != id || remote.ownerId != owner.account) {
                current.value = before.copy(error = DomainError.Network)
                return@runEditorAction
            }
            ConflictChoice.KeepLocal(UUID.randomUUID(), remote.revision)
        } else ConflictChoice.KeepRemote
        if (!session.ownsPinEditor(owner)) return@runEditorAction
        when (val result = storage.resolve(operation, choice)) {
            is DomainResult.Failure -> current.value = before.copy(error = result.error)
            is DomainResult.Success -> if (keepLocal) storage.retry(owner)
            else current.value = storage.load(owner, id, editing, saved.initialPinInput())
        }
    }

    fun leave(keep: Boolean, done: () -> Unit) = runEditorAction { owner, before ->
        if (before.editable && before.dirty) {
            if (keep && persist(owner, before) == null) return@runEditorAction
            if (!keep && before.draft != null &&
                storage.drafts.delete(owner.scope, id, before.draft.revision) is DomainResult.Failure
            ) {
                current.value = before.copy(error = DomainError.VersionConflict)
                return@runEditorAction
            }
        }
        if (session.ownsPinEditor(owner)) done()
    }

    private suspend fun persist(owner: EditorSession, before: PinEditorState): LocalContentDraft? {
        current.value = before.copy(phase = EditorPhase.Saving, error = null)
        return when (val result = storage.persist(owner, id, before.input, before.draft, before.revision)) {
            is DomainResult.Success -> {
                if (session.ownsPinEditor(owner)) current.value = current.value.copy(draft = result.value)
                result.value
            }
            is DomainResult.Failure -> {
                if (session.ownsPinEditor(owner)) {
                    current.value = before.copy(phase = EditorPhase.SaveFailed, error = result.error)
                }
                null
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun runEditorAction(block: suspend (EditorSession, PinEditorState) -> Unit) {
        val before = current.value
        val owner = before.owner ?: return
        if (action?.isActive == true || !session.ownsPinEditor(owner)) return
        action = viewModelScope.launch {
            try {
                block(owner, before)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (session.ownsPinEditor(owner)) current.value = current.value.copy(
                    phase = if (current.value.operation != null) EditorPhase.Queued else EditorPhase.SaveFailed,
                    error = DomainError.Unexpected,
                )
            }
        }
    }
}

private const val PIN_TRACK_LIMIT = 100
