package com.soundscape.app.core.data.offline

import com.soundscape.app.core.data.RemoteMediaWriter
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import com.soundscape.app.core.data.flatMap
import com.soundscape.app.core.data.map
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.SyncClaim
import com.soundscape.app.core.domain.model.SyncOperation
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val DIARY_ATTACHMENT_PREFIX = "local-diary/"
internal const val PIN_ATTACHMENT_PREFIX = "local-pin/"

/** Resolves durable attachments before sealing the parent mutation body. */
internal class QueuedContentPhotos @Inject constructor(
    private val files: DiaryDraftPhotoStore,
    private val writer: RemoteMediaWriter,
    private val outbox: RoomSyncOutbox,
) {
    suspend fun cleanup(account: UUID): DomainResult<Int> = writer.cleanup(account)

    suspend fun prepare(claim: SyncClaim): DomainResult<SyncOperation> {
        val operation = claim.operation
        val references = when (val edit = operation.edit) {
            is OfflineEdit.Diary -> edit.input.photos
            is OfflineEdit.Pin -> edit.input.photos
            else -> emptyList()
        }
        if (references.none { it.localPrefix() != null }) return DomainResult.Success(operation)
        return outbox.delivery.uploaded(claim).flatMap { known ->
            preparePaths(claim, references, known).map { paths -> operation.withPaths(paths) }
        }
    }

    private suspend fun preparePaths(
        claim: SyncClaim, references: List<MediaReference>, known: Map<String, String>,
    ): DomainResult<List<MediaReference>> {
        val paths = mutableListOf<MediaReference>()
        for (reference in references) {
            when (val result = upload(claim, reference, known)) {
                is DomainResult.Failure -> return result
                is DomainResult.Success -> paths += result.value
            }
        }
        return DomainResult.Success(paths)
    }

    private suspend fun upload(
        claim: SyncClaim, reference: MediaReference, known: Map<String, String>,
    ): DomainResult<MediaReference> {
        val prefix = reference.localPrefix() ?: return DomainResult.Success(reference)
        val id = reference.value.removePrefix(prefix)
        return known[id]?.let { DomainResult.Success(MediaReference(it)) }
            ?: uploadMissing(claim, prefix, UUID.fromString(id))
    }

    private suspend fun uploadMissing(claim: SyncClaim, prefix: String, photo: UUID): DomainResult<MediaReference> {
        val owner = claim.operation.accountId
        val objectId = claim.operation.identity.objectId
        val bytes = readBytes(prefix, owner, objectId, photo)
            ?: return DomainResult.Failure(DomainError.Validation("photo", "missing_local_attachment"))
        return writer.uploadQueued(owner, photo, bytes).flatMap { path ->
            outbox.delivery.recordUpload(claim, photo, path).map(::MediaReference)
        }
    }

    private suspend fun readBytes(prefix: String, owner: UUID, objectId: UUID, photo: UUID): ByteArray? =
        withContext(Dispatchers.IO) {
            files.mutex.withLock {
                val name = if (prefix == PIN_ATTACHMENT_PREFIX) outbox.delivery.pinPhotoName(owner, objectId, photo)
                else outbox.delivery.diaryPhotoName(owner, objectId, photo)
                name?.let { readPrivateFile(files.directory, it) }
            }
        }
}

private const val MAX_ATTACHMENT_BYTES = 10L * 1024 * 1024

private fun readPrivateFile(directory: File, name: String): ByteArray? {
    val file = File(directory, name).canonicalFile
    return file.takeIf { it.parentFile == directory.canonicalFile && it.length() in 1..MAX_ATTACHMENT_BYTES }
        ?.readBytes()
}

private fun SyncOperation.withPaths(paths: List<MediaReference>) = copy(edit = when (val current = edit) {
    is OfflineEdit.Diary -> OfflineEdit.Diary(current.input.copy(photos = paths))
    is OfflineEdit.Pin -> OfflineEdit.Pin(current.input.copy(photos = paths))
    else -> current
})

private fun MediaReference.localPrefix(): String? =
    listOf(DIARY_ATTACHMENT_PREFIX, PIN_ATTACHMENT_PREFIX).firstOrNull(value::startsWith)
