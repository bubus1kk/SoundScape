package com.soundscape.app.core.data.offline

import android.net.Uri
import com.soundscape.app.core.data.MAX_UPLOAD_BYTES
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MAX_PIN_PHOTOS
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import javax.inject.Inject
import java.io.File
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Attaches a selected image to a pin by copying it to the existing app-private photo store. */
class PinDraftAttachments @Inject constructor(
    private val files: DiaryDraftPhotoStore,
    private val drafts: LocalContentDrafts,
    private val database: SoundScapeDatabase,
) {
    /** Looks up only the file linked to this specific local partition and pin. */
    suspend fun preview(draft: LocalContentDraft, reference: MediaReference): File? {
        if (!reference.value.startsWith(PIN_ATTACHMENT_PREFIX)) return null
        val id = reference.value.removePrefix(PIN_ATTACHMENT_PREFIX)
        return database.offlineDraftPhotosDao().photos(draft.scope.storageKey(), draft.id.toString())
            .firstOrNull { it.photoId == id }?.fileName?.let { name ->
                File(files.directory, name).takeIf { it.name == name }
            }
    }

    /** Copies and links an image to the exact draft revision with rollback on failure. */
    suspend fun add(draft: LocalContentDraft, uri: Uri): DomainResult<LocalContentDraft> {
        val pin = draft.input as? LocalContentInput.Pin ?: return invalidPinDraft()
        return if (pin.photos.size >= MAX_PIN_PHOTOS) DomainResult.Failure(DomainError.Validation("photos", "limit"))
        else importPhoto(draft, pin, uri)
    }

    private suspend fun importPhoto(
        draft: LocalContentDraft, pin: LocalContentInput.Pin, uri: Uri,
    ): DomainResult<LocalContentDraft> {
        val id = files.import(uri, MAX_UPLOAD_BYTES)
        var attached = false
        try {
            val input = pin.copy(photos = pin.photos + MediaReference("$PIN_ATTACHMENT_PREFIX$id"))
            return drafts.save(draft.scope, draft.id, input, draft.revision, draft.basedOnServerRevision).also {
                attached = it is DomainResult.Success
            }
        } finally {
            if (!attached) withContext(NonCancellable) { files.release(listOf(id)) }
        }
    }

    /** Removes a photo from the selected revision without altering any remote snapshot. */
    suspend fun remove(draft: LocalContentDraft, index: Int): DomainResult<LocalContentDraft> {
        val pin = draft.input as? LocalContentInput.Pin ?: return invalidPinDraft()
        val selected = pin.photos.getOrNull(index)
        return if (selected == null) DomainResult.Failure(DomainError.NotFound)
        else drafts.save(draft.scope, draft.id, pin.copy(photos = pin.photos - selected),
            draft.revision, draft.basedOnServerRevision)
    }
}

private fun invalidPinDraft() = DomainResult.Failure(DomainError.Validation("draft", "pin_required"))
