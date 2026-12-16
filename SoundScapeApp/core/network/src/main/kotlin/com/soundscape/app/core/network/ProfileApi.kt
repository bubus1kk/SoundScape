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

class SessionCredential(val token: String) {
    companion object {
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

@Serializable
class ResendSignup(val email: String, val type: String)

@Serializable
class RecoveryEmail(val email: String)

@Serializable
class VerificationGrant(
    val type: String,
    val email: String? = null,
    val token: String? = null,
    @SerialName("token_hash") val tokenHash: String? = null,
)

@Serializable
class PasswordChange(val password: String)

@Serializable
class DeleteAccountRequest(val confirm: Boolean)

@Serializable
class DeleteAccountDto(val status: String)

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

    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/signup")
    suspend fun register(@Body credentials: PasswordGrant): Response<JsonObject>

    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/resend")
    suspend fun resend(@Body request: ResendSignup): Response<Void>

    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/recover")
    suspend fun recover(@Body request: RecoveryEmail): Response<Void>

    @Headers("X-Soundscape-Auth: Public")
    @POST("auth/v1/verify")
    suspend fun verify(@Body grant: VerificationGrant): Response<AuthTokens>

    @Headers("X-Soundscape-Auth: Authenticated")
    @GET("auth/v1/user")
    suspend fun user(@Tag credential: SessionCredential): Response<AuthUser>

    @Headers("X-Soundscape-Auth: Authenticated")
    @PUT("auth/v1/user")
    suspend fun changePassword(
        @Body request: PasswordChange, @Tag credential: SessionCredential,
    ): Response<AuthUser>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("functions/v1/v1-delete-account")
    suspend fun deleteAccount(
        @Body request: DeleteAccountRequest, @Tag credential: SessionCredential,
    ): Response<DeleteAccountDto>
}

@Serializable
data class ProfileDto(
    val id: String,
    val username: String,
    val hasAvatar: Boolean = false,
    val bio: String? = null,
    val avatarVersion: String? = null,
)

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

@Serializable
class OwnProfileDto(
    val id: String,
    val username: String,
    val role: String,
    val avatarPath: String?,
    val bio: String? = null,
    val avatarVersion: String? = null,
)

@Serializable
data class ProfileLookupDto(val profileId: String)

@Serializable
data class PublicProfileDto(
    val id: String,
    val username: String,
    val hasAvatar: Boolean,
    val bio: String? = null,
    val avatarVersion: String? = null,
)

interface ProfileApi {
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/get_my_profile")
    suspend fun own(@Body request: JsonObject, @Tag credential: SessionCredential): Response<OwnProfileDto>

    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/update_my_profile")
    suspend fun update(
        @Body profile: JsonObject, @Tag credential: SessionCredential,
    ): Response<OwnProfileDto>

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
