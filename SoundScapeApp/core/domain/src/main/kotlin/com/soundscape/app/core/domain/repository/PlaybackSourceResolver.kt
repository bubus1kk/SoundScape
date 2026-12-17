package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import java.util.UUID
interface PlaybackSourceResolver {
    suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource>

    suspend fun resolveDownload(trackId: UUID): DomainResult<PlaybackSource> = resolve(trackId)
}
