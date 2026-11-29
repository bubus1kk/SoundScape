package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Tag

@Serializable
data class GetPlaylistRequestDto(
    val playlistId: String,
)

@Serializable
data class PlaylistItemDto(
    val position: Int,
    val track: TrackViewDto,
)

@Serializable
@Suppress("LongParameterList")
data class PlaylistDetailDto(
    val id: String,
    val ownerId: String,
    val title: String,
    val visibility: String,
    val revision: Long,
    val items: List<PlaylistItemDto>,
    val description: String? = null,
    val placeId: String? = null,
    val coverPath: String? = null,
    val genreIds: List<Int> = emptyList(),
    val tagIds: List<Int> = emptyList(),
    val isEditorial: Boolean = false,
)

/** A playlist listing row without track occurrences. */
@Serializable
data class PlaylistSummaryDto(
    val id: String,
    val ownerId: String,
    val title: String,
    val visibility: String,
    val revision: Long,
    val isEditorial: Boolean,
    val description: String? = null,
    val coverPath: String? = null,
    val placeId: String? = null,
    val genreIds: List<Int> = emptyList(),
    val tagIds: List<Int> = emptyList(),
)

/** A snapshot of the playlist library. */
interface PlaylistLibraryApi {
    /** Returns a page in the requested scope. */
    @Headers("X-Soundscape-Auth: OptionalUser")
    @POST("rest/v1/rpc/list_playlists")
    suspend fun list(
        @Body request: ScopedOffsetDto, @Tag credential: SessionCredential,
    ): Response<OffsetPageDto<PlaylistSummaryDto>>

    /** Deletes a playlist subject to its expected revision. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST("rest/v1/rpc/delete_playlist")
    suspend fun delete(
        @Body request: DeleteContentDto, @Tag credential: SessionCredential,
    ): Response<ContentActionDto>
}

interface PlaylistsApi {
    @Headers("X-Soundscape-Auth: OptionalUser")
    @POST("rest/v1/rpc/get_playlist")
    suspend fun get(
        @Body request: GetPlaylistRequestDto,
        @Tag credential: SessionCredential? = null,
    ): Response<PlaylistDetailDto>
}
