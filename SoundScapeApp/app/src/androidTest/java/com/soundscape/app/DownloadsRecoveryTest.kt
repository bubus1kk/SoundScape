package com.soundscape.app

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.AuthorizedDownload
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.playback.DownloadProgress
import com.soundscape.app.playback.MediaStoreAudioDownloads
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.time.Clock
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Injects write faults while preserving the real Downloads publication lifecycle. */
@SdkSuppress(minSdkVersion = 30)
class DownloadsRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val clock = Clock.systemUTC()

    @Test
    fun diskFullRollsBackPartialAndAllowsRetryWithoutRemovingCompletedFile() = runBlocking {
        var full = false
        val downloads = MediaStoreAudioDownloads(context, clock) { destination ->
            object : OutputStream() {
                override fun write(value: Int) = destination.write(value)
                override fun write(bytes: ByteArray, offset: Int, count: Int) {
                    if (full) {
                        destination.write(bytes, offset, minOf(count, 64))
                        throw IOException("Controlled ENOSPC for this export")
                    }
                    destination.write(bytes, offset, count)
                }
            }
        }
        withFixture { file ->
            val original = grant(file)
            val replacement = grant(file)
            val first = completed(downloads, original)
            try {
                full = true
                assertTrue(downloads.download(replacement) is DomainResult.Failure)
                assertEquals(DownloadProgress.NoSpace, downloads.progress.value)
                assertEquals(0, countRows(replacement))
                assertBytes(first, file)
                full = false
                val second = completed(downloads, replacement)
                try {
                    assertEquals(1, countRows(replacement))
                    assertBytes(second, file)
                    assertBytes(first, file)
                } finally { context.contentResolver.delete(second, null, null) }
            } finally { context.contentResolver.delete(first, null, null) }
        }
    }

    @Test
    fun httpsFileRejectsPartialResponseAndRetriesSameTrackWithoutOverwriting() = runBlocking {
        withFixture { file ->
            val request = grant(file).source.copy(
                streamUri = URI("https://example.test/stream"),
                downloadUri = URI("https://example.test/file"),
            )
            val grant = (AuthorizedDownload.from(request, clock.instant()) as DomainResult.Success).value
            var code = 206
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                check(chain.request().url.encodedPath == "/file")
                Response.Builder().protocol(Protocol.HTTP_1_1).code(code).request(chain.request())
                    .message("test").body(file.readBytes().toResponseBody()).build()
            }.build()
            val downloads = MediaStoreAudioDownloads(context, clock, client) { it }
            assertTrue(downloads.download(grant) is DomainResult.Failure)
            assertEquals(0, countRows(grant))
            code = 200
            val first = completed(downloads, grant)
            try {
                val second = completed(downloads, grant)
                try {
                    assertTrue(first != second)
                    assertBytes(second, file)
                    assertBytes(first, file)
                } finally { context.contentResolver.delete(second, null, null) }
            } finally { context.contentResolver.delete(first, null, null) }
        }
    }

    @Test
    fun cancellingAnActiveWriteLeavesNoPendingOrPublishedFile() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val downloads = MediaStoreAudioDownloads(context, clock) { destination ->
            object : OutputStream() {
                override fun write(value: Int) = destination.write(value)
                override fun write(bytes: ByteArray, offset: Int, count: Int) {
                    destination.write(bytes, offset, minOf(count, 64))
                    started.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                }
            }
        }
        withFixture { file ->
            val request = grant(file)
            val task = launch { downloads.download(request) }
            try {
                assertTrue(withContext(Dispatchers.IO) { started.await(5, TimeUnit.SECONDS) })
                assertTrue(downloads.progress.value is DownloadProgress.Copying)
                task.cancel()
            } finally {
                release.countDown()
                task.join()
            }
            assertEquals(DownloadProgress.Cancelled, downloads.progress.value)
            assertEquals(0, countRows(request))
        }
    }

    private fun grant(file: File): AuthorizedDownload {
        val source = PlaybackSource.InApp(UUID.randomUUID(), file.toURI(), downloadAllowed = true,
            downloadUri = file.toURI())
        return (AuthorizedDownload.from(source, clock.instant()) as DomainResult.Success).value
    }

    private suspend fun completed(downloads: MediaStoreAudioDownloads, request: AuthorizedDownload): Uri {
        assertTrue(downloads.download(request) is DomainResult.Success)
        return (downloads.progress.value as DownloadProgress.Complete).uri
    }

    private fun countRows(request: AuthorizedDownload): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) error("Downloads query requires API 30")
        val name = MediaStore.MediaColumns.DISPLAY_NAME
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "$name = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("SoundScape-${request.source.trackId}.mp3"))
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        return checkNotNull(context.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(name), query, null)).use { it.count }
    }

    private fun assertBytes(uri: Uri, fixture: File) {
        checkNotNull(context.contentResolver.openInputStream(uri)).use {
            assertTrue(it.readBytes().contentEquals(fixture.readBytes()))
        }
    }

    private suspend fun withFixture(action: suspend (File) -> Unit) {
        val file = File.createTempFile("soundscape-fault-", ".mp3", context.cacheDir)
        try {
            val frame = ByteArray(417)
            byteArrayOf(0xff.toByte(), 0xfb.toByte(), 0x90.toByte(), 0xc4.toByte()).copyInto(frame)
            file.outputStream().use { output -> repeat(80) { output.write(frame) } }
            action(file)
        } finally { file.delete() }
    }
}
