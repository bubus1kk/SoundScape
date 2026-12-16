package com.soundscape.app.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** Editable copy of an existing entry, including the revision the user opened. */
@Entity(tableName = "entry_edits", primaryKeys = ["accountId", "objectId"])
data class EntryEditEntity(
    val accountId: String,
    val objectId: String,
    val payload: String,
    val expectedRevision: Long,
    val requestKey: String,
)

@Dao
interface EntryEditDao {
    @Query("SELECT * FROM entry_edits WHERE accountId = :account")
    fun observe(account: String): Flow<List<EntryEditEntity>>

    @Query("SELECT * FROM entry_edits WHERE accountId = :account AND objectId = :id")
    suspend fun get(account: String, id: String): EntryEditEntity?

    @Upsert
    suspend fun save(row: EntryEditEntity)

    @Query("DELETE FROM entry_edits WHERE accountId = :account AND objectId = :id AND requestKey = :key")
    suspend fun delete(account: String, id: String, key: String)

    @Query("DELETE FROM entry_edits WHERE accountId = :account")
    suspend fun deleteAccount(account: String)
}

/** Retain user input and attachment links. A pending delete must never run after upgrade. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE entry_edits (accountId TEXT NOT NULL, objectId TEXT NOT NULL,
            payload TEXT NOT NULL, expectedRevision INTEGER NOT NULL, requestKey TEXT NOT NULL,
            PRIMARY KEY(accountId, objectId))""")
        db.execSQL("""INSERT OR REPLACE INTO entry_edits
            SELECT accountId, objectId, payload, expectedRevision, operationKey FROM sync_operations s
            WHERE status != 'completed' AND expectedRevision IS NOT NULL AND payload LIKE '%"type":"diary"%'
            AND NOT EXISTS (SELECT 1 FROM diary_drafts WHERE scope=s.accountId AND id=s.objectId)
            ORDER BY sequence""")
        db.execSQL("""INSERT OR IGNORE INTO content_drafts
            (scope, id, payload, updatedAt, revision, serverRevision, syncKey)
            SELECT accountId, objectId, payload, 0, 1, expectedRevision, operationKey FROM sync_operations
            WHERE status != 'completed' AND (payload LIKE '%"type":"playlist"%' OR payload LIKE '%"type":"pin"%'
            OR payload LIKE '%"type":"journey"%') ORDER BY sequence DESC""")
        db.execSQL("DROP TABLE sync_dependencies")
        db.execSQL("DROP TABLE sync_operations")
    }
}
