package com.soundscape.app.core.data.offline

import androidx.room.withTransaction
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import com.soundscape.app.core.database.ContentDraftEntity
import com.soundscape.app.core.database.ContentDraftPhotoEntity
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.data.flatMap
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import java.time.Clock
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Durable per-partition editor snapshots with optimistic local revisions. */
internal class RoomContentDrafts @Inject constructor(
    private val database: SoundScapeDatabase,
    private val clock: Clock,
    private val photos: DiaryDraftPhotoStore? = null,
) : LocalContentDrafts {
    private val dao = database.offlineDraftDao()
    private val links = database.offlineDraftPhotosDao()

    override fun observe(scope: LocalAccountScope) =
        dao.observe(scope.storageKey()).map { rows -> rows.map { it.toDomain(scope) } }

    override suspend fun save(
        scope: LocalAccountScope,
        id: UUID,
        input: LocalContentInput,
        expectedRevision: Long?,
        basedOnServerRevision: Long?,
    ): DomainResult<LocalContentDraft> {
        val payload = try {
            input.payload().encode()
        } catch (_: IllegalArgumentException) {
            return DomainResult.Failure(DomainError.Validation("attachment", "invalid_storage_path"))
        }
        val photoIds = (input as? LocalContentInput.Pin)?.photos.orEmpty().mapNotNull {
            it.value.takeIf { reference -> reference.startsWith(PIN_ATTACHMENT_PREFIX) }
                ?.removePrefix(PIN_ATTACHMENT_PREFIX)?.let(UUID::fromString)
        }
        val row = ContentDraftEntity(scope.storageKey(), id.toString(), payload, clock.millis(),
            Math.addExact(expectedRevision ?: 0, 1), basedOnServerRevision)
        return offlineStorage {
            withPhotoLock {
                val saved = database.withTransaction { saveWithPhotos(row, expectedRevision, photoIds, scope) }
                if (saved is DomainResult.Success) photos?.committed(photoIds)
                saved
            }
        }.flatMap { it }
    }

    private suspend fun saveWithPhotos(
        row: ContentDraftEntity, expected: Long?, ids: List<UUID>, scope: LocalAccountScope,
    ): DomainResult<LocalContentDraft> {
        if (!dao.save(row, expected)) return DomainResult.Failure(DomainError.VersionConflict)
        val retained = links.photos(row.scope, row.id).associateBy { it.photoId }
        val attachments = ids.mapIndexed { position, id ->
            val filename = retained[id.toString()]?.fileName ?: photos?.reservedFileName(id)
            ContentDraftPhotoEntity(row.scope, row.id, id.toString(), position, checkNotNull(filename))
        }
        links.unlinkPhotos(row.scope, row.id)
        links.linkPhotos(attachments)
        return DomainResult.Success(checkNotNull(dao.get(row.scope, row.id)).toDomain(scope))
    }

    override suspend fun delete(scope: LocalAccountScope, id: UUID, expectedRevision: Long): DomainResult<Unit> =
        offlineStorage {
            withPhotoLock {
                dao.delete(scope.storageKey(), id.toString(), expectedRevision).also {
                    if (it == 1) photos?.reconcile()
                }
            }
        }.flatMap {
            if (it == 1) DomainResult.Success(Unit) else DomainResult.Failure(DomainError.VersionConflict)
        }

    private suspend fun <T> withPhotoLock(action: suspend () -> T): T = withContext(Dispatchers.IO) {
        val store = photos
        if (store == null) action() else store.mutex.withLock { action() }
    }

    private fun ContentDraftEntity.toDomain(scope: LocalAccountScope) = LocalContentDraft(
        UUID.fromString(id), scope, payload.decodeLocalPayload().toDraft(), Instant.ofEpochMilli(updatedAt),
        revision, serverRevision, publishedRevision, requestKey?.let(UUID::fromString),
    )
}
