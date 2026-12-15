package com.soundscape.app.navigation

import android.net.Uri
import com.soundscape.app.core.data.offline.OfflineSyncEngine
import com.soundscape.app.core.data.offline.PinDraftAttachments
import com.soundscape.app.core.domain.model.ConflictChoice
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.PhotoGalleryReader
import com.soundscape.app.core.domain.repository.PhotoGalleryType
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import com.soundscape.app.offline.OfflineWork
import com.soundscape.app.presentation.editor.EditorTrack
import com.soundscape.app.presentation.editor.EditorPhase
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.first

internal class PinEditorStorage @Inject constructor(
    val drafts: LocalContentDrafts,
    val pins: MusicPins,
    private val photos: PinDraftAttachments,
    private val gallery: PhotoGalleryReader,
    private val tracks: TrackMetadataReader,
    private val sync: OfflineSyncEngine,
    private val work: OfflineWork,
) {
    suspend fun load(
        owner: EditorSession, id: UUID, editing: Boolean, initial: LocalContentInput.Pin,
    ): PinEditorState {
        val draft = drafts.observe(owner.scope).first().firstOrNull {
            it.id == id && it.input is LocalContentInput.Pin
        }
        val remote = if (editing || draft?.wasSynced() == true) pins.get(id) else null
        val pin = (remote as? DomainResult.Success)?.value
        val local = draft?.takeUnless { it.wasSynced() && pin != null }?.input as? LocalContentInput.Pin
        return when {
            pin != null && !pin.matches(owner, id) -> PinEditorState(phase = EditorPhase.Forbidden)
            editing && pin == null && local == null -> unavailablePin(owner, (remote as? DomainResult.Failure)?.error)
            else -> editorState(owner, initial, draft, local, pin)
        }
    }

    private suspend fun editorState(
        owner: EditorSession, initial: LocalContentInput.Pin, draft: LocalContentDraft?,
        local: LocalContentInput.Pin?, pin: MusicPin?,
    ): PinEditorState {
        val original = pin?.editorInput() ?: initial
        val input = local ?: original
        val revision = if (local != null) draft?.basedOnServerRevision else pin?.revision
        return PinEditorState(owner, EditorPhase.Ready, input, original, draft, revision,
            metadata(input.trackIds), pin?.let { gallery(it) }.orEmpty())
    }

    suspend fun persist(
        scope: EditorSession, id: UUID, input: LocalContentInput.Pin, draft: LocalContentDraft?, revision: Long?,
    ) = if (draft?.input == input && draft.basedOnServerRevision == revision) DomainResult.Success(draft)
    else drafts.save(scope.scope, id, input, draft?.revision, revision)

    suspend fun attach(draft: LocalContentDraft, uri: Uri): DomainResult<LocalContentDraft> = try {
        photos.add(draft, uri)
    } catch (_: IOException) {
        unavailablePhoto()
    } catch (_: SecurityException) {
        unavailablePhoto()
    } catch (_: IllegalArgumentException) {
        unavailablePhoto()
    }

    suspend fun preview(draft: LocalContentDraft, reference: MediaReference) = photos.preview(draft, reference)

    private suspend fun metadata(ids: List<UUID>) =
        (tracks.read(ids) as? DomainResult.Success)?.value.orEmpty()
            .associate { it.id to EditorTrack(it.id, it.title, it.artists, it.credits) }

    private suspend fun gallery(pin: MusicPin) =
        (gallery.read(PhotoGalleryType.PIN, pin.id) as? DomainResult.Success)?.value
            ?.takeIf { it.size == pin.photos.size }?.let { pin.photos.zip(it).toMap() }.orEmpty()

    suspend fun enqueue(draft: LocalContentDraft) = sync.submit(draft)

    suspend fun retry(owner: EditorSession) = work.enqueue(owner.account)

    suspend fun resolve(operation: SyncOperation, choice: ConflictChoice) = sync.resolve(operation, choice)
}

internal fun LocalContentDraft.wasSynced() = syncedLocalRevision == revision

private fun MusicPin.matches(owner: EditorSession, id: UUID) = ownerId == owner.account && this.id == id

private fun unavailablePin(owner: EditorSession, error: DomainError?): PinEditorState {
    val phase = if (error == DomainError.Forbidden || error == DomainError.NotFound) EditorPhase.Forbidden
    else EditorPhase.LoadFailed
    return PinEditorState(owner, phase, error = error)
}

private fun unavailablePhoto() = DomainResult.Failure(DomainError.Validation("photo", "unreadable"))

internal fun MusicPin.editorInput() = LocalContentInput.Pin(
    title, coordinates, trackIds, visibility, photos, description, visitDate,
)
