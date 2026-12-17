package com.soundscape.app.navigation

import com.soundscape.app.core.domain.model.CachedTrackMetadata
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.core.domain.repository.TrackMetadataCache
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import java.time.Instant
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryTrackLookupTest {
    private val known = UUID.randomUUID()
    private val played = UUID.randomUUID()
    private val gone = UUID.randomUUID()
    private val catalog = Catalog()
    private val cached = Track(known, "Cached song", "Cached artist", 90.seconds, TrackAvailability.IN_APP)
    private val cache = Cache()
    private val lookup = HistoryTrackLookup(cache, catalog)

    @Test
    fun uncachedPlaysAreFetchedTogetherWithoutRepeatsOrInventedAvailability() = runBlocking {
        val result = lookup.read(listOf(known, played, played, gone), offline = false)

        assertEquals(listOf(listOf(played, gone)), catalog.requests)
        assertEquals(cached, result.getValue(known).cached)
        assertEquals("Catalog song", result.getValue(played).playback.title)
        assertEquals("Catalog artist", result.getValue(played).playback.artist)
        assertNull(result.getValue(played).cached)
        assertNull(result.getValue(gone).playback.title)
    }

    @Test
    fun offlineHistoryKeepsCachedMetadataWithoutCatalogCalls() = runBlocking {
        val result = lookup.read(listOf(known, played), offline = true)

        assertEquals(emptyList<List<UUID>>(), catalog.requests)
        assertEquals("Cached song", result.getValue(known).playback.title)
        assertNull(result.getValue(played).playback.artist)
    }

    @Test
    fun missingCachedArtistCanBeFilledWithoutChangingCachedAvailability() = runBlocking {
        cache.track = cached.copy(artist = "")
        catalog.response = DomainResult.Success(listOf(TrackMetadata(known, "Other title", "Found artist", 90_000)))
        val result = lookup.read(listOf(known), offline = false).getValue(known)

        assertEquals("Cached song", result.playback.title)
        assertEquals("Found artist", result.playback.artist)
        assertEquals(TrackAvailability.IN_APP, result.cached?.availability)
    }

    @Test
    fun catalogFailureDoesNotRemoveHistoryRows() = runBlocking {
        catalog.response = DomainResult.Failure(DomainError.Network)
        val result = lookup.read(listOf(played, known), offline = false)

        assertEquals(setOf(played, known), result.keys)
        assertEquals(played, result.getValue(played).playback.id)
        assertNull(result.getValue(played).playback.title)
        assertEquals("Cached artist", result.getValue(known).playback.artist)
    }

    private inner class Cache : TrackMetadataCache {
        var track = cached
        override suspend fun read(trackId: UUID) =
            track.takeIf { it.id == trackId }?.let { CachedTrackMetadata(it, Instant.EPOCH) }
    }

    private inner class Catalog : TrackMetadataReader {
        val requests = mutableListOf<List<UUID>>()
        var response: DomainResult<List<TrackMetadata>> =
            DomainResult.Success(listOf(TrackMetadata(played, "Catalog song", "Catalog artist", 90_000)))

        override suspend fun read(ids: List<UUID>): DomainResult<List<TrackMetadata>> {
            requests += ids
            return response
        }
    }
}
