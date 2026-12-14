package com.soundscape.app.core.data

import com.soundscape.app.core.network.CatalogMetadataDto
import com.soundscape.app.core.network.TrackArtistDto
import com.soundscape.app.core.network.TrackArtistLinkDto
import com.soundscape.app.core.network.TrackCreditDto
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtistTracksTest {
    @Test
    fun mapsStableIdsAndOrderedCreditsWithoutDuplicatingTrack() {
        val id = UUID.randomUUID()
        val row = CatalogMetadataDto(id.toString(), "Song", 120_000L,
            listOf(TrackCreditDto(2, TrackArtistDto("Guest")), TrackCreditDto(1, TrackArtistDto("Artist"))))
        val track = artistPlaybackTracks(listOf(row, row)).single()
        assertEquals(id, track.id)
        assertEquals("Song", track.title)
        assertEquals("Artist, Guest", track.artist)
    }

    @Test
    fun onlyAUniquePrimaryCreditIsNavigable() {
        val id = UUID.randomUUID()
        val link = TrackArtistLinkDto(id.toString(), TrackArtistDto("Artist"))
        assertEquals(id, unambiguousArtist(listOf(link))?.id)
        assertNull(unambiguousArtist(emptyList()))
        assertNull(unambiguousArtist(listOf(link, link.copy(artistId = UUID.randomUUID().toString()))))
    }

    @Test
    fun unknownCreditsDoNotBecomeFakeArtistNames() {
        val row = CatalogMetadataDto(UUID.randomUUID().toString(), "Song", 120_000L)
        assertNull(artistPlaybackTracks(listOf(row)).single().artist)
    }
}
