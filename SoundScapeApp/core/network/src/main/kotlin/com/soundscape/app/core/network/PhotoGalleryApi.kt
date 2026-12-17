package com.soundscape.app.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Query
import retrofit2.http.Tag

@Serializable
data class PhotoGalleryDto(val id: String, val photos: List<PhotoMetadataDto>)

@Serializable
data class PhotoMetadataDto(val id: String, val position: Int)

interface PhotoGalleryApi {
    @Headers("X-Soundscape-Auth: OptionalUser", "Cache-Control: no-store")
    @GET("rest/v1/music_pins?select=id,photos:pin_photos(id,position)")
    suspend fun pin(@Query("id") filter: String, @Tag credential: SessionCredential): Response<List<PhotoGalleryDto>>

    @Headers("X-Soundscape-Auth: OptionalUser", "Cache-Control: no-store")
    @GET("rest/v1/travel_events?select=id,photos:event_photos(id,position)")
    suspend fun event(@Query("id") filter: String, @Tag credential: SessionCredential): Response<List<PhotoGalleryDto>>
}
