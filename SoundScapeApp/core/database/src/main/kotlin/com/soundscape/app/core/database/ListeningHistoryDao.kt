package com.soundscape.app.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "listening_events",
    primaryKeys = ["scope", "id"],
    indices = [Index(value = ["scope", "playedAt", "id"])],
)
data class ListeningEventEntity(val scope: String, val id: String, val trackId: String, val playedAt: Long)

@Entity(tableName = "listening_preferences", primaryKeys = ["scope"])
data class ListeningPreferenceEntity(val scope: String, val enabled: Boolean)

@Dao
interface ListeningHistoryDao {
    @Query("SELECT enabled FROM listening_preferences WHERE scope = :scope")
    fun enabled(scope: String): Flow<Boolean?>

    @Query("""SELECT * FROM listening_events WHERE scope = :scope
        ORDER BY playedAt DESC, id DESC LIMIT :limit OFFSET :offset""")
    suspend fun list(scope: String, limit: Int, offset: Int): List<ListeningEventEntity>

    @Query("""SELECT trackId FROM listening_events WHERE scope = :scope
        GROUP BY trackId ORDER BY MAX(playedAt) DESC, trackId DESC LIMIT :limit""")
    fun recentTracks(scope: String, limit: Int): Flow<List<String>>

    @Query(
        """INSERT OR IGNORE INTO listening_events(scope, id, trackId, playedAt)
            SELECT :scope, :id, :trackId, :playedAt
            WHERE COALESCE((SELECT enabled FROM listening_preferences WHERE scope = :scope), 1) = 1""",
    )
    suspend fun record(scope: String, id: String, trackId: String, playedAt: Long)

    @Upsert
    suspend fun setPreference(preference: ListeningPreferenceEntity)

    @Query("DELETE FROM listening_events WHERE scope = :scope AND id = :id")
    suspend fun delete(scope: String, id: String)

    @Query("DELETE FROM listening_events WHERE scope = :scope")
    suspend fun clear(scope: String)

    @Query("DELETE FROM listening_preferences WHERE scope = :scope")
    suspend fun deletePreference(scope: String)
}
