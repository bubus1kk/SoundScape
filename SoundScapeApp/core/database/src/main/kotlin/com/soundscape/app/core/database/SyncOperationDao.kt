package com.soundscape.app.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** An immutable mutation and the local state of delivery to the server. */
@Entity(
    tableName = "sync_operations",
    indices = [
        Index(value = ["accountId", "operationKey"], unique = true),
        Index(value = ["accountId", "kind", "objectId", "sequence"]),
    ],
)
data class SyncOperationEntity(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val accountId: String,
    val operationKey: String,
    val objectId: String,
    val kind: String,
    val payload: String,
    val expectedRevision: Long?,
    val status: String = "pending",
    val preparedPayload: String? = null,
    val uploadedMedia: String? = null,
    val serverPayload: String? = null,
    val actualRevision: Long? = null,
    val attemptId: String? = null,
    val attemptCount: Int = 0,
    val nextRunAt: Long = 0,
    val error: String? = null,
)

/** A parent object that must be accepted before sending the dependent operation. */
@Entity(
    tableName = "sync_dependencies",
    primaryKeys = ["sequence", "parentKind", "parentId"],
    foreignKeys = [ForeignKey(entity = SyncOperationEntity::class,
        parentColumns = ["sequence"], childColumns = ["sequence"], onDelete = ForeignKey.CASCADE)],
)
data class SyncDependencyEntity(val sequence: Long, val parentKind: String, val parentId: String)

private const val UNBLOCKED_DEPENDENCIES = """
    AND NOT EXISTS (
        SELECT 1 FROM sync_dependencies dependency WHERE dependency.sequence = candidate.sequence
        AND (
            EXISTS (SELECT 1 FROM sync_operations parent
                WHERE parent.accountId = candidate.accountId AND parent.kind = dependency.parentKind
                AND parent.objectId = dependency.parentId AND parent.status != 'completed')
            OR EXISTS (SELECT 1 FROM content_drafts draft
                WHERE draft.scope = candidate.accountId AND draft.id = dependency.parentId
                AND draft.serverRevision IS NULL)
        )
    )
"""

/** Compares persisted claims and orders operations per account and object. */
@Dao
interface SyncOperationDao {
    /** Observes retained delivery state for a single account. */
    @Query("SELECT * FROM sync_operations WHERE accountId = :account ORDER BY sequence")
    fun observe(account: String): Flow<List<SyncOperationEntity>>

    /** Looks up the stable account-scoped operation key. */
    @Query("SELECT * FROM sync_operations WHERE accountId = :account AND operationKey = :key")
    suspend fun get(account: String, key: String): SyncOperationEntity?

    /** Inserts a newly queued request. */
    @Insert
    suspend fun insert(row: SyncOperationEntity): Long

    /** Stores parent references in the operation transaction. */
    @Insert
    suspend fun insertDependencies(rows: List<SyncDependencyEntity>)

    /** Updates a request inside a transaction that has verified its claim or conflict. */
    @Update
    suspend fun update(row: SyncOperationEntity)

    /** Selects the next unblocked operation, including an abandoned claim with an expired lease. */
    @Query(
        """SELECT candidate.* FROM sync_operations candidate
            WHERE candidate.accountId = :account AND candidate.status IN ('pending','retry','running')
            AND candidate.nextRunAt <= :now AND NOT EXISTS (
                SELECT 1 FROM sync_operations earlier
                WHERE earlier.accountId = candidate.accountId AND earlier.kind = candidate.kind
                AND earlier.objectId = candidate.objectId AND earlier.sequence < candidate.sequence
                AND earlier.status != 'completed'
            )""" + UNBLOCKED_DEPENDENCIES + " ORDER BY candidate.sequence LIMIT 1",
    )
    suspend fun eligible(account: String, now: Long): SyncOperationEntity?

    /** Returns the earliest plausible wake time across independent objects. */
    @Query(
        """SELECT MIN(candidate.nextRunAt) FROM sync_operations candidate
            WHERE candidate.accountId = :account AND candidate.status IN ('pending','retry','running')
            AND NOT EXISTS (
                SELECT 1 FROM sync_operations earlier
                WHERE earlier.accountId = candidate.accountId AND earlier.kind = candidate.kind
                AND earlier.objectId = candidate.objectId AND earlier.sequence < candidate.sequence
                AND earlier.status != 'completed'
            )""" + UNBLOCKED_DEPENDENCIES,
    )
    suspend fun nextWake(account: String): Long?

    /** Purges all requests and receipts of a confirmed deleted account. */
    @Query("DELETE FROM sync_operations WHERE accountId = :account")
    suspend fun deleteAccount(account: String)
}
