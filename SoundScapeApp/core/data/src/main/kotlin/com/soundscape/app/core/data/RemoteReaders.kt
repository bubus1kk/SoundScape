@file:Suppress("MagicNumber")

package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.GenerationResultIssue
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.GeoBounds
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.MusicSearch
import com.soundscape.app.core.domain.model.SessionFailure
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.repository.TrackSearcher
import com.soundscape.app.core.domain.repository.VisiblePlacesReader
import com.soundscape.app.core.network.VisiblePlacesRequestDto
import com.soundscape.app.core.network.PlaceSummaryDto
import com.soundscape.app.core.network.SearchTracksRequestDto
import com.soundscape.app.core.network.TrackViewDto
import com.soundscape.app.core.network.PlacesApi
import com.soundscape.app.core.network.TracksApi
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.ConnectivityChecker
import dagger.Lazy
import java.io.EOFException
import java.io.IOException
import java.time.DateTimeException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.io.InterruptedIOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import retrofit2.Response
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private fun parseUuid(value: String): UUID = UUID.fromString(value).also {
    require(it.toString().equals(value, ignoreCase = true))
}

fun PlaceSummaryDto.toDomain(): MapPlace {
    val point = GeoPoint.create(latitude, longitude)
    require(point is DomainResult.Success)
    require(title.isNotBlank())
    return MapPlace(parseUuid(id), MapPlaceKind.valueOf(kind), title, point.value,
        description, playlistId?.let(::parseUuid), coverPath, isEditorialCity, discoveryTrackIds?.map(::parseUuid))
}
fun TrackViewDto.toDomain(): Track {
    val track = Track(parseUuid(id), title, artist, durationMs.milliseconds,
        TrackAvailability.valueOf(availability))
    require(track.validate() is DomainResult.Success)
    return track
}

private val unavailableSourceCodes = setOf("PROVIDER_UNAVAILABLE", "TRACK_UNAVAILABLE", "PROVIDER_RESPONSE_INVALID")
private val requestValidationCodes = setOf("VALIDATION_ERROR", "INVALID_PLACE", "INVALID_JOURNEY", "otp_expired")
private val revokedSessionCodes = setOf("session_not_found", "refresh_token_not_found", "refresh_token_already_used")

class NetworkErrorMapper @Inject constructor(private val json: Json) {
    @Suppress("ReturnCount")
    private fun retryAfter(value: String?): kotlin.time.Duration? {
        if (value == null) return null
        value.toLongOrNull()?.let { return it.takeIf { seconds -> seconds in 0..86400 }?.seconds }
        return runCatching {
            val date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            ((date.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0) / 1000)
                .takeIf { it <= 86400 }?.seconds
        }.getOrNull()
    }
    fun http(status: Int, body: String?, retry: String?): DomainError {
        val error = errorBody(body)
        val code = errorCode(error)
        val message = (error?.get("message") as? JsonPrimitive)?.contentOrNull
        return when {
            status == 400 && code == "email_not_confirmed" -> DomainError.EmailNotConfirmed
            code == "otp_expired" -> DomainError.Validation("proof", "invalid_code")
            code == "INVALID_API_KEY" -> DomainError.Server
            code == "session_expired" -> DomainError.SessionUnavailable(SessionFailure.EXPIRED)
            code in revokedSessionCodes -> DomainError.SessionUnavailable(SessionFailure.REVOKED)
            code == "AI_INVALID_RESULT" -> DomainError.InvalidGeneration(GenerationResultIssue.SERVER_REJECTED)
            code == "NO_CANDIDATES" -> DomainError.NoCandidates
            code == "NO_VERIFIED_INSTRUMENTALS" -> DomainError.Validation("prompt", "no_verified_instrumentals")
            code in unavailableSourceCodes -> DomainError.SourceUnavailable(retryAfter(retry))
            status >= 500 -> DomainError.Server
            status == 429 -> DomainError.RateLimited(retryAfter(retry))
            else -> clientError(status, code, message)
        }
    }
    internal fun requestId(header: String?, body: String?): String? {
        val id = header ?: (errorBody(body)?.get("requestId") as? JsonPrimitive)?.contentOrNull
        return id?.let { runCatching { it.toUuid().toString() }.getOrNull() }
    }

    private fun errorBody(body: String?): JsonObject? {
        val root = runCatching { json.parseToJsonElement(body.orEmpty()).jsonObject }.getOrNull()
        return root?.get("error") as? JsonObject ?: root
    }

    private fun errorCode(error: JsonObject?): String? =
        ((error?.get("error_code") ?: error?.get("code")) as? JsonPrimitive)?.contentOrNull

