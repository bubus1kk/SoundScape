package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoBounds
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.MusicPlaceRepository
import com.soundscape.app.core.domain.repository.PlaceCards
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.TrackCatalog
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import com.soundscape.app.core.domain.repository.TrackSearcher
import com.soundscape.app.core.domain.repository.VisiblePlacesReader
import com.soundscape.app.core.network.MapContentApi
import com.soundscape.app.core.network.DiscoveryCandidatesDto
import com.soundscape.app.core.network.NearbyPlacesDto
import com.soundscape.app.core.network.PlaceFeatureDto
import com.soundscape.app.core.network.PlacePageDto
import com.soundscape.app.core.network.PlaceSummaryDto
import dagger.Lazy
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

/** Public map detail and radius queries backed by RLS and the map RPCs. */
@Singleton
class RemoteMusicPlaces @Inject constructor(
    private val api: Lazy<MapContentApi>,
    private val remote: RemoteCall,
    private val visible: VisiblePlacesReader,
    private val playlists: PlaylistReader,
    private val pins: MusicPins,
    private val tracks: TrackCatalog,
) : PlaceCards, MusicPlaceRepository, VisiblePlacesReader by visible {
    override suspend fun getPlace(id: UUID): DomainResult<MusicPlace> =
        remote.execute({ api.get().place("eq.$id") }) {
            require(it.type == "FeatureCollection" && it.features.size <= 1)
            it.features.singleOrNull()?.toMusicPlace(id)
        }.flatMap { place ->
            if (place == null) DomainResult.Failure(DomainError.NotFound)
            else remote.execute({ api.get().officialPlaylist("eq.$id") }) { rows ->
                require(rows.size <= 1)
                val playlist = rows.singleOrNull()
                place.copy(playlistId = playlist?.id?.toUuid(), coverPath = playlist?.coverPath ?: place.coverPath)
            }
        }

    override suspend fun getNearby(center: GeoPoint, radiusMeters: Int, page: PageRequest) =
        remote.execute({
            api.get().nearby(NearbyPlacesDto(center.latitude, center.longitude, radiusMeters, page.limit, page.offset),
            )
        }) { result ->
            require(result.limit == page.limit && result.offset == page.offset && result.items.size <= page.limit)
            result.toDomain()
        }

    override suspend fun getDiscoveryCandidates(page: PageRequest): DomainResult<Page<MapPlace>> {
        val result = discoveryPage(DiscoveryCandidatesDto(page.limit, page.offset))
        // Older deployments retain the original music-required discovery contract.
        return if (result is DomainResult.Failure && result.error == DomainError.NotFound) {
            visible.getVisible(WORLD, page)
        } else result
    }

    override suspend fun revalidateDiscoveryCandidate(candidate: MapPlace): DomainResult<MapPlace?> {
        val result = discoveryPage(DiscoveryCandidatesDto(1, 0, candidate.id.toString()))
        if (result is DomainResult.Failure && result.error == DomainError.NotFound) {
            return DomainResult.Success(null)
        }
        return result.map { page ->
            page.items.singleOrNull()?.takeIf { fresh -> fresh.id == candidate.id && fresh.kind == candidate.kind }
        }
    }

    private suspend fun discoveryPage(request: DiscoveryCandidatesDto) =
        remote.execute({ api.get().discoveryCandidates(request) }) {
            require(it.limit == request.limit && it.offset == request.offset && it.items.size <= request.limit)
            it.toDomain()
        }

    override suspend fun getCandidateTracks(candidate: MapPlace): DomainResult<List<Track>> {
        val linked = candidate.discoveryTrackIds
        return when {
            candidate.isEditorialCity && candidate.kind == MapPlaceKind.CITY ->
                candidate.playlistId?.let { discoverPlaylistTracks(candidate.id, it) }
                    ?: DomainResult.Success(emptyList())
            candidate.kind == MapPlaceKind.PIN && linked != null -> resolveTracks(linked.shuffled(), limit = 1)
            else -> getDiscoveryTracks(candidate.id, candidate.kind)
        }
    }

    override suspend fun getDiscoveryTracks(
        placeId: UUID, kind: MapPlaceKind,
    ): DomainResult<List<Track>> {
        val result = when (kind) {
            MapPlaceKind.CITY -> discoverCityTracks(placeId)
            MapPlaceKind.PIN -> discoverPinTracks(placeId)
        }
        return if (result is DomainResult.Failure && result.error in UNAVAILABLE_DISCOVERY_PLACE) {
            DomainResult.Success(emptyList())
        } else result
    }

    private suspend fun discoverCityTracks(placeId: UUID): DomainResult<List<Track>> =
        getPlace(placeId).flatMap { place ->
            val playlistId = place.playlistId
            if (playlistId == null) DomainResult.Success(emptyList())
            else discoverPlaylistTracks(placeId, playlistId)
        }

    private suspend fun discoverPlaylistTracks(placeId: UUID, playlistId: UUID) =
        playlists.get(playlistId).flatMap { playlist ->
                if (playlist.visibility == Visibility.PUBLIC && playlist.placeId == placeId && playlist.isEditorial) {
                    resolveTracks(playlist.items.map { it.track.id })
                } else DomainResult.Success(emptyList())
        }

    private suspend fun discoverPinTracks(placeId: UUID) = pins.get(placeId).flatMap { pin ->
        if (pin.visibility != Visibility.PUBLIC) DomainResult.Success(emptyList())
        else resolveTracks(pin.trackIds)
    }

    private suspend fun resolveTracks(
        ids: List<UUID>, limit: Int = MAX_DISCOVERY_TRACK_REVIEW,
    ): DomainResult<List<Track>> {
        val result = mutableListOf<Track>()
        for (id in ids.distinct().take(MAX_DISCOVERY_TRACK_REVIEW)) {
            when (val track = tracks.getTrack(id)) {
                is DomainResult.Failure -> if (track.error !in UNPLAYABLE_DISCOVERY_TRACK) return track
                is DomainResult.Success -> result += track.value
            }
            if (result.size >= limit) break
        }
        return DomainResult.Success(result)
    }
}

