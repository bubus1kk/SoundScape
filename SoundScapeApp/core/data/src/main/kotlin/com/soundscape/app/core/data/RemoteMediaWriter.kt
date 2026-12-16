package com.soundscape.app.core.data

import android.content.Context
import android.net.Uri
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.network.CleanupMediaDto
import com.soundscape.app.core.network.MediaCleanupAction
import com.soundscape.app.core.network.MediaWriteApi
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import okio.source

private const val IMAGE_CHUNK_BYTES = 8192L
internal const val MAX_UPLOAD_BYTES = 10L * 1024 * 1024
private const val MAX_CLEANUP_BATCH = 20
private val assetFilename = Regex("[a-zA-Z0-9_-]+[.](?:jpg|jpeg|png|webp)")

class RemoteMediaWriter internal constructor(
    private val api: Lazy<MediaWriteApi>,
    private val remote: RemoteCall,
    private val authorization: SessionAuthorization,
    private val state: SessionState,
    private val openImage: (MediaReference) -> InputStream?,
) {
    @Inject constructor(
        api: Lazy<MediaWriteApi>, remote: RemoteCall, authorization: SessionAuthorization, state: SessionState,
        @ApplicationContext context: Context,
    ) : this(api, remote, authorization, state, { reference ->
        val uri = Uri.parse(reference.value)
        if (uri.scheme == "content") context.contentResolver.openInputStream(uri) else null
    })

    suspend fun upload(reference: MediaReference, expectedOwner: UUID? = null): DomainResult<String> =
        state.withSession(expectedOwner) { session ->
            readImage(reference).flatMap { image ->
                val owner = session.tokens.id.toString()
                val filename = "${UUID.randomUUID()}.${image.extension}"
                val path = "users/$owner/$filename"
                authorization.request(session, retryAuth = true) { credential ->
                    remote.execute({ api.get().upload(owner, filename, image.body, credential) }) {
                        require(it.key == "soundscape-media/$path")
                        path
                    }
                }
            }
        }

    suspend fun uploadDraftPhoto(owner: UUID, attachment: UUID, bytes: ByteArray): DomainResult<String> {
        val image = bytes.takeIf { it.size.toLong() <= MAX_UPLOAD_BYTES }?.let(::imageType) ?: return invalidImage()
        val filename = "$attachment.${image.second}"
        val path = "users/$owner/$filename"
        return state.withSession(owner) { session ->
            authorization.request(session, retryAuth = true) { credential ->
                val result = remote.execute({
                    val body = bytes.toRequestBody(image.first.toMediaType())
                    api.get().upload(owner.toString(), filename, body, credential)
                }, classify = ::draftUploadError) { require(it.key == "soundscape-media/$path"); path }
                if (result is DomainResult.Failure && canConfirmUpload(result.error)) {
                    val verified = withContext(Dispatchers.IO) {
                        remote.execute({
                            api.get().readOwned(owner.toString(), filename, credential)
                        }) { body ->
                            require(matchesDraftPhoto(body, bytes))
                            path
                        }
                    }
                    if (verified is DomainResult.Success) verified else result
                } else result
            }
        }
    }

    suspend fun deleteUnattached(path: String): DomainResult<Unit> = state.withSession { session ->
        val owner = session.tokens.id.toString()
        val prefix = "users/$owner/"
        val filename = path.removePrefix(prefix)
        if (filename == path || !assetFilename.matches(filename)) {
            return@withSession DomainResult.Failure(DomainError.Validation("media", "invalid_owned_path"))
        }
        authorization.request(session, retryAuth = true) { credential ->
            remote.executeEmpty { api.get().deleteUnattached(owner, filename, credential) }
        }
    }

    suspend fun cleanup(expectedOwner: UUID? = null): DomainResult<Int> = state.withSession(expectedOwner) { session ->
        authorization.request(session, retryAuth = true) { credential ->
            remote.execute({ api.get().cleanup(CleanupMediaDto(MediaCleanupAction.CLEANUP), credential) }) {
                require(it.processed in 0..MAX_CLEANUP_BATCH)
                it.processed
            }
        }
    }

    suspend fun uploadEditorialCover(reference: MediaReference): DomainResult<String> = state.withSession { session ->
        readImage(reference).flatMap { image ->
            authorization.request(session, retryAuth = true) { credential ->
                remote.execute({ api.get().editorialCover(image.body, credential) }) {
                    require(it.coverPath.startsWith("editorial/covers/"))
                    require(assetFilename.matches(it.coverPath.removePrefix("editorial/covers/")))
                    it.coverPath
                }
            }
        }
    }

    private suspend fun readImage(
        reference: MediaReference,
    ): DomainResult<PreparedImage> = withContext(Dispatchers.IO) {
        try {
            openImage(reference)?.source()?.use { source ->
                val buffer = Buffer()
                while (buffer.size <= MAX_UPLOAD_BYTES) {
                    ensureActive()
                    if (source.read(buffer, minOf(IMAGE_CHUNK_BYTES, MAX_UPLOAD_BYTES + 1 - buffer.size)) == -1L) break
                }
                buffer.toPreparedImage()
            } ?: invalidImage()
        } catch (_: IOException) {
            invalidImage()
        } catch (_: IllegalArgumentException) {
            invalidImage()
        } catch (_: SecurityException) {
            invalidImage()
        }
    }
}

private fun Buffer.toPreparedImage(): DomainResult<PreparedImage> {
    if (size > MAX_UPLOAD_BYTES) return invalidImage()
    val bytes = readByteArray()
    return imageType(bytes)?.let { (mime, extension) ->
        DomainResult.Success(PreparedImage(bytes.toRequestBody(mime.toMediaType()), extension))
    } ?: invalidImage()
}

private class PreparedImage(val body: RequestBody, val extension: String)

private fun invalidImage() = DomainResult.Failure(DomainError.Validation("media", "invalid_image"))

internal fun draftUploadError(status: Int): DomainError? = when (status) {
    HttpURLConnection.HTTP_BAD_REQUEST, HttpURLConnection.HTTP_CONFLICT -> invalidImage().error
    else -> null
}

internal fun matchesDraftPhoto(body: okhttp3.ResponseBody, bytes: ByteArray): Boolean = body.use {
    val source = it.source()
    source.request(bytes.size.toLong()) && source.readByteArray(bytes.size.toLong()).contentEquals(bytes) &&
        source.exhausted()
}

private fun canConfirmUpload(error: DomainError): Boolean =
    error is DomainError.Validation || error == DomainError.AlreadyExists || error is DomainError.IdempotencyConflict

private val jpegSignature = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())
private val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 13, 10, 26, 10)
private const val RIFF_TAG_END = 4
private const val WEBP_TAG_START = 8
private const val WEBP_TAG_END = 12

private fun imageType(bytes: ByteArray): Pair<String, String>? = when {
    bytes.size >= jpegSignature.size && bytes.copyOf(jpegSignature.size).contentEquals(jpegSignature) ->
        "image/jpeg" to "jpg"
    bytes.size >= pngSignature.size && bytes.copyOf(pngSignature.size).contentEquals(pngSignature) ->
        "image/png" to "png"
    bytes.size >= WEBP_TAG_END && bytes.decodeToString(0, RIFF_TAG_END) == "RIFF" &&
        bytes.decodeToString(WEBP_TAG_START, WEBP_TAG_END) == "WEBP" -> "image/webp" to "webp"
    else -> null
}
