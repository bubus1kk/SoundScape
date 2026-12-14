package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.network.CatalogMetadataDto
import com.soundscape.app.core.network.TracksApi
import com.soundscape.app.core.network.TrackArtistLinkDto
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchHit
import dagger.Lazy
import java.util.UUID
import javax.inject.Inject

private const val MAX_ARTIST_TRACKS = 100

class ArtistCatalog @Inject constructor(
    private val catalog: Lazy<TracksApi>,
    private val remote: RemoteCall,
) {
    suspend fun primaryArtist(track: UUID) =
        remote.execute({ catalog.get().primaryArtists("eq.$track") }, ::unambiguousArtist)

    suspend fun tracks(artist: UUID) =
        remote.execute({ catalog.get().byArtist("eq.$artist", MAX_ARTIST_TRACKS) }, ::artistPlaybackTracks)
}

internal fun artistPlaybackTracks(rows: List<CatalogMetadataDto>): List<PlaybackTrack> =
    rows.map { row ->
        val id = UUID.fromString(row.id)
        require(id.toString().equals(row.id, ignoreCase = true) && row.title.isNotBlank())
        val credits = row.credits.sortedBy { it.order }.mapNotNull { it.artists?.name }
            .distinct().joinToString(", ").ifBlank { null }
        PlaybackTrack(id, row.title, credits)
    }.distinctBy { it.id }

internal fun unambiguousArtist(rows: List<TrackArtistLinkDto>): SearchHit? {
    val row = rows.singleOrNull() ?: return null
    val id = UUID.fromString(row.artistId)
    require(id.toString().equals(row.artistId, ignoreCase = true))
    val name = row.artists?.name?.takeUnless(String::isBlank)
    return name?.let { SearchHit(SearchCategory.ARTIST, id, it, null, null, null) }
}
