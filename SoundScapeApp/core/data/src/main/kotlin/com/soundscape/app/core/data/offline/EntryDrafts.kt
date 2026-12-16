package com.soundscape.app.core.data.offline

import androidx.room.withTransaction
import com.soundscape.app.core.data.flatMap
import com.soundscape.app.core.database.EntryEditEntity
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.repository.MusicDiary
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.map

/** Local edits carry their original server revision even when the cached entry changes. */
class EntryDrafts @Inject constructor(private val database: SoundScapeDatabase, private val diary: MusicDiary) {
    private val dao = database.entryEditDao()

    fun observe(owner: UUID) = dao.observe(owner.toString()).map { rows -> rows.map { it.entry(owner) } }

    suspend fun read(owner: UUID, id: UUID) = dao.get(owner.toString(), id.toString())?.entry(owner)

    suspend fun save(
        entry: DiaryEntry, input: DiaryInput, local: Boolean, publisher: DraftPublisher? = null,
    ): DomainResult<Unit> =
        offlineStorage { persist(entry, input, local, publisher) }.flatMap { it }

    private suspend fun persist(
        entry: DiaryEntry, input: DiaryInput, local: Boolean, publisher: DraftPublisher?,
    ): DomainResult<Unit> {
        val owner = entry.ownerId.toString()
        val id = entry.id.toString()
        val row = database.withTransaction {
            val current = dao.get(owner, id)
            if (current != null && current.entry(entry.ownerId) != entry) return@withTransaction null
            val payload = input.payload().encode()
            current?.takeIf { it.payload == payload } ?: EntryEditEntity(
                owner, id, payload, entry.revision, UUID.randomUUID().toString(),
            ).also { dao.save(it) }
        } ?: return DomainResult.Failure(DomainError.VersionConflict)
        return if (local) DomainResult.Success(Unit) else send(entry, input, row, publisher)
    }

    private suspend fun send(
        entry: DiaryEntry, input: DiaryInput, row: EntryEditEntity, publisher: DraftPublisher?,
    ): DomainResult<Unit> {
        val mutation = MutationIdentity(entry.ownerId, entry.id, UUID.fromString(row.requestKey), entry.revision)
        val saved = if (input.photos.any { it.value.startsWith("local-edit/") }) {
            publisher?.publishEdit(mutation, input) ?: return DomainResult.Failure(DomainError.Forbidden)
        } else diary.save(mutation, input)
        return when (val result = saved) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> {
                dao.delete(row.accountId, row.objectId, row.requestKey)
                DomainResult.Success(Unit)
            }
        }
    }

    private fun EntryEditEntity.entry(owner: UUID): DiaryEntry {
        val input = (payload.decodeLocalPayload() as LocalContentPayload.Diary).input()
        return DiaryEntry(UUID.fromString(objectId), owner, input.title, input.date, input.trackIds, input.photos,
            expectedRevision, input.visibility ?: com.soundscape.app.core.domain.model.Visibility.PRIVATE,
            locationName = input.locationName, coordinates = input.coordinates, musicPinId = input.musicPinId,
            body = input.body)
    }
}
