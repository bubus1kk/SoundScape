package com.soundscape.app.core.data

import com.soundscape.app.core.network.CatalogMetadataDto
import com.soundscape.app.core.network.TrackArtistDto
import com.soundscape.app.core.domain.model.ArtistCredit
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
    fun onlyAUniqueCreditCanBeOpenedWithoutChoosing() {
        val id = UUID.randomUUID()
        val link = TrackCreditDto(1, TrackArtistDto("Artist"), id.toString())
        assertEquals(id, orderedCredits(listOf(link)).singleOrNull()?.id)
        assertNull(orderedCredits(emptyList()).singleOrNull())
        val guest = link.copy(order = 2, artistId = UUID.randomUUID().toString())
        assertNull(orderedCredits(listOf(link, guest)).singleOrNull())
        assertEquals(listOf(id, UUID.fromString(guest.artistId)), orderedCredits(listOf(guest, link)).map { it.id })
    }

    @Test
    fun preservesPunctuationAndRejectsMissingOrMalformedArtistIds() {
        val id = UUID.randomUUID()
        val valid = TrackCreditDto(1, TrackArtistDto("One, Two & Co"), id.toString())
        val bad = TrackCreditDto(2, TrackArtistDto("Guest"), "1-1-1-1-1")
        val missing = TrackCreditDto(3, TrackArtistDto("No ID"))
        val links = listOf(missing, bad, valid, valid.copy(order = 4), valid.copy(artists = null))
        assertEquals(listOf(ArtistCredit(id, "One, Two & Co"), ArtistCredit(null, "Guest"),
            ArtistCredit(null, "No ID")), orderedCredits(links))
        val row = CatalogMetadataDto(UUID.randomUUID().toString(), "Song", 120_000L, links)
        assertEquals(orderedCredits(links), artistPlaybackTracks(listOf(row)).single().credits)
    }

    @Test
    fun unknownCreditsDoNotBecomeFakeArtistNames() {
        val row = CatalogMetadataDto(UUID.randomUUID().toString(), "Song", 120_000L)
        assertNull(artistPlaybackTracks(listOf(row)).single().artist)
    }
}
