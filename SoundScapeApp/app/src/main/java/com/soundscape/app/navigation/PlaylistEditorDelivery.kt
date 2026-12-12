package com.soundscape.app.navigation

import com.soundscape.app.core.data.offline.OfflineSyncEngine
import com.soundscape.app.core.domain.model.ConflictChoice
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.offline.OfflineWork
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

internal sealed interface EditorDeliveryResult {
    data class Failed(val draft: LocalContentDraft? = null, val conflict: Playlist? = null) : EditorDeliveryResult
    data class Queued(val draft: LocalContentDraft, val operation: SyncOperation) : EditorDeliveryResult
    data object Saved : EditorDeliveryResult
}

internal suspend fun EditorDeliveryResult.confirmSave(haptics: HapticFeedbackController) {
    if (this is EditorDeliveryResult.Saved || this is EditorDeliveryResult.Queued) haptics.play(HapticEffect.Success)
}

internal class PlaylistEditorDelivery @Inject constructor(
    private val session: ProfileSession,
    private val reader: PlaylistReader,
    private val drafts: LocalContentDrafts,
    private val sync: OfflineSyncEngine,
    private val work: OfflineWork,
    private val storage: PlaylistEditorStorage,
) {
    suspend fun persist(owner: EditorSession, id: UUID, snapshot: EditorSnapshot) =
        storage.saveDraft(owner.scope, id, snapshot.form.input, snapshot.draft, snapshot.revision)

    suspend fun save(owner: EditorSession, id: UUID, snapshot: EditorSnapshot, offline: Boolean): EditorDeliveryResult {
        val persisted = persist(owner, id, snapshot)
        val draft = (persisted as? DomainResult.Success)?.value
        return when {
            draft == null || !owner.active() -> EditorDeliveryResult.Failed(draft)
            offline -> queue(draft)
            else -> send(owner, id, snapshot, draft)
        }
    }

    suspend fun retry(owner: EditorSession) {
        try {
            if (owner.active()) work.enqueue(owner.account)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalStateException) {
            // The durable request remains in Room for the next explicit sync attempt.
        }
    }

    suspend fun conflict(owner: EditorSession, id: UUID, operation: SyncOperation?): Playlist? {
        if (operation != null) sync.conflictVersion(operation)
        val response = reader.read(id)
        if (response.retainedAfter != null || !owner.active()) return null
        return (response.result as? DomainResult.Success)?.value?.takeIf {
            it.id == id && it.ownerId == owner.account && !it.isEditorial
        }
    }

    suspend fun resolveQueued(
        owner: EditorSession, operation: SyncOperation, remote: Playlist, keep: Boolean,
    ): Boolean {
        val choice = if (keep) ConflictChoice.KeepLocal(UUID.randomUUID(), remote.revision)
            else ConflictChoice.KeepRemote
        val resolved = sync.resolve(operation, choice) is DomainResult.Success
        if (resolved && keep) retry(owner)
        return resolved
    }

    suspend fun discard(owner: EditorSession, id: UUID, draft: LocalContentDraft?) {
        if (draft != null) drafts.delete(owner.scope, id, draft.revision)
        storage.clearCover(owner.account, id)
    }

    private suspend fun queue(draft: LocalContentDraft): EditorDeliveryResult {
        val submitted = sync.submit(draft)
        return if (submitted is DomainResult.Success) {
            EditorDeliveryResult.Queued(draft, submitted.value)
        } else EditorDeliveryResult.Failed(draft)
    }

    private suspend fun send(
        owner: EditorSession, id: UUID, snapshot: EditorSnapshot, draft: LocalContentDraft,
    ): EditorDeliveryResult {
        val upload = if (snapshot.staged == null) null else storage.upload(owner.account, id)
        if (upload is DomainResult.Failure || !owner.active()) return EditorDeliveryResult.Failed(draft)
        val input = snapshot.form.input.let {
            if (upload is DomainResult.Success) it.copy(coverPath = upload.value) else it
        }
        return when (val result = storage.saveOnline(owner.account, draft, input)) {
            is DomainResult.Success -> {
                if (owner.active()) discard(owner, id, draft)
                EditorDeliveryResult.Saved
            }
            is DomainResult.Failure -> {
                val stale = result.error is DomainError.RevisionMismatch || result.error == DomainError.VersionConflict
                EditorDeliveryResult.Failed(draft, if (stale) conflict(owner, id, null) else null)
            }
        }
    }

    private fun EditorSession.active() = session.accountId.value == account && session.signInIdentity.value == identity
}
