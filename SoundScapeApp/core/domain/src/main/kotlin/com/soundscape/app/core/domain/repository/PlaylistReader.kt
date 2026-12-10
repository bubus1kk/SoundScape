package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.Playlist
import java.util.UUID

/** Reads a playlist using the caller's access context. */
interface PlaylistReader {
    /** Loads the playlist and its ordered track occurrences. */
    suspend fun get(id: UUID): DomainResult<Playlist>

    /** Loads the same access-checked data and reports when a failed refresh returned retained data. */
    suspend fun read(id: UUID): PlaylistRead = PlaylistRead(get(id))
}

data class PlaylistRead(
    val result: DomainResult<Playlist>,
    val retainedAfter: DomainResult.Failure? = null,
)
