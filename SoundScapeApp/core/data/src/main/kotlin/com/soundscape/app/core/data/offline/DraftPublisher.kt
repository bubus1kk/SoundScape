package com.soundscape.app.core.data.offline

import com.soundscape.app.core.data.MAX_UPLOAD_BYTES
import com.soundscape.app.core.data.RemoteMediaWriter
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import com.soundscape.app.core.data.flatMap
import com.soundscape.app.core.data.map
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.domain.model.DiaryDraft
import com.soundscape.app.core.domain.model.DiaryDraftScope
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.repository.DiaryDraftRepository
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.MusicDiary
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.ProfileRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.usecase.validateDiary
import com.soundscape.app.core.domain.usecase.validatedInput
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val DIARY_ATTACHMENT_PREFIX = "local-diary/"
internal const val PIN_ATTACHMENT_PREFIX = "local-pin/"

/** Publishes only the revision selected by the user. No work survives this call. */
@Suppress("ReturnCount")
class DraftPublisher @Inject constructor(
    private val files: DiaryDraftPhotoStore,
    private val writer: RemoteMediaWriter,
    private val database: SoundScapeDatabase,
    private val drafts: LocalContentDrafts,
    private val entries: DiaryDraftRepository,
    private val pins: MusicPins,
    private val diary: MusicDiary,
    private val profile: ProfileRepository,
    private val session: ProfileSession,
) {
    suspend fun publishPin(draft: LocalContentDraft): DomainResult<Unit> {
        val owner = (draft.scope as? LocalAccountScope.Account)?.userId ?: return unauthorized()
        val input = draft.input as? LocalContentInput.Pin ?: return stale()
        val valid = input.validatedInput()
        if (valid is DomainResult.Failure) return valid
        val row = database.offlineDraftDao().get(owner.toString(), draft.id.toString())
        if (row?.revision != draft.revision || row.payload.decodeLocalPayload() != input.payload()) return stale()
        val request = identity(owner, draft.id, draft.basedOnServerRevision, row.requestKey, row.payload)
        return publish(request, input.photos, PIN_ATTACHMENT_PREFIX) { photos ->
            val saved = pins.save(request, (valid as DomainResult.Success).value.copy(photos = photos))
            if (saved is DomainResult.Failure) saved else drafts.delete(draft.scope, draft.id, draft.revision)
        }
    }

    suspend fun publishDiary(
        draft: DiaryDraft,
        requestedVisibility: com.soundscape.app.core.domain.model.Visibility = draft.input.visibility,
    ): DomainResult<Unit> {
        val owner = (draft.scope as? DiaryDraftScope.Account)?.id ?: return unauthorized()
        val date = draft.input.eventDate ?: return DomainResult.Failure(DomainError.Validation("date", "required"))
        val input = draft.input.run {
            val attachments = photos.map { MediaReference("$DIARY_ATTACHMENT_PREFIX${it.id}") }
            DiaryInput(title, date, trackIds, requestedVisibility, attachments, locationName, coordinates,
                musicPinId, body)
        }
        val valid = validateDiary(input)
        if (valid is DomainResult.Failure) return valid
        val row = database.diaryDraftDao().header(owner.toString(), draft.id.toString())
        if (row?.revision != draft.revision) return stale()
        val request = identity(owner, draft.id, draft.basedOnServerRevision, row.requestKey, input.payload().encode())
        return publish(request, input.photos, DIARY_ATTACHMENT_PREFIX) { photos ->
            val saved = diary.save(request, input.copy(photos = photos))
            if (saved is DomainResult.Failure) saved else entries.delete(draft.scope, draft.id, draft.revision)
        }
    }

    internal suspend fun publishEdit(request: MutationIdentity, input: DiaryInput): DomainResult<Unit> {
        val prefix = "local-edit/${request.accountId}/${request.objectId}/"
        if (input.photos.any { it.value.startsWith("local-edit/") && !it.value.startsWith(prefix) }) {
            return unauthorized()
        }
        return publish(request, input.photos, prefix) { photos ->
            when (val result = diary.save(request, input.copy(photos = photos))) {
                is DomainResult.Success -> DomainResult.Success(Unit)
                is DomainResult.Failure -> result
            }
        }
    }

    private suspend fun publish(
        request: MutationIdentity, references: List<MediaReference>, prefix: String,
        send: suspend (List<MediaReference>) -> DomainResult<Unit>,
    ): DomainResult<Unit> {
        val signIn = session.signInIdentity.value ?: return unauthorized()
        fun active() = session.accountId.value == request.accountId && session.signInIdentity.value == signIn
        if (profile.offline.first()) return DomainResult.Failure(DomainError.Network)
        val paths = mutableListOf<MediaReference>()
        for (reference in references) {
            if (!active()) return unauthorized()
            if (!reference.value.startsWith(prefix)) paths += reference
            else when (val upload = upload(request, prefix, UUID.fromString(reference.value.removePrefix(prefix)))) {
                is DomainResult.Success -> paths += MediaReference(upload.value)
                is DomainResult.Failure -> return upload
            }
        }
        return if (active()) send(paths) else unauthorized()
    }

    private suspend fun upload(request: MutationIdentity, prefix: String, photo: UUID): DomainResult<String> {
        val owner = request.accountId.toString()
        val id = request.objectId.toString()
        val bytes = withContext(Dispatchers.IO) {
            files.mutex.withLock {
                val name = if (prefix.startsWith("local-edit/")) {
                    val row = database.entryEditDao().get(owner, id)
                    if (row?.requestKey != request.idempotencyKey.toString()) null else "$photo.image"
                } else if (prefix == PIN_ATTACHMENT_PREFIX) {
                    database.offlineDraftPhotosDao().photos(owner, id).find { it.photoId == photo.toString() }?.fileName
                } else database.diaryDraftDao().photos(owner, id).find { it.photoId == photo.toString() }?.fileName
                name?.let { readPrivateFile(files.directory, it) }
            }
        } ?: return DomainResult.Failure(DomainError.Validation("photo", "missing_local_attachment"))
        return writer.uploadDraftPhoto(request.accountId, photo, bytes)
    }

    private fun identity(owner: UUID, id: UUID, revision: Long?, key: String?, payload: String): MutationIdentity {
        val token = key?.let(UUID::fromString) ?: UUID.nameUUIDFromBytes("$owner/$id/$revision/$payload".toByteArray())
        return MutationIdentity(owner, id, token, revision)
    }

    private fun unauthorized() = DomainResult.Failure(DomainError.Unauthenticated)
    private fun stale() = DomainResult.Failure(DomainError.VersionConflict)
}

private fun readPrivateFile(directory: File, name: String): ByteArray? {
    val file = File(directory, name).canonicalFile
    return file.takeIf { it.parentFile == directory.canonicalFile && it.length() in 1..MAX_UPLOAD_BYTES }
        ?.readBytes()
}
