package com.soundscape.app.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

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
    @androidx.room.ColumnInfo(name = "syncKey") val requestKey: String? = null,
    @androidx.room.ColumnInfo(name = "syncedLocalRevision") val publishedRevision: Long? = null,
)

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

@Dao
abstract class OfflineDraftDao {
    @Query("SELECT * FROM content_drafts WHERE scope = :scope ORDER BY updatedAt DESC, id DESC")
    abstract fun observe(scope: String): Flow<List<ContentDraftEntity>>

    @Query("SELECT * FROM content_drafts WHERE scope = :scope AND id = :id")
    abstract suspend fun get(scope: String, id: String): ContentDraftEntity?

    @Upsert
    protected abstract suspend fun write(row: ContentDraftEntity)

    @Transaction
    open suspend fun save(row: ContentDraftEntity, expectedRevision: Long?): Boolean {
        val previous = get(row.scope, row.id)
        if (previous?.revision != expectedRevision) return false
        val updatedAt = maxOf(row.updatedAt, previous?.updatedAt ?: row.updatedAt)
        write(row.copy(updatedAt = updatedAt, publishedRevision = previous?.publishedRevision))
        return true
    }

    @Query("DELETE FROM content_drafts WHERE scope = :scope AND id = :id AND revision = :revision")
    abstract suspend fun delete(scope: String, id: String, revision: Long): Int

    @Query("DELETE FROM content_drafts WHERE scope = :scope")
    abstract suspend fun deleteScope(scope: String)
}

@Dao
interface OfflineDraftPhotosDao {
    @Query("SELECT * FROM content_draft_photos WHERE scope = :scope AND draftId = :id ORDER BY position")
    suspend fun photos(scope: String, id: String): List<ContentDraftPhotoEntity>

    @Query("DELETE FROM content_draft_photos WHERE scope = :scope AND draftId = :id")
    suspend fun unlinkPhotos(scope: String, id: String)

    @Upsert
    suspend fun linkPhotos(rows: List<ContentDraftPhotoEntity>)
}
