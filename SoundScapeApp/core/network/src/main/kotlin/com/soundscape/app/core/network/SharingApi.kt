package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Tag

/** Inputs to create or revoke a link. */
@Serializable
data class ManageShareDto(
    val action: String,
    val objectType: String? = null,
    val objectId: String? = null,
    val expiresAt: String? = null,
    val shareId: String? = null,
)

/** Link issuance data. Its route and credential should remain in memory. */
@Serializable
class CreatedShareDto(
    val shareId: String,
    val objectType: String,
    val objectId: String,
    val routePath: String,
    val token: String,
    val expiresAt: String? = null,
)

/** Confirmation of revocation. */
@Serializable
data class RevokedShareDto(val revoked: Boolean)

/** File-free JSON share resolution. The token is only serialized in the request body. */
@Serializable
class OpenShareDto(val objectType: String? = null, val objectId: String? = null, val token: String? = null)

/** An authorized share projection returned by the JSON resolver. */
@Serializable
class OpenedShareDto(val objectType: String, val id: String, val title: String, val payload: JsonObject)

/** Share endpoints used by the Android app. */
interface ShareApi {
    /** Requests a new link. */
    @Headers("X-Soundscape-Auth: Authenticated", "Cache-Control: no-store")
    @POST("functions/v1/v1-manage-share")
    suspend fun create(@Body request: ManageShareDto, @Tag credential: SessionCredential): Response<CreatedShareDto>

    /** Revokes an issued link. */
    @Headers("X-Soundscape-Auth: Authenticated", "Cache-Control: no-store")
    @POST("functions/v1/v1-manage-share")
    suspend fun revoke(@Body request: ManageShareDto, @Tag credential: SessionCredential): Response<RevokedShareDto>

    /** Resolves a public target or a transient link proof. */
    @Headers("X-Soundscape-Auth: OptionalUser", "Cache-Control: no-store")
    @POST("functions/v1/v1-open-share")
    suspend fun open(@Body request: OpenShareDto, @Tag credential: SessionCredential): Response<OpenedShareDto>
}

/** A missing active value selects read mode. */
@Serializable
data class SocialStateRequestDto(val kind: String, val targetId: String, val active: Boolean? = null)

/** Interaction state and the authoritative count for likes. */
@Serializable
data class SocialStateDto(val active: Boolean, val count: Long?)

/** A single kind of private collection, paginated by the server. */
@Serializable
data class CollectionRequestDto(val kind: String, val limit: Int, val offset: Int)

/** Public profile collection independent of the viewer's private library. */
@Serializable
data class PublicCollectionRequestDto(val profileId: String, val kind: String, val limit: Int, val offset: Int)

/** Link to a public object's summary in a profile. */
@Serializable
data class PublicCollectionItemDto(val id: String, val title: String, val kind: String)

/** Stable identity and replay key for copying a public playlist. */
@Serializable
data class CopyPlaylistDto(val sourcePlaylistId: String, val playlistId: String, val idempotencyKey: String)

/** Personal collections and public social state. */
interface SocialApi {
    /** Reads or sets a particular interaction. */
    @Headers("X-Soundscape-Auth: OptionalUser")
    @POST("rest/v1/rpc/social_state")
    suspend fun state(
        @Body request: SocialStateRequestDto, @Tag credential: SessionCredential,
    ): Response<SocialStateDto>

    /** Lists the caller's favorited tracks. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/list_my_collection")
    suspend fun favorites(
        @Body request: CollectionRequestDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<TrackViewDto>>

    /** Lists saved public playlist references. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/list_my_collection")
    suspend fun savedPlaylists(
        @Body request: CollectionRequestDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<PlaylistSummaryDto>>

    /** Creates an independent private copy. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/copy_public_playlist")
    suspend fun copy(
        @Body request: CopyPlaylistDto, @Tag credential: SessionCredential,
    ): Response<PlaylistDetailDto>

    /** Lists public content of the requested type on a profile. */
    @Headers("X-Soundscape-Auth: Public")
    @POST("rest/v1/rpc/list_public_profile_items")
    suspend fun publicCollection(
        @Body request: PublicCollectionRequestDto,
    ): Response<OffsetPageDto<PublicCollectionItemDto>>
}