internal fun PlaceFeatureDto.toMusicPlace(id: UUID): MusicPlace {
    require(geometry.type == "Point" && geometry.coordinates.size == 2)
    val (longitude, latitude) = geometry.coordinates
    require(properties.title.isNotBlank())
    return MusicPlace(
        properties.id.toUuid(id), properties.title, requiredPoint(latitude, longitude),
        properties.description, coverPath = properties.coverPath,
    )
}

private fun PlacePageDto.toDomain() =
    Page(items.map(PlaceSummaryDto::toDomain), hasMore)

private const val MAX_DISCOVERY_TRACK_REVIEW = 12
private val UNAVAILABLE_DISCOVERY_PLACE = setOf(DomainError.NotFound, DomainError.Forbidden)
private val UNPLAYABLE_DISCOVERY_TRACK = UNAVAILABLE_DISCOVERY_PLACE + DomainError.PlaybackUnavailable

private val WORLD = worldBounds()

private const val WORLD_LATITUDE = 90.0
private const val WORLD_LONGITUDE = 180.0

private fun worldBounds(): GeoBounds {
    val southWest = requiredPoint(-WORLD_LATITUDE, -WORLD_LONGITUDE)
    val northEast = requiredPoint(WORLD_LATITUDE, WORLD_LONGITUDE)
    return (GeoBounds.create(southWest, northEast) as DomainResult.Success).value
}

/** Exact recording metadata and source availability are read independently. */
class RemoteTrackCatalog @Inject constructor(
    private val searcher: TrackSearcher,
    private val metadata: TrackMetadataReader,
    private val sources: PlaybackSourceResolver,
) : TrackCatalog, TrackSearcher by searcher {
    override suspend fun getTrack(id: UUID): DomainResult<Track> = metadata.read(listOf(id)).flatMap { rows ->
        val record = rows.singleOrNull()
        if (record == null) DomainResult.Failure(DomainError.NotFound)
        else sources.resolve(id).flatMap { source ->
            val availability = when (source) {
                is PlaybackSource.InApp -> TrackAvailability.IN_APP
                is PlaybackSource.External -> TrackAvailability.EXTERNAL_ONLY
            }
            val track = Track(id, record.title, record.artists ?: "Unknown artist", record.durationMs.milliseconds,
                availability)
            track.validate().map { track }
        }
    }
}
