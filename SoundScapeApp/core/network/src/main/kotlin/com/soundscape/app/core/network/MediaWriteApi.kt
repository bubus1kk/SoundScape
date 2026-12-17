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

@Serializable
data class StorageUploadDto(@SerialName("Key") val key: String)

@Serializable
data class EditorialCoverDto(val coverPath: String)

@Serializable
class CleanupMediaDto(val action: MediaCleanupAction)

@Serializable
enum class MediaCleanupAction { CLEANUP }

@Serializable
data class MediaCleanupDto(val processed: Int)

interface MediaWriteApi {
    @Headers("X-Soundscape-Auth: Authenticated")
    @Streaming
    @GET("storage/v1/object/authenticated/soundscape-media/users/{owner}/{filename}")
    suspend fun readOwned(
        @Path("owner") owner: String, @Path("filename") filename: String, @Tag credential: SessionCredential,
    ): Response<ResponseBody>

    @Headers("X-Soundscape-Auth: Authenticated", "x-upsert: false")
    @POST("storage/v1/object/soundscape-media/users/{owner}/{filename}")
    suspend fun upload(
        @Path("owner") owner: String,
        @Path("filename") filename: String,
        @Body image: RequestBody,
        @Tag credential: SessionCredential,
    ): Response<StorageUploadDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @DELETE("storage/v1/object/soundscape-media/users/{owner}/{filename}")
    suspend fun deleteUnattached(
        @Path("owner") owner: String, @Path("filename") filename: String, @Tag credential: SessionCredential,
    ): Response<Void>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("functions/v1/v1-media")
    suspend fun cleanup(@Body request: CleanupMediaDto, @Tag credential: SessionCredential): Response<MediaCleanupDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("functions/v1/v1-editorial-cover")
    suspend fun editorialCover(
        @Body image: RequestBody, @Tag credential: SessionCredential,
    ): Response<EditorialCoverDto>
}
