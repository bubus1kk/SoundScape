package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Track
import java.util.UUID

interface MusicPlaceRepository : VisiblePlacesReader {

    suspend fun getNearby(
        center: GeoPoint,
        radiusMeters: Int,
        page: PageRequest = PageRequest(),
    ): DomainResult<Page<MapPlace>>

    suspend fun getDiscoveryCandidates(page: PageRequest = PageRequest()): DomainResult<Page<MapPlace>>

    suspend fun revalidateDiscoveryCandidate(candidate: MapPlace): DomainResult<MapPlace?> =
        DomainResult.Success(null)

    suspend fun getCandidateTracks(candidate: MapPlace): DomainResult<List<Track>> =
        getDiscoveryTracks(candidate.id, candidate.kind)

    suspend fun getDiscoveryTracks(placeId: UUID, kind: MapPlaceKind): DomainResult<List<Track>>
}
