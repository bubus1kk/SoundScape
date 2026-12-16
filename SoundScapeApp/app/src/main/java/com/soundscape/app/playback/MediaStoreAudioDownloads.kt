package com.soundscape.app.playback

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.soundscape.app.core.domain.model.AuthorizedDownload
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.AudioDownloads
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

private const val MP3 = "audio/mpeg"
private const val HTTP_OK = 200
private const val UPDATE_BYTES = 64 * 1024
private val client by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
}

internal sealed interface DownloadProgress {
    data object Idle : DownloadProgress
    data object Checking : DownloadProgress
    data object NoSpace : DownloadProgress
    data object Failed : DownloadProgress
    data object Denied : DownloadProgress
    data class Copying(val bytes: Long, val total: Long?) : DownloadProgress
    data class Complete(val uri: Uri) : DownloadProgress
    data object Unavailable : DownloadProgress
    data object Cancelled : DownloadProgress
}

/** Publishes only a validated, independently authorized MP3 in the user's Downloads collection. */
@Singleton
internal class MediaStoreAudioDownloads(
    private val context: Context,
    private val clock: Clock,
    private val http: Call.Factory = client,
    private val wrapOutput: (OutputStream) -> OutputStream,
) : AudioDownloads {
    @Inject constructor(@ApplicationContext context: Context, clock: Clock) :
        this(context, clock, Call.Factory { request -> client.newCall(request) }, { it })

    private val writer = Mutex()
    private val status = MutableStateFlow<DownloadProgress>(DownloadProgress.Idle)
    val progress = status.asStateFlow()

    override suspend fun download(request: AuthorizedDownload): DomainResult<Unit> {
        val source = request.source
        val origin = source.downloadUri
        if (origin == null || source.isDownloadExpired(clock.instant()) || !canExport()) {
            status.value = DownloadProgress.Unavailable
            return DomainResult.Failure(DomainError.PlaybackUnavailable)
        }
        return if (writer.tryLock()) publish(origin, "SoundScape-${source.trackId}.mp3")
        else DomainResult.Failure(DomainError.AlreadyExists)
    }

    private fun canExport() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED

    private suspend fun publish(origin: URI, name: String): DomainResult<Unit> {
        status.value = DownloadProgress.Checking
        return try {
            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) save(origin, name) else saveLegacy(origin, name)
            }
            DomainResult.Success(Unit)
        } catch (cancelled: CancellationException) {
            if (status.value is DownloadProgress.Complete) {
                DomainResult.Success(Unit)
            } else {
                status.value = DownloadProgress.Cancelled
                throw cancelled
            }
        } catch (error: IOException) {
            failed(error)
        } catch (error: IllegalArgumentException) {
            failed(error)
        } catch (error: IllegalStateException) {
            failed(error)
        } catch (error: SecurityException) {
            failed(error)
        } catch (error: android.database.SQLException) {
            failed(error)
        } catch (error: ErrnoException) {
            failed(error)
        } finally {
            writer.unlock()
        }
    }

    private suspend fun failed(error: Throwable): DomainResult.Failure {
        val scope = currentCoroutineContext()
        if (!scope.isActive) {
            status.value = DownloadProgress.Cancelled
            scope.ensureActive()
        }
        status.value = when {
            error.noSpace() -> DownloadProgress.NoSpace
            error is IllegalArgumentException -> DownloadProgress.Unavailable
            else -> DownloadProgress.Failed
        }
        return DomainResult.Failure(DomainError.PlaybackUnavailable)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun save(origin: URI, name: String) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, MP3)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SoundScape")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        var published = false
        try {
            copy(origin) { checkNotNull(resolver.openOutputStream(uri, "w")) }
            checkNotNull(resolver.openFileDescriptor(uri, "r")).use {
                validateMp3(it.fileDescriptor)
            }
            currentCoroutineContext().ensureActive()
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null, null) == 1)
            published = true
            status.value = DownloadProgress.Complete(uri)
        } finally {
            if (!published) withContext(NonCancellable) { resolver.delete(uri, null, null) }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun saveLegacy(origin: URI, name: String) {
        check(Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED)
        val staging = checkNotNull(context.externalCacheDir)
        val downloads = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SoundScape",
        )
        check(downloads.isDirectory || downloads.mkdirs())
        val destination = File(downloads, "${name.removeSuffix(".mp3")}-${UUID.randomUUID()}.mp3")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.downloads", destination)
        val temporary = File.createTempFile("soundscape-export-", ".pending", staging)
        try {
            copy(origin, temporary::outputStream)
            temporary.inputStream().use { validateMp3(it.fd) }
            currentCoroutineContext().ensureActive()
            Os.rename(temporary.absolutePath, destination.absolutePath)
            status.value = DownloadProgress.Complete(uri)
            runCatching {
                MediaScannerConnection.scanFile(context, arrayOf(destination.absolutePath), arrayOf(MP3), null)
            }
        } finally {
            temporary.delete()
        }
    }

    private suspend fun copy(origin: URI, destination: () -> OutputStream) = open(origin) { input, total ->
        status.value = DownloadProgress.Copying(0, total)
        destination().use { raw ->
            val output = wrapOutput(raw)
            val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
            var copied = 0L
            var reported = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(chunk)
                if (count < 0) break
                output.write(chunk, 0, count)
                copied += count
                if (copied - reported >= UPDATE_BYTES || copied == total) {
                    status.value = DownloadProgress.Copying(copied, total)
                    reported = copied
                }
            }
            output.flush()
            require(copied > 0 && (total == null || copied == total))
        }
    }

    private suspend fun open(origin: URI, use: suspend (InputStream, Long?) -> Unit) {
        when (origin.scheme) {
            "file" -> {
                val file = File(origin).canonicalFile
                require(file.toPath().startsWith(context.cacheDir.canonicalFile.toPath()))
                file.inputStream().use { use(it, file.length()) }
            }
            "https" -> {
                require(origin.userInfo == null)
                val request = Request.Builder().url(origin.toURL()).header("Accept-Encoding", "identity").build()
                val call = http.newCall(request)
                coroutineScope {
                    val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
                        try { awaitCancellation() } finally { call.cancel() }
                    }
                    try {
                        call.execute().use { response ->
                            require(response.code == HTTP_OK && response.header("Content-Range") == null)
                            val body = checkNotNull(response.body)
                            use(body.byteStream(), body.contentLength().takeIf { it > 0 })
                        }
                    } finally {
                        cancellation.cancel()
                    }
                }
            }
            else -> error("Unsupported authorized download source")
        }
    }

    private fun validateMp3(descriptor: FileDescriptor) {
        val extractor = MediaExtractor()
        try {
            try {
                extractor.setDataSource(descriptor)
            } catch (failure: IOException) {
                throw IllegalArgumentException("Invalid MP3", failure)
            }
            require(extractor.trackCount == 1 && extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME) == MP3)
            extractor.selectTrack(0)
            require(extractor.readSampleData(ByteBuffer.allocate(DEFAULT_BUFFER_SIZE), 0) > 0)
        } finally {
            extractor.release()
        }
    }
}

private fun Throwable.noSpace(): Boolean = generateSequence(this) { it.cause }.any {
    it is ErrnoException && it.errno == OsConstants.ENOSPC ||
        it.message?.contains("ENOSPC", ignoreCase = true) == true ||
        it.message?.contains("No space left", ignoreCase = true) == true
}
