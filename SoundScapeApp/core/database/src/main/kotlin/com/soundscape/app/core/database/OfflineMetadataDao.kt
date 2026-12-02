package com.soundscape.app.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert

/** A successful content read within one local authorization partition. */
@Entity(tableName = "offline_metadata", primaryKeys = ["scope", "kind", "address"])
data class OfflineMetadataEntity(
    val scope: String,
    val kind: String,
    val address: String,
    val payload: String,
    val fetchedAt: Long,
)

/** Stores one immutable read result per exact content address. */
@Dao
interface OfflineMetadataDao {
    /** Reads a previously accepted response. */
    @Query("SELECT * FROM offline_metadata WHERE scope = :scope AND kind = :kind AND address = :address")
    suspend fun get(scope: String, kind: String, address: String): OfflineMetadataEntity?

    /** Replaces a successful read atomically. */
    @Upsert
    suspend fun put(row: OfflineMetadataEntity)

    /** Drops details and lists that can contain a removed or visibility-changed object. */
    @Query("DELETE FROM offline_metadata WHERE kind = :kind")
    suspend fun invalidateKind(kind: String)

    /** Drops all cached metadata owned by a deleted account's partition. */
    @Query("DELETE FROM offline_metadata WHERE scope = :scope")
    suspend fun deleteScope(scope: String)
}
