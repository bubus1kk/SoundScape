package com.soundscape.app.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Query
import retrofit2.http.Tag

/** Explicit request identity captured by the repository. */
class SessionCredential(val token: String) {
    companion object {
        /** Prevents a guest request from acquiring an account signed in after it started. */
        val Guest = SessionCredential("")
    }
}

@Serializable
class PasswordGrant(val email: String, val password: String)

@Serializable
class RefreshGrant(@SerialName("refresh_token") val refreshToken: String)

@Serializable
class AuthTokens(
    @SerialName("access_token") val access: String,
    @SerialName("refresh_token") val refresh: String,
    @SerialName("expires_in") val expiresIn: Long,
    val user: AuthUser,
)

@Serializable
class AuthUser(val id: String, val email: String? = null)

/** Sends a new signup email. */
@Serializable
class ResendSignup(val email: String, val type: String)

/** Email used to request a recovery challenge. */
@Serializable
class RecoveryEmail(val email: String)

/** Exactly one verification proof: email with code, or the hash from the email link. */
@Serializable
class VerificationGrant(
    val type: String,
    val email: String? = null,
    val token: String? = null,
    @SerialName("token_hash") val tokenHash: String? = null,
)

/** New password sent with the authenticated recovery session. */
@Serializable
class PasswordChange(val password: String)

/** Account deletion requires explicit confirmation. */
@Serializable
class DeleteAccountRequest(val confirm: Boolean)

/** Server-confirmed state of the deletion job. */
@Serializable
class DeleteAccountDto(val status: String)

/** Supabase email authentication and the user-initiated deletion endpoint. */
interface SessionApi {
    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/token?grant_type=password")
    suspend fun signIn(@Body credentials: PasswordGrant): Response<AuthTokens>

    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/token?grant_type=refresh_token")
    suspend fun refresh(@Body grant: RefreshGrant): Response<AuthTokens>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("auth/v1/logout?scope=local")
    suspend fun logout(@Tag credential: SessionCredential): Response<Void>

    /** Creates an email account, optionally returning a session if confirmation is disabled. */
    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/signup")
    suspend fun register(@Body credentials: PasswordGrant): Response<JsonObject>

    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/resend")
    suspend fun resend(@Body request: ResendSignup): Response<Void>

    /** Requests a recovery email. */
    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/recover")
    suspend fun recover(@Body request: RecoveryEmail): Response<Void>

    /** Exchanges a signup or recovery proof for a session. */
    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/verify")
    suspend fun verify(@Body grant: VerificationGrant): Response<AuthTokens>

    /** Reads the user identified by an access token. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @GET("auth/v1/user")
    suspend fun user(@Tag credential: SessionCredential): Response<AuthUser>

    /** Sets a password with the current credential. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @PUT("auth/v1/user")
    suspend fun changePassword(
        @Body request: PasswordChange, @Tag credential: SessionCredential,
    ): Response<AuthUser>

    /** Starts account deletion and returns the server's progress. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("functions/v1/v1-delete-account")
    suspend fun deleteAccount(
        @Body request: DeleteAccountRequest, @Tag credential: SessionCredential,
    ): Response<DeleteAccountDto>
}

@Serializable
data class ProfileDto(val id: String, val username: String, val hasAvatar: Boolean = false)

@Serializable
data class ProfileTrackCountDto(val count: Int)

@Serializable
data class ProfileMaterialDto(
    val id: String,
    @SerialName("owner_id") val ownerId: String,
    val title: String,
    val description: String? = null,
    val visibility: String,
    @SerialName("playlist_tracks") val playlistTracks: List<ProfileTrackCountDto> = emptyList(),
    @SerialName("pin_tracks") val pinTracks: List<ProfileTrackCountDto> = emptyList(),
)

/** Authenticated profile and role as returned by the account RPC. */
@Serializable
class OwnProfileDto(val id: String, val username: String, val role: String, val avatarPath: String?)

/** Stable ID sent to the public profile RPC. */
@Serializable
data class ProfileLookupDto(val profileId: String)

/** Public profile without private columns. */
@Serializable
data class PublicProfileDto(val id: String, val username: String, val hasAvatar: Boolean)

/** Profile reads and edits scoped by the backend. */
interface ProfileApi {
    /** Reads the caller's profile and role. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/get_my_profile")
    suspend fun own(@Body request: JsonObject, @Tag credential: SessionCredential): Response<OwnProfileDto>

    /** Sends only fields the user intended to update. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/update_my_profile")
    suspend fun update(
        @Body profile: JsonObject, @Tag credential: SessionCredential,
    ): Response<OwnProfileDto>

    /** Looks up the public projection of a profile. */
    @Headers("X-Soundscape-Auth: Public")
    @POST("rest/v1/rpc/get_public_profile")
    suspend fun publicProfile(@Body request: ProfileLookupDto): Response<PublicProfileDto>

    @Headers("X-Soundscape-Auth: Public")
    @GET("rest/v1/playlists?select=id,owner_id,title,description,visibility,playlist_tracks(count)" +
        "&visibility=eq.PUBLIC&order=id")
    suspend fun playlists(
        @Query("owner_id") owner: String, @Query("offset") offset: Int, @Query("limit") limit: Int,
        @Query("id") id: String? = null,
    ): Response<List<ProfileMaterialDto>>

    @Headers("X-Soundscape-Auth: Public")
    @GET("rest/v1/music_pins?select=id,owner_id,title,description,visibility,pin_tracks(count)" +
        "&visibility=eq.PUBLIC&order=id")
    suspend fun pins(
        @Query("owner_id") owner: String, @Query("offset") offset: Int, @Query("limit") limit: Int,
        @Query("id") id: String? = null,
    ): Response<List<ProfileMaterialDto>>
}
