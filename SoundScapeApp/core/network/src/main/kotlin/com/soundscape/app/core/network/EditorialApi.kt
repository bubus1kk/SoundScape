package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Tag

@Serializable
data class EditorialCityDto(val placeId: String?, val title: String, val binding: String)

@Serializable
data class EditorialPlaceDto(val placeId: String)

@Serializable
data class EditorialRevisionDto(val placeId: String, val expectedRevision: Int)

@Serializable
data class EditorialDraftDto(
    val placeId: String,
    val playlistId: String?,
    val revision: Int,
    val title: String,
    val description: String,
    val coverPath: String?,
    val genreIds: List<Int>,
    val tagIds: List<Int>,
    val trackIds: List<String>,
    val approvedRevision: Int?,
    val approvedBy: String?,
    val approvedAt: String?,
    val publishedRevision: Int?,
    val isPublished: Boolean,
)

@Serializable
data class EditorialFindingDto(val code: String, val trackId: String? = null)

@Serializable
data class EditorialReadinessDto(
    val revision: Int,
    val issues: List<EditorialFindingDto>,
    val readyForApproval: Boolean,
    val readyForPublication: Boolean,
    val approvalValid: Boolean,
    val inAppCount: Int,
    val externalOnlyCount: Int,
)

interface EditorialApi {
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/list_editorial_cities")
    suspend fun cities(
        @Body request: JsonObject, @Tag credential: SessionCredential,
    ): Response<List<EditorialCityDto>>

    @Headers("X-Soundscape-Auth: Authenticated", "Accept: application/geo+json")
    @GET("rest/v1/places?select=id,title,description,cover_path,geom")
    suspend fun cityLocations(
        @Query("id") ids: String, @Tag credential: SessionCredential,
    ): Response<PlaceFeatureCollectionDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/get_editorial_draft")
    suspend fun draft(
        @Body request: EditorialPlaceDto, @Tag credential: SessionCredential,
    ): Response<EditorialDraftDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/save_editorial_draft")
    suspend fun save(@Body request: JsonObject, @Tag credential: SessionCredential): Response<EditorialDraftDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/check_editorial_draft")
    suspend fun check(
        @Body request: EditorialPlaceDto, @Tag credential: SessionCredential,
    ): Response<EditorialReadinessDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/approve_editorial_draft")
    suspend fun approve(
        @Body request: EditorialRevisionDto, @Tag credential: SessionCredential,
    ): Response<EditorialDraftDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/publish_editorial_draft")
    suspend fun publish(
        @Body request: EditorialRevisionDto, @Tag credential: SessionCredential,
    ): Response<EditorialDraftDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/unpublish_editorial_playlist")
    suspend fun unpublish(
        @Body request: EditorialRevisionDto, @Tag credential: SessionCredential,
    ): Response<EditorialDraftDto>
}
