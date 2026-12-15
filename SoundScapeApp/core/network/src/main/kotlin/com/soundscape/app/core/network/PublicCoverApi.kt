package com.soundscape.app.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Response
import retrofit2.SkipCallbackExecutor
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Streaming

@Serializable
data class PublishedCoverDto(
    val id: String,
    @SerialName("cover_path") val path: String? = null,
    @SerialName("is_editorial") val editorial: Boolean,
    val visibility: String,
    @SerialName("published_at") val published: String? = null,
)

/** Anonymous RLS reads only. Even a signed-in editor cannot populate this cache with a draft. */
interface PublicCoverApi {
    @Headers("X-Soundscape-Auth: Public", "Cache-Control: no-store")
    @GET("rest/v1/playlists?select=id,cover_path,is_editorial,visibility,published_at" +
        "&is_editorial=eq.true&visibility=eq.PUBLIC&published_at=not.is.null&limit=1")
    suspend fun playlist(@Query("id") filter: String): Response<List<PublishedCoverDto>>

    @SkipCallbackExecutor
    @Streaming
    @Headers("X-Soundscape-Auth: Public", "Cache-Control: no-store")
    @POST("functions/v1/v1-media")
    fun image(@Body request: MediaRequestDto): Call<ResponseBody>
}
