package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Query
import retrofit2.http.Tag

/** Parent and its visible photo rows, with the same alias for both relations. */
@Serializable
data class PhotoGalleryDto(val id: String, val photos: List<PhotoMetadataDto>)

/** Stable photo identity and its position within the parent. */
@Serializable
data class PhotoMetadataDto(val id: String, val position: Int)

/** RLS-backed projections for owners and public readers. */
interface PhotoGalleryApi {
    /** Reads a pin and its embedded photo metadata in one request. */
    @Headers("X-Soundscape-Auth: OptionalUser", "Cache-Control: no-store")
    @GET("rest/v1/music_pins?select=id,photos:pin_photos(id,position)")
    suspend fun pin(@Query("id") filter: String, @Tag credential: SessionCredential): Response<List<PhotoGalleryDto>>

    /** Reads an event and its embedded photo metadata in one request. */
    @Headers("X-Soundscape-Auth: OptionalUser", "Cache-Control: no-store")
    @GET("rest/v1/travel_events?select=id,photos:event_photos(id,position)")
    suspend fun event(@Query("id") filter: String, @Tag credential: SessionCredential): Response<List<PhotoGalleryDto>>
}
