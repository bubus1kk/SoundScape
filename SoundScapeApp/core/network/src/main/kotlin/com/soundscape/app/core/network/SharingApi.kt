package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Tag

@Serializable
data class ManageShareDto(
    val action: String,
    val objectType: String? = null,
    val objectId: String? = null,
    val expiresAt: String? = null,
    val shareId: String? = null,
)

@Serializable
class CreatedShareDto(
    val shareId: String,
    val objectType: String,
    val objectId: String,
    val routePath: String,
    val token: String,
    val expiresAt: String? = null,
)

@Serializable
data class RevokedShareDto(val revoked: Boolean)

@Serializable
class OpenShareDto(val objectType: String? = null, val objectId: String? = null, val token: String? = null)

@Serializable
class OpenedShareDto(val objectType: String, val id: String, val title: String, val payload: JsonObject)

interface ShareApi {
    @Headers("X-Soundscape-Auth: Authenticated", "Cache-Control: no-store")
    @POST("functions/v1/v1-manage-share")
    suspend fun create(@Body request: ManageShareDto, @Tag credential: SessionCredential): Response<CreatedShareDto>

    @Headers("X-Soundscape-Auth: Authenticated", "Cache-Control: no-store")
    @POST("functions/v1/v1-manage-share")
    suspend fun revoke(@Body request: ManageShareDto, @Tag credential: SessionCredential): Response<RevokedShareDto>

    @Headers("X-Soundscape-Auth: OptionalUser", "Cache-Control: no-store")
    @POST("functions/v1/v1-open-share")
    suspend fun open(@Body request: OpenShareDto, @Tag credential: SessionCredential): Response<OpenedShareDto>
}

@Serializable
data class SocialStateRequestDto(val kind: String, val targetId: String, val active: Boolean? = null)

@Serializable
data class SocialStateDto(val active: Boolean, val count: Long?)

@Serializable
data class CollectionRequestDto(val kind: String, val limit: Int, val offset: Int)

@Serializable
data class PublicCollectionRequestDto(val profileId: String, val kind: String, val limit: Int, val offset: Int)

@Serializable
data class PublicCollectionItemDto(val id: String, val title: String, val kind: String)

@Serializable
data class CopyPlaylistDto(val sourcePlaylistId: String, val playlistId: String, val idempotencyKey: String)

interface SocialApi {
    @Headers("X-Soundscape-Auth: OptionalUser")
    @POST("rest/v1/rpc/social_state")
    suspend fun state(
        @Body request: SocialStateRequestDto, @Tag credential: SessionCredential,
    ): Response<SocialStateDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/list_my_collection")
    suspend fun favorites(
        @Body request: CollectionRequestDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<TrackViewDto>>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/list_my_collection")
    suspend fun savedPlaylists(
        @Body request: CollectionRequestDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<PlaylistSummaryDto>>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/copy_public_playlist")
    suspend fun copy(
        @Body request: CopyPlaylistDto, @Tag credential: SessionCredential,
    ): Response<PlaylistDetailDto>

    @Headers("X-Soundscape-Auth: Public")
    @POST("rest/v1/rpc/list_public_profile_items")
    suspend fun publicCollection(
        @Body request: PublicCollectionRequestDto,
    ): Response<OffsetPageDto<PublicCollectionItemDto>>
}
