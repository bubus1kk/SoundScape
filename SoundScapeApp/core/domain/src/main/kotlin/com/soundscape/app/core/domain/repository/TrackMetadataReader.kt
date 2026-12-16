package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.ArtistCredit
import com.soundscape.app.core.domain.model.DomainResult
import java.util.UUID

data class TrackMetadata(
    val id: UUID, val title: String, val artists: String?, val durationMs: Long,
    val credits: List<ArtistCredit> = emptyList(),
)

interface TrackMetadataReader {
    suspend fun read(ids: List<UUID>): DomainResult<List<TrackMetadata>>
}
