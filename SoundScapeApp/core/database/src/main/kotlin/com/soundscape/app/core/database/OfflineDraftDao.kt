package com.soundscape.app.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Local editor snapshot. The payload codec belongs to the Data layer. */
@Entity(
    tableName = "content_drafts",
    primaryKeys = ["scope", "id"],
    indices = [Index(value = ["scope", "updatedAt", "id"])],
)
data class ContentDraftEntity(
    val scope: String,
    val id: String,
    val payload: String,
    val updatedAt: Long,
    val revision: Long,
    val serverRevision: Long?,
    val syncKey: String? = null,
    val syncedLocalRevision: Long? = null,
)

/** Ordered app-private attachments linked to a generic draft. */
@Entity(
    tableName = "content_draft_photos",
    primaryKeys = ["scope", "draftId", "photoId"],
    foreignKeys = [ForeignKey(entity = ContentDraftEntity::class, parentColumns = ["scope", "id"],
        childColumns = ["scope", "draftId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["scope", "draftId", "position"], unique = true),
        Index(value = ["fileName"], unique = true),
    ],
)
data class ContentDraftPhotoEntity(
    val scope: String, val draftId: String, val photoId: String, val position: Int, val fileName: String,
)

/** Persists editable content independently from queued immutable mutations. */
@Dao
abstract class OfflineDraftDao {
    /** Reads all drafts of one partition, newest first. */
    @Query("SELECT * FROM content_drafts WHERE scope = :scope ORDER BY updatedAt DESC, id DESC")
    abstract fun observe(scope: String): Flow<List<ContentDraftEntity>>

    /** Reads the current revision of a draft. */
    @Query("SELECT * FROM content_drafts WHERE scope = :scope AND id = :id")
    abstract suspend fun get(scope: String, id: String): ContentDraftEntity?

    @Upsert
    protected abstract suspend fun write(row: ContentDraftEntity)

    /** Performs optimistic local revision checks within the write transaction. */
    @Transaction
    open suspend fun save(row: ContentDraftEntity, expectedRevision: Long?): Boolean {
        val previous = get(row.scope, row.id)
        if (previous?.revision != expectedRevision || previous?.syncKey != null) return false
        val updatedAt = maxOf(row.updatedAt, previous?.updatedAt ?: row.updatedAt)
        write(row.copy(updatedAt = updatedAt, syncedLocalRevision = previous?.syncedLocalRevision))
        return true
    }

    /** Deletes the confirmed revision only. */
    @Query("DELETE FROM content_drafts WHERE scope = :scope AND id = :id AND revision = :revision AND syncKey IS NULL")
    abstract suspend fun delete(scope: String, id: String, revision: Long): Int

    /** Links the exact submitted local revision to the immutable outbox request. */
    @Query("""UPDATE content_drafts SET syncKey = :key
        WHERE scope = :scope AND id = :id AND revision = :revision AND syncKey IS NULL""")
    abstract suspend fun markQueued(scope: String, id: String, revision: Long, key: String): Int

    /** Releases the queue link and carries forward the confirmed server revision. */
    @Query(
        """UPDATE content_drafts SET syncKey = :replacementKey, serverRevision = :revision,
            syncedLocalRevision = CASE WHEN :markSynced THEN content_drafts.revision ELSE syncedLocalRevision END
            WHERE scope = :scope AND id = :id AND syncKey = :key""",
    )
    abstract suspend fun updateQueueLink(
        scope: String, id: String, key: String, replacementKey: String?, revision: Long?, markSynced: Boolean,
    )

    /** Discards the explicitly rejected snapshot without discarding edits made after it was queued. */
    @Query("DELETE FROM content_drafts WHERE scope = :scope AND id = :id AND syncKey = :key AND payload = :payload")
    abstract suspend fun discardSubmitted(scope: String, id: String, key: String, payload: String)

    /** Purges all drafts of a confirmed deleted account. */
    @Query("DELETE FROM content_drafts WHERE scope = :scope")
    abstract suspend fun deleteScope(scope: String)
}

/** Maintains attachment links within the parent draft transaction. */
@Dao
interface OfflineDraftPhotosDao {
    /** Lists the private file references in presentation and upload order. */
    @Query("SELECT * FROM content_draft_photos WHERE scope = :scope AND draftId = :id ORDER BY position")
    suspend fun photos(scope: String, id: String): List<ContentDraftPhotoEntity>

    /** Removes the links before installing a new list inside the same write transaction. */
    @Query("DELETE FROM content_draft_photos WHERE scope = :scope AND draftId = :id")
    suspend fun unlinkPhotos(scope: String, id: String)

    /** Retains the selected files and order of the current draft. */
    @Upsert
    suspend fun linkPhotos(rows: List<ContentDraftPhotoEntity>)
}
