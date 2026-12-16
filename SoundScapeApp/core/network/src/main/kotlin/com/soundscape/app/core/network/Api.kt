package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import kotlinx.serialization.SerialName
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.POST
import retrofit2.http.Headers

@Serializable
data class VisiblePlacesRequestDto(
    val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double,
    val limit: Int, val offset: Int,
)
@Serializable
data class PlaceSummaryDto(
    val id: String, val kind: String, val title: String, val latitude: Double, val longitude: Double,
    val description: String? = null, val playlistId: String? = null, val coverPath: String? = null,
    val isEditorialCity: Boolean = false,
    val discoveryTrackIds: List<String>? = null,
)
@Serializable
data class DiscoveryCandidatesDto(val limit: Int, val offset: Int, val placeId: String? = null)
@Serializable
data class PlacePageDto(val items: List<PlaceSummaryDto>, val limit: Int, val offset: Int, val hasMore: Boolean)
@Serializable
data class SearchTracksRequestDto(
    val query: String, val onlyInApp: Boolean, val limit: Int, val offset: Int,
    val genreIds: List<Int>, val moodIds: List<Int>,
)
@Serializable
data class TrackViewDto(
    val id: String, val title: String, val artist: String, val durationMs: Long,
    val availability: String, val provider: String? = null,
)
@Serializable
data class CatalogPageDto(val items: List<TrackViewDto>, val limit: Int, val offset: Int, val hasMore: Boolean)
interface PlacesApi {
    @Headers("X-Soundscape-Auth: Public")
    @POST("rest/v1/rpc/get_visible_places")
    suspend fun visible(@Body request: VisiblePlacesRequestDto): Response<PlacePageDto>
}
interface TracksApi {
    @Headers("X-Soundscape-Auth: Public")
    @GET("rest/v1/track_artists?select=credit_order,artist_id,artists(name)&order=credit_order.asc")
    suspend fun artistCredits(@Query("track_id") track: String): Response<List<TrackCreditDto>>

    @Headers("X-Soundscape-Auth: Public")
    @GET("rest/v1/tracks?select=id,title,duration_ms,track_artists(credit_order,artist_id,artists(name))," +
        "credit:track_artists!inner()&order=title.asc,id.asc")
    suspend fun byArtist(@Query("credit.artist_id") artist: String,
        @Query("limit") limit: Int): Response<List<CatalogMetadataDto>>

    @Headers("X-Soundscape-Auth: Public")
    @POST("functions/v1/v1-search-tracks")
    suspend fun search(@Body request: SearchTracksRequestDto): Response<CatalogPageDto>
}


@Serializable
data class NearbyPlacesDto(
    val latitude: Double, val longitude: Double, val radiusM: Int, val limit: Int, val offset: Int,
)

@Serializable
data class PlaceFeatureCollectionDto(val type: String, val features: List<PlaceFeatureDto>)

@Serializable
data class PlaceFeatureDto(val geometry: PlaceGeometryDto, val properties: PlacePropertiesDto)

@Serializable
data class PlaceGeometryDto(val type: String, val coordinates: List<Double>)

@Serializable
data class PlacePropertiesDto(
    val id: String,
    val title: String,
    val description: String? = null,
    @SerialName("cover_path") val coverPath: String? = null,
)

@Serializable
data class OfficialPlaylistDto(val id: String, @SerialName("cover_path") val coverPath: String?)

interface MapContentApi {
    @Headers("X-Soundscape-Auth: Public")
    @POST("rest/v1/rpc/get_discovery_candidates")
    suspend fun discoveryCandidates(@Body request: DiscoveryCandidatesDto): Response<PlacePageDto>

    @Headers("X-Soundscape-Auth: Public")
    @POST("rest/v1/rpc/get_nearby_places")
    suspend fun nearby(@Body request: NearbyPlacesDto): Response<PlacePageDto>

    @Headers("X-Soundscape-Auth: Public", "Accept: application/geo+json")
    @GET("rest/v1/places?select=id,title,description,cover_path,geom&is_published=eq.true&limit=1")
    suspend fun place(@Query("id") id: String): Response<PlaceFeatureCollectionDto>

    @Headers("X-Soundscape-Auth: Public")
    @GET("rest/v1/playlists?select=id,cover_path&is_editorial=eq.true&visibility=eq.PUBLIC" +
        "&published_at=not.is.null&order=published_at.desc,id&limit=1")
    suspend fun officialPlaylist(@Query("place_id") placeId: String): Response<List<OfficialPlaylistDto>>
}
