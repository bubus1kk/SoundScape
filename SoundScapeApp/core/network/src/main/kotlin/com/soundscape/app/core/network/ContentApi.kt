package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Tag

@Serializable
data class ObjectIdDto(val id: String)

@Serializable
data class OffsetDto(val limit: Int, val offset: Int)

@Serializable
data class ScopedOffsetDto(val scope: String, val limit: Int, val offset: Int)

@Serializable
data class OffsetPageDto<T>(val items: List<T>, val limit: Int, val offset: Int, val hasMore: Boolean)

@Serializable
data class DeleteContentDto(val id: String, val expectedRevision: Long, val idempotencyKey: String)

@Serializable
data class ContentActionDto(val success: Boolean, val id: String)

@Serializable
data class SavePinDto(
    val id: String,
    val title: String,
    val latitude: Double,
    val longitude: Double,
    val visibility: String,
    val trackIds: List<String>,
    val photoPaths: List<String>,
    val description: String? = null,
    val visitDate: String? = null,
    val idempotencyKey: String? = null,
    val expectedRevision: Long? = null,
)

@Serializable
data class MusicPinDto(
    val id: String,
    val ownerId: String,
    val title: String,
    val latitude: Double,
    val longitude: Double,
    val visibility: String,
    val trackIds: List<String>,
    val photoPaths: List<String>,
    val revision: Long,
    val description: String? = null,
    val visitDate: String? = null,
)

@Serializable
data class SaveDiaryDto(
    val id: String,
    val title: String,
    val eventDate: String,
    val trackIds: List<String>,
    val photoPaths: List<String>,
    val visibility: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationName: String? = null,
    val musicPinId: String? = null,
    val body: String? = null,
    val idempotencyKey: String? = null,
    val expectedRevision: Long? = null,
)

@Serializable
data class DiaryDto(
    val id: String,
    val ownerId: String,
    val title: String,
    val eventDate: String,
    val visibility: String,
    val trackIds: List<String>,
    val photoPaths: List<String>,
    val revision: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val mapLatitude: Double? = null,
    val mapLongitude: Double? = null,
    val locationName: String? = null,
    val musicPinId: String? = null,
    val body: String? = null,
)

@Serializable
data class ListDiaryDto(
    val limit: Int,
    val offset: Int,
    val dateFrom: String? = null,
    val dateTo: String? = null,
    val locationQuery: String? = null,
    val mapOnly: Boolean = false,
)

@Serializable
data class JourneyStopDto(val kind: String, val id: String, val position: Int)

@Serializable
data class SaveJourneyDto(
    val id: String,
    val title: String,
    val visibility: String,
    val stops: List<JourneyStopDto>,
    val playlistId: String? = null,
    val idempotencyKey: String? = null,
    val expectedRevision: Long? = null,
    val description: String? = null,
    val newTrackIds: List<String>? = null,
)

@Serializable
data class JourneyDto(
    val id: String,
    val ownerId: String,
    val title: String,
    val visibility: String,
    val stops: List<JourneyStopDto>,
    val revision: Long,
    val durationMs: Long,
    val inAppDurationMs: Long,
    val routeStatus: String,
    val canGenerate: Boolean,
    val playlistId: String? = null,
    val description: String? = null,
)

interface PinApi {
    @POST("rest/v1/rpc/get_music_pin")
    @Headers("X-Soundscape-Auth: OptionalUser")
    suspend fun pin(@Body request: ObjectIdDto, @Tag credential: SessionCredential): Response<MusicPinDto>

    @POST("rest/v1/rpc/list_my_music_pins")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun pins(
        @Body request: OffsetDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<MusicPinDto>>

    @POST("rest/v1/rpc/save_music_pin")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun savePin(@Body request: SavePinDto, @Tag credential: SessionCredential): Response<MusicPinDto>

    @POST("rest/v1/rpc/delete_music_pin")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun deletePin(
        @Body request: DeleteContentDto, @Tag credential: SessionCredential,
    ): Response<ContentActionDto>

}

interface DiaryApi {
    @POST("rest/v1/rpc/get_travel_event")
    @Headers("X-Soundscape-Auth: OptionalUser")
    suspend fun diaryEntry(@Body request: ObjectIdDto, @Tag credential: SessionCredential): Response<DiaryDto>

    @POST("rest/v1/rpc/list_travel_events")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun diary(
        @Body request: ListDiaryDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<DiaryDto>>

    @POST("rest/v1/rpc/save_travel_event")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun saveDiary(@Body request: SaveDiaryDto, @Tag credential: SessionCredential): Response<DiaryDto>

    @POST("rest/v1/rpc/delete_travel_event")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun deleteDiary(
        @Body request: DeleteContentDto, @Tag credential: SessionCredential,
    ): Response<ContentActionDto>

}

interface JourneyApi {
    @POST("rest/v1/rpc/get_music_journey")
    @Headers("X-Soundscape-Auth: OptionalUser")
    suspend fun journey(@Body request: ObjectIdDto, @Tag credential: SessionCredential): Response<JourneyDto>

    @POST("rest/v1/rpc/list_music_journeys")
    @Headers("X-Soundscape-Auth: OptionalUser")
    suspend fun journeys(
        @Body request: ScopedOffsetDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<JourneyDto>>

    @POST("rest/v1/rpc/save_music_journey")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun saveJourney(@Body request: SaveJourneyDto, @Tag credential: SessionCredential): Response<JourneyDto>

    @POST("rest/v1/rpc/delete_music_journey")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun deleteJourney(
        @Body request: DeleteContentDto, @Tag credential: SessionCredential,
    ): Response<ContentActionDto>
}
