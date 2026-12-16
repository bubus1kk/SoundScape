package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Tag

@Serializable
data class ResolveTrackRequestDto(
    val trackId: String,
    val download: Boolean = false,
)

@Serializable
@Suppress("LongParameterList")
data class ResolvedSourceDto(
    val trackId: String,
    val availability: String,
    val provider: String,
    val cacheAllowed: Boolean,
    val downloadAllowed: Boolean,
    val streamUrl: String? = null,
    val streamExpiresAt: String? = null,
    val externalUrl: String? = null,
    val downloadUrl: String? = null,
    val downloadExpiresAt: String? = null,
    val cacheVariant: String? = null,
)

interface ResolveTrackApi {
    @Headers("X-Soundscape-Auth: OptionalUser")
    @POST("functions/v1/v1-resolve-track")
    suspend fun resolve(
        @Body request: ResolveTrackRequestDto,
        @Tag credential: SessionCredential? = null,
    ): Response<ResolvedSourceDto>
}
