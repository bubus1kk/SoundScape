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

/** Metadata can be cached independently of audio rights. */
interface TrackMetadataCache {
    /** Reads locally stored metadata. */
    suspend fun read(trackId: UUID): CachedTrackMetadata?
}

/** Audio cache stores only audio authorized for caching. */
interface AudioCache {
    /** Returns cache state for a recording. */
    suspend fun read(trackId: UUID): CachedAudio?

    /** Applies the user's supported storage budget. */
    suspend fun setLimit(limit: AudioCacheLimit): DomainResult<Unit>

    /** Removes cached audio. */
    suspend fun clear(): DomainResult<Unit>
}

/** User-initiated download of audio with an explicit grant. */
fun interface AudioDownloads {
    /** Saves audio to the user's downloads. */
    suspend fun download(request: AuthorizedDownload): DomainResult<Unit>
}

/** Device-local history scoped to a guest or account. */
interface ListeningHistory {
    /** Observes the newest distinct recordings in the selected device partition. */
    fun recentTracks(scope: LocalAccountScope, limit: Int): Flow<DomainResult<List<UUID>>>

    /** Observes local history settings and entries within the supplied scope. */
    fun enabled(scope: LocalAccountScope): Flow<Boolean>

    /** Reads the newest local entries first. */
    suspend fun list(scope: LocalAccountScope, page: PageRequest): DomainResult<Page<ListeningEvent>>

    /** Saves an event only when history is enabled for the scope. */
    suspend fun record(scope: LocalAccountScope, event: ListeningEvent): DomainResult<Unit>

    /** Enables or disables recording for the scope. */
    suspend fun setEnabled(scope: LocalAccountScope, enabled: Boolean): DomainResult<Unit>

    /** Deletes a single local history entry. */
    suspend fun delete(scope: LocalAccountScope, id: UUID): DomainResult<Unit>

    /** Clears the selected scope. */
    suspend fun clear(scope: LocalAccountScope): DomainResult<Unit>
}
