package com.soundscape.app.navigation

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import java.util.UUID
import javax.inject.Inject

internal sealed interface EditorDeliveryResult {
    data class Failed(val draft: LocalContentDraft? = null, val conflict: Playlist? = null) : EditorDeliveryResult
    data object Local : EditorDeliveryResult
    data object Saved : EditorDeliveryResult
}

internal suspend fun EditorDeliveryResult.confirmSave(haptics: HapticFeedbackController) {
    if (this is EditorDeliveryResult.Saved || this is EditorDeliveryResult.Local) haptics.play(HapticEffect.Success)
}

internal class PlaylistEditorDelivery @Inject constructor(
    private val session: ProfileSession,
    private val reader: PlaylistReader,
    private val drafts: LocalContentDrafts,
    private val storage: PlaylistEditorStorage,
) {
    suspend fun persist(owner: EditorSession, id: UUID, snapshot: EditorSnapshot) =
        storage.saveDraft(owner.scope, id, snapshot.form.input, snapshot.draft, snapshot.revision)

    suspend fun save(owner: EditorSession, id: UUID, snapshot: EditorSnapshot, offline: Boolean): EditorDeliveryResult {
        val persisted = persist(owner, id, snapshot)
        val draft = (persisted as? DomainResult.Success)?.value
        return when {
            draft == null || !owner.active() -> EditorDeliveryResult.Failed(draft)
            offline -> EditorDeliveryResult.Local
            else -> send(owner, id, snapshot, draft)
        }
    }

    private suspend fun conflict(owner: EditorSession, id: UUID): Playlist? {
        val response = reader.read(id)
        if (response.retainedAfter != null || !owner.active()) return null
        return (response.result as? DomainResult.Success)?.value?.takeIf {
            it.id == id && it.ownerId == owner.account && !it.isEditorial
        }
    }

    suspend fun discard(owner: EditorSession, id: UUID, draft: LocalContentDraft?) {
        if (draft != null && drafts.delete(owner.scope, id, draft.revision) is DomainResult.Failure) return
        storage.clearCover(owner.account, id)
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
                EditorDeliveryResult.Failed(draft, if (stale) conflict(owner, id) else null)
            }
        }
    }

    private fun EditorSession.active() = session.accountId.value == account && session.signInIdentity.value == identity
}
