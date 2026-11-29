package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoBounds
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlaceKind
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

    override suspend fun getDiscoveryCandidates(page: PageRequest) = visible.getVisible(WORLD, page)

    override suspend fun getDiscoveryTracks(
        placeId: UUID, kind: MapPlaceKind,
    ): DomainResult<List<Track>> = when (kind) {
        MapPlaceKind.CITY -> getPlace(placeId).flatMap { place ->
            val playlistId = place.playlistId
            if (playlistId == null) DomainResult.Success(emptyList())
            else playlists.get(playlistId).map { it.items.map { item -> item.track } }
        }
        MapPlaceKind.PIN -> pins.get(placeId).flatMap { pin ->
            if (pin.visibility != Visibility.PUBLIC) DomainResult.Failure(DomainError.NotFound)
            else resolveTracks(pin.trackIds)
        }
    }

    private suspend fun resolveTracks(ids: List<UUID>): DomainResult<List<Track>> {
        val result = mutableListOf<Track>()
        for (id in ids) {
            when (val track = tracks.getTrack(id)) {
                is DomainResult.Failure -> return track
                is DomainResult.Success -> result += track.value
            }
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
