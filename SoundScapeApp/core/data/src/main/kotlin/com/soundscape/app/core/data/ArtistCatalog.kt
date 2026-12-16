package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.ArtistCredit
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.artistLabel
import com.soundscape.app.core.network.CatalogMetadataDto
import com.soundscape.app.core.network.TracksApi
import com.soundscape.app.core.network.TrackCreditDto
import dagger.Lazy
import java.util.UUID
import javax.inject.Inject

private const val MAX_ARTIST_TRACKS = 100

class ArtistCatalog @Inject constructor(
    private val catalog: Lazy<TracksApi>,
    private val remote: RemoteCall,
) {
    suspend fun credits(track: UUID) =
        remote.execute({ catalog.get().artistCredits("eq.$track") }, ::orderedCredits)

    suspend fun tracks(artist: UUID) =
        remote.execute({ catalog.get().byArtist("eq.$artist", MAX_ARTIST_TRACKS) }, ::artistPlaybackTracks)
}

internal fun artistPlaybackTracks(rows: List<CatalogMetadataDto>): List<PlaybackTrack> =
    rows.map { row ->
        val id = UUID.fromString(row.id)
        require(id.toString().equals(row.id, ignoreCase = true) && row.title.isNotBlank())
        val credits = orderedCredits(row.credits)
        PlaybackTrack(id, row.title, credits.artistLabel(), credits)
    }.distinctBy { it.id }

internal fun orderedCredits(rows: List<TrackCreditDto>): List<ArtistCredit> =
    rows.sortedBy { it.order }.mapNotNull { row ->
        val name = row.artists?.name?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val id = row.artistId?.let { raw ->
            runCatching { UUID.fromString(raw) }.getOrNull()?.takeIf { it.toString().equals(raw, ignoreCase = true) }
        }
        ArtistCredit(id, name)
    }.distinctBy { it.id ?: it.name }
