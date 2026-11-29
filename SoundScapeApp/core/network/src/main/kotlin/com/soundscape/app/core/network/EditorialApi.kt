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

/** City binding returned for editorial staff. */
@Serializable
data class EditorialCityDto(val placeId: String?, val title: String, val binding: String)

/** Editorial city reference. */
@Serializable
data class EditorialPlaceDto(val placeId: String)

/** Revision to approve, publish, or withdraw. */
@Serializable
data class EditorialRevisionDto(val placeId: String, val expectedRevision: Int)

/** Editable draft and its independent approval and publication state. */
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

/** Finding in the backend's validation of a draft. */
@Serializable
data class EditorialFindingDto(val code: String, val trackId: String? = null)

/** Server readiness report for one revision. */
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

/** Editorial staff workflow. Role and owner entitlement are enforced by the server. */
interface EditorialApi {
    /** Returns the binding status of approved cities. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/list_editorial_cities")
    suspend fun cities(
        @Body request: JsonObject, @Tag credential: SessionCredential,
    ): Response<List<EditorialCityDto>>

    /** Resolves coordinates for the bound editorial cities, including unpublished rows. */
    @Headers("X-Soundscape-Auth: Authenticated", "Accept: application/geo+json")
    @GET("rest/v1/places?select=id,title,description,cover_path,geom")
    suspend fun cityLocations(
        @Query("id") ids: String, @Tag credential: SessionCredential,
    ): Response<PlaceFeatureCollectionDto>

    /** Reads the draft for a bound city. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/get_editorial_draft")
    suspend fun draft(
        @Body request: EditorialPlaceDto, @Tag credential: SessionCredential,
    ): Response<EditorialDraftDto>

    /** Saves edits with the supplied revision. Null cover explicitly clears it. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/save_editorial_draft")
    suspend fun save(@Body request: JsonObject, @Tag credential: SessionCredential): Response<EditorialDraftDto>

    /** Checks the current draft. The response carries the revision checked. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/check_editorial_draft")
    suspend fun check(
        @Body request: EditorialPlaceDto, @Tag credential: SessionCredential,
    ): Response<EditorialReadinessDto>

    /** Records explicit approval of the given revision. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/approve_editorial_draft")
    suspend fun approve(
        @Body request: EditorialRevisionDto, @Tag credential: SessionCredential,
    ): Response<EditorialDraftDto>

    /** Publishes the approved revision. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/publish_editorial_draft")
    suspend fun publish(
        @Body request: EditorialRevisionDto, @Tag credential: SessionCredential,
    ): Response<EditorialDraftDto>

    /** Withdraws the public playlist with a revision precondition. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/unpublish_editorial_playlist")
    suspend fun unpublish(
        @Body request: EditorialRevisionDto, @Tag credential: SessionCredential,
    ): Response<EditorialDraftDto>
}
