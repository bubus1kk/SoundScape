package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Tag

/** Object lookup, using the caller's permissions. */
@Serializable
data class ObjectIdDto(val id: String)

/** Offset parameters shared by collection RPCs. */
@Serializable
data class OffsetDto(val limit: Int, val offset: Int)

/** Visibility scope and pagination for a content library. */
@Serializable
data class ScopedOffsetDto(val scope: String, val limit: Int, val offset: Int)

/** Cursor-free page returned by PostgREST content RPCs. */
@Serializable
data class OffsetPageDto<T>(val items: List<T>, val limit: Int, val offset: Int, val hasMore: Boolean)

/** Versioned deletion, with an optional receipt key. */
@Serializable
data class DeleteContentDto(val id: String, val expectedRevision: Long, val idempotencyKey: String)

/** Acknowledged single-object operation. */
@Serializable
data class ContentActionDto(val success: Boolean, val id: String)

/** Request to create or update a musical pin. */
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

/** Musical pin detail returned by the API. */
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

/** Request to create or update a diary entry. */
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

/** Diary detail, with effective map coordinates available in list responses. */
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

/** Owner diary filters and pagination. */
@Serializable
data class ListDiaryDto(
    val limit: Int,
    val offset: Int,
    val dateFrom: String? = null,
    val dateTo: String? = null,
    val locationQuery: String? = null,
    val mapOnly: Boolean = false,
)

/** Ordered journey stop; kind distinguishes a published place from a pin. */
@Serializable
data class JourneyStopDto(val kind: String, val id: String, val position: Int)

/** Request to create or update a journey. */
@Serializable
data class SaveJourneyDto(
    val id: String,
    val title: String,
    val visibility: String,
    val stops: List<JourneyStopDto>,
    val playlistId: String? = null,
    val idempotencyKey: String? = null,
    val expectedRevision: Long? = null,
)

/** Journey detail with durations and readiness resolved by the backend. */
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
)

/** Pin, diary and journey RPCs available to the Android client. */
interface PinApi {
    /** Reads an accessible music pin. */
    @POST("rest/v1/rpc/get_music_pin")
    @Headers("X-Soundscape-Auth: OptionalUser")
    suspend fun pin(@Body request: ObjectIdDto, @Tag credential: SessionCredential): Response<MusicPinDto>

    /** Lists the caller's pins. */
    @POST("rest/v1/rpc/list_my_music_pins")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun pins(
        @Body request: OffsetDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<MusicPinDto>>

    /** Creates or updates a pin. */
    @POST("rest/v1/rpc/save_music_pin")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun savePin(@Body request: SavePinDto, @Tag credential: SessionCredential): Response<MusicPinDto>

    /** Deletes a pin at its expected revision. */
    @POST("rest/v1/rpc/delete_music_pin")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun deletePin(
        @Body request: DeleteContentDto, @Tag credential: SessionCredential,
    ): Response<ContentActionDto>

}

/** Diary RPCs available to guests or the entry owner as permitted by the backend. */
interface DiaryApi {
    /** Reads an accessible diary entry. */
    @POST("rest/v1/rpc/get_travel_event")
    @Headers("X-Soundscape-Auth: OptionalUser")
    suspend fun diaryEntry(@Body request: ObjectIdDto, @Tag credential: SessionCredential): Response<DiaryDto>

    /** Lists the caller's diary entries. */
    @POST("rest/v1/rpc/list_travel_events")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun diary(
        @Body request: ListDiaryDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<DiaryDto>>

    /** Creates or updates a diary entry. */
    @POST("rest/v1/rpc/save_travel_event")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun saveDiary(@Body request: SaveDiaryDto, @Tag credential: SessionCredential): Response<DiaryDto>

    /** Deletes a diary entry at its expected revision. */
    @POST("rest/v1/rpc/delete_travel_event")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun deleteDiary(
        @Body request: DeleteContentDto, @Tag credential: SessionCredential,
    ): Response<ContentActionDto>

}

/** Journey detail, libraries and writes. */
interface JourneyApi {
    /** Reads an accessible journey. */
    @POST("rest/v1/rpc/get_music_journey")
    @Headers("X-Soundscape-Auth: OptionalUser")
    suspend fun journey(@Body request: ObjectIdDto, @Tag credential: SessionCredential): Response<JourneyDto>

    /** Lists public or owned journeys. */
    @POST("rest/v1/rpc/list_music_journeys")
    @Headers("X-Soundscape-Auth: OptionalUser")
    suspend fun journeys(
        @Body request: ScopedOffsetDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<JourneyDto>>

    /** Creates or updates a journey. */
    @POST("rest/v1/rpc/save_music_journey")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun saveJourney(@Body request: SaveJourneyDto, @Tag credential: SessionCredential): Response<JourneyDto>

    /** Deletes a journey at its expected revision. */
    @POST("rest/v1/rpc/delete_music_journey")
    @Headers("X-Soundscape-Auth: Authenticated")
    suspend fun deleteJourney(
        @Body request: DeleteContentDto, @Tag credential: SessionCredential,
    ): Response<ContentActionDto>
}
