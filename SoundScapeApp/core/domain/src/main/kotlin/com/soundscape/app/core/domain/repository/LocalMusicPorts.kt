package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.AudioCacheLimit
import com.soundscape.app.core.domain.model.AuthorizedDownload
import com.soundscape.app.core.domain.model.CachedAudio
import com.soundscape.app.core.domain.model.CachedTrackMetadata
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import java.util.UUID
import kotlinx.coroutines.flow.Flow

interface TrackMetadataCache {
    suspend fun read(trackId: UUID): CachedTrackMetadata?
}

interface AudioCache {
    suspend fun read(trackId: UUID): CachedAudio?

    suspend fun setLimit(limit: AudioCacheLimit): DomainResult<Unit>

    suspend fun clear(): DomainResult<Unit>
}

fun interface AudioDownloads {
    suspend fun download(request: AuthorizedDownload): DomainResult<Unit>
}

interface ListeningHistory {
    fun recentTracks(scope: LocalAccountScope, limit: Int): Flow<DomainResult<List<UUID>>>

    fun enabled(scope: LocalAccountScope): Flow<Boolean>

    suspend fun list(scope: LocalAccountScope, page: PageRequest): DomainResult<Page<ListeningEvent>>

    suspend fun record(scope: LocalAccountScope, event: ListeningEvent): DomainResult<Unit>

    suspend fun setEnabled(scope: LocalAccountScope, enabled: Boolean): DomainResult<Unit>

    suspend fun delete(scope: LocalAccountScope, id: UUID): DomainResult<Unit>

    suspend fun clear(scope: LocalAccountScope): DomainResult<Unit>
}
