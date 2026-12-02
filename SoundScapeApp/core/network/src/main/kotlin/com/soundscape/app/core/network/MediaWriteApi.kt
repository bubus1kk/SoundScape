package com.soundscape.app.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Tag
import retrofit2.http.Streaming

/** Storage's acknowledgement for a newly uploaded object. */
@Serializable
data class StorageUploadDto(@SerialName("Key") val key: String)

/** Editorial cover upload response. */
@Serializable
data class EditorialCoverDto(val coverPath: String)

/** User cleanup only. Maintenance invocation is private to the server. */
@Serializable
class CleanupMediaDto(val action: MediaCleanupAction)

/** Supported end-user cleanup mode. */
@Serializable
enum class MediaCleanupAction { CLEANUP }

/** Count of processed objects from this cleanup run. */
@Serializable
data class MediaCleanupDto(val processed: Int)

/** Authenticated binary media operations against the private SoundScape bucket. */
interface MediaWriteApi {
    /** Reads an owner's exact object to verify an uncertain immutable upload. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @Streaming
    @GET("storage/v1/object/authenticated/soundscape-media/users/{owner}/{filename}")
    suspend fun readOwned(
        @Path("owner") owner: String, @Path("filename") filename: String, @Tag credential: SessionCredential,
    ): Response<ResponseBody>

    /** Uploads an immutable image using a new name in the caller's namespace. */
    @Headers("X-Soundscape-Auth: Authenticated", "x-upsert: false")
    @POST("storage/v1/object/soundscape-media/users/{owner}/{filename}")
    suspend fun upload(
        @Path("owner") owner: String,
        @Path("filename") filename: String,
        @Body image: RequestBody,
        @Tag credential: SessionCredential,
    ): Response<StorageUploadDto>

    /** Removes an unattached caller-owned upload under Storage policy. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @DELETE("storage/v1/object/soundscape-media/users/{owner}/{filename}")
    suspend fun deleteUnattached(
        @Path("owner") owner: String, @Path("filename") filename: String, @Tag credential: SessionCredential,
    ): Response<Void>

    /** Queues processing of detached images for the authenticated caller. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("functions/v1/v1-media")
    suspend fun cleanup(@Body request: CleanupMediaDto, @Tag credential: SessionCredential): Response<MediaCleanupDto>

    /** Uploads a cover with server-validated editorial entitlement. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("functions/v1/v1-editorial-cover")
    suspend fun editorialCover(
        @Body image: RequestBody, @Tag credential: SessionCredential,
    ): Response<EditorialCoverDto>
}