    private fun clientError(status: Int, code: String?, message: String?): DomainError = when (status) {
        401 -> sessionError(code, message)
        403 -> DomainError.Forbidden
        404 -> DomainError.NotFound
        409 -> when (if (code == "PT409") message else code) {
            "OBJECT_ALREADY_EXISTS", "USERNAME_TAKEN" -> DomainError.AlreadyExists
            "VERSION_CONFLICT", "EDITORIAL_REVISION_CONFLICT" -> DomainError.VersionConflict
            "IDEMPOTENCY_KEY_REUSED" -> DomainError.IdempotencyConflict()
            else -> if (code == "23505") DomainError.AlreadyExists else DomainError.Unexpected
        }
        400, 422 -> validationError(code, message)
        else -> DomainError.Unexpected
    }
    private fun sessionError(code: String?, message: String?): DomainError =
        if (code == "invalid_credentials") DomainError.InvalidCredentials
        else if (code in setOf("AUTH_REQUIRED", "INVALID_JWT", "PGRST301", "PGRST303") ||
            code == "PT401" && message == "AUTH_REQUIRED") DomainError.Unauthenticated
        else DomainError.Unexpected
    private fun validationError(code: String?, message: String?): DomainError =
        if (code == "PT422" && message == "INVALID_PIN_REFERENCE") DomainError.Validation("pin", "inaccessible")
        else if (code == "PT422" && message == "INVALID_MEDIA_PATH") DomainError.Validation("photo", "unavailable")
        else if (code == "NO_CANDIDATES") DomainError.NoCandidates
        else if (code == "invalid_credentials") DomainError.InvalidCredentials
        else if (code == "weak_password") DomainError.Validation("password", "weak_password")
        else if (code == "same_password") DomainError.Validation("password", "same_password")
        else if (code == "email_address_invalid") DomainError.Validation("email", "invalid_email")
        else if (code in requestValidationCodes || code == "PT422" && message != null)
            DomainError.Validation("request", "invalid_request")
        else DomainError.Unexpected

}
class RemoteCall @Inject constructor(
    private val config: NetworkConfig, private val connectivity: ConnectivityChecker,
    private val errors: NetworkErrorMapper,
) {
    suspend fun <T : Any, R> execute(request: suspend () -> Response<T>, map: (T) -> R): DomainResult<R> =
        execute(request, { null }, map)

    suspend fun executeEmpty(request: suspend () -> Response<Void>): DomainResult<Unit> =
        executeResponse(request) { Unit }

    suspend fun <T : Any, R> executeStatus(
        request: suspend () -> Response<T>, map: (Int, T) -> R,
    ): DomainResult<R> = executeResponse(request) { map(it.code(), requireNotNull(it.body())) }

    suspend fun <T : Any, R> execute(
        request: suspend () -> Response<T>,
        classify: (Int) -> DomainError?,
        map: (T) -> R,
    ): DomainResult<R> = executeResponse(request, classify) { map(requireNotNull(it.body())) }

    @Suppress("ReturnCount")
    private suspend fun <T : Any, R> executeResponse(
        request: suspend () -> Response<T>,
        classify: (Int) -> DomainError? = { null },
        map: (Response<T>) -> R,
    ): DomainResult<R> {
        if (!config.ready) return DomainResult.Failure(DomainError.Unexpected)
        if (connectivity.isOffline()) return DomainResult.Failure(DomainError.Network)
        return try {
            val response = request()
            if (response.isSuccessful) {
                DomainResult.Success(map(response))
            } else {
                val body = response.errorBody()?.use {
                    val size = minOf(it.contentLength().takeIf { n -> n >= 0 } ?: 16384L, 16384L)
                    it.source().request(size)
                    it.source().buffer.clone().readUtf8(minOf(size, it.source().buffer.size))
                }
                val error = classify(response.code())
                    ?: errors.http(response.code(), body, response.headers()["Retry-After"])
                DomainResult.Failure(error, errors.requestId(response.headers()["x-request-id"], body))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: SerializationException) {
            DomainResult.Failure(DomainError.Unexpected)
        } catch (_: EOFException) {
            DomainResult.Failure(DomainError.Unexpected)
        } catch (_: InterruptedIOException) {
            DomainResult.Failure(DomainError.Timeout)
        } catch (_: IOException) {
            DomainResult.Failure(DomainError.Network)
        } catch (_: DateTimeException) {
            DomainResult.Failure(DomainError.Unexpected)
        } catch (_: IllegalArgumentException) {
            DomainResult.Failure(DomainError.Unexpected)
        }
    }
}
class RemoteVisiblePlacesReader @Inject constructor(
    private val api: Lazy<PlacesApi>, private val call: RemoteCall,
) : VisiblePlacesReader {
    override suspend fun getVisible(bounds: GeoBounds, page: PageRequest): DomainResult<Page<MapPlace>> {
        if (page.limit !in 1..100 || page.offset < 0)
            return DomainResult.Failure(DomainError.Validation("page", "outside_range"))
        return call.execute({ api.get().visible(VisiblePlacesRequestDto(
            bounds.southWest.latitude, bounds.southWest.longitude,
            bounds.northEast.latitude, bounds.northEast.longitude, page.limit, page.offset)) }) {
            require(it.limit == page.limit && it.offset == page.offset)
            Page(it.items.map { item -> item.toDomain() }, it.hasMore)
        }
    }
}
class RemoteTrackSearcher @Inject constructor(
    private val api: Lazy<TracksApi>, private val call: RemoteCall,
) : TrackSearcher {
    @Suppress("ReturnCount")
    override suspend fun search(parameters: MusicSearch): DomainResult<Page<Track>> {
        if (parameters.page.offset !in 0..1000 || parameters.page.limit !in 1..50)
            return DomainResult.Failure(DomainError.Validation("page", "outside_range"))
        if (parameters.query.isBlank() || parameters.query.length > 200)
            return DomainResult.Failure(DomainError.Validation("query", "length_1_to_200"))
        for ((field, ids) in listOf("genreIds" to parameters.genreIds, "moodIds" to parameters.moodIds)) {
            if (ids.size > 20 || ids.any { it !in 1..32767 } || ids.distinct().size != ids.size)
                return DomainResult.Failure(DomainError.Validation(field, "invalid_ids"))
        }
        return call.execute({ api.get().search(SearchTracksRequestDto(parameters.query,
            parameters.onlyInApp, parameters.page.limit, parameters.page.offset,
            parameters.genreIds, parameters.moodIds)) }) {
            require(it.limit == parameters.page.limit && it.offset == parameters.page.offset)
            Page(it.items.map { item -> item.toDomain() }, it.hasMore)
        }
    }
}
