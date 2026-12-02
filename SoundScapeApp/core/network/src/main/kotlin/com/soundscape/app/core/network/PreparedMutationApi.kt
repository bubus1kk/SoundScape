package com.soundscape.app.core.network

import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Tag
import retrofit2.http.Url

/** Allows an immutable JSON request to be replayed without reserializing domain input. */
interface PreparedMutationApi {
    /** Sends the prepared request to a client-selected content RPC using the owner credential. */
    @Headers("X-Soundscape-Auth: Authenticated")
    @POST
    suspend fun send(
        @Url path: String,
        @Body payload: JsonObject,
        @Tag credential: SessionCredential,
    ): Response<JsonObject>
}
