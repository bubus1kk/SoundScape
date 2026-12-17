package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistInput
import java.util.UUID

interface PlaylistRepository : PlaylistReader {
    suspend fun create(id: UUID, input: PlaylistInput): DomainResult<Playlist>

    suspend fun update(id: UUID, expectedRevision: Long, input: PlaylistInput): DomainResult<Playlist>
}
