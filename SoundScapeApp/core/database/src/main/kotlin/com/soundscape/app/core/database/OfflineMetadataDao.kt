package com.soundscape.app.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert

@Entity(tableName = "offline_metadata", primaryKeys = ["scope", "kind", "address"])
data class OfflineMetadataEntity(
    val scope: String,
    val kind: String,
    val address: String,
    val payload: String,
    val fetchedAt: Long,
)

@Dao
interface OfflineMetadataDao {
    @Query("SELECT * FROM offline_metadata WHERE scope = :scope AND kind = :kind AND address = :address")
    suspend fun get(scope: String, kind: String, address: String): OfflineMetadataEntity?

    @Upsert
    suspend fun put(row: OfflineMetadataEntity)

    @Query("DELETE FROM offline_metadata WHERE kind = :kind")
    suspend fun invalidateKind(kind: String)

    @Query("DELETE FROM offline_metadata WHERE scope = :scope")
    suspend fun deleteScope(scope: String)
}
