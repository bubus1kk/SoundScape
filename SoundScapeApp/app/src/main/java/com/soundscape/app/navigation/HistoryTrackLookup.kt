package com.soundscape.app.navigation

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.repository.TrackMetadataCache
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import java.util.UUID
import javax.inject.Inject

internal data class HistoryTrackDetails(val cached: Track?, val playback: PlaybackTrack)

/** History is independent of search: a played track need not belong to a cached search page. */
internal class HistoryTrackLookup @Inject constructor(
    private val cache: TrackMetadataCache,
    private val catalog: TrackMetadataReader,
) {
    suspend fun read(ids: List<UUID>, offline: Boolean): Map<UUID, HistoryTrackDetails> {
        val cached = ids.distinct().associateWith { cache.read(it)?.track }
        val missing = cached.filterValues { it == null || it.artist.isBlank() }.keys
        val remote = if (offline || missing.isEmpty()) emptyMap() else {
            val result = catalog.read(missing.toList())
            (result as? DomainResult.Success)?.value.orEmpty().associateBy { it.id }
        }
        return cached.mapValues { (id, track) ->
            HistoryTrackDetails(track, PlaybackTrack(id, track?.title ?: remote[id]?.title,
                track?.artist?.takeUnless(String::isBlank) ?: remote[id]?.artists?.takeUnless(String::isBlank),
                remote[id]?.credits.orEmpty()))
        }
    }
}
