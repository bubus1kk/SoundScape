package com.soundscape.app.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A device-local playback start with a stable event identity. */
@Entity(
    tableName = "listening_events",
    primaryKeys = ["scope", "id"],
    indices = [Index(value = ["scope", "playedAt", "id"])],
)
data class ListeningEventEntity(val scope: String, val id: String, val trackId: String, val playedAt: Long)

/** The recording preference for one account or the guest partition. */
@Entity(tableName = "listening_preferences", primaryKeys = ["scope"])
data class ListeningPreferenceEntity(val scope: String, val enabled: Boolean)

/** Reads and modifies only the explicitly selected history partition. */
@Dao
interface ListeningHistoryDao {
    /** Reads the preference whenever the corresponding table changes. */
    @Query("SELECT enabled FROM listening_preferences WHERE scope = :scope")
    fun enabled(scope: String): Flow<Boolean?>

    /** Retrieves a stable newest-first page. */
    @Query("""SELECT * FROM listening_events WHERE scope = :scope
        ORDER BY playedAt DESC, id DESC LIMIT :limit OFFSET :offset""")
    suspend fun list(scope: String, limit: Int, offset: Int): List<ListeningEventEntity>

    /** Observes one entry per recording, ordered by that recording's latest playback start. */
    @Query("""SELECT trackId FROM listening_events WHERE scope = :scope
        GROUP BY trackId ORDER BY MAX(playedAt) DESC, trackId DESC LIMIT :limit""")
    fun recentTracks(scope: String, limit: Int): Flow<List<String>>

    /** Checks opt-out in the same SQLite statement that writes the event. */
    @Query(
        """INSERT OR IGNORE INTO listening_events(scope, id, trackId, playedAt)
            SELECT :scope, :id, :trackId, :playedAt
            WHERE COALESCE((SELECT enabled FROM listening_preferences WHERE scope = :scope), 1) = 1""",
    )
    suspend fun record(scope: String, id: String, trackId: String, playedAt: Long)

    /** Persists the selected partition's recording preference. */
    @Upsert
    suspend fun setPreference(preference: ListeningPreferenceEntity)

    /** Removes one event from the partition. */
    @Query("DELETE FROM listening_events WHERE scope = :scope AND id = :id")
    suspend fun delete(scope: String, id: String)

    /** Removes all events from the partition while retaining its preference. */
    @Query("DELETE FROM listening_events WHERE scope = :scope")
    suspend fun clear(scope: String)

    /** Removes a deleted account's recording preference. */
    @Query("DELETE FROM listening_preferences WHERE scope = :scope")
    suspend fun deletePreference(scope: String)
}
