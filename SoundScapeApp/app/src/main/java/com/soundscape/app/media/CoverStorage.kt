package com.soundscape.app.media

import android.graphics.Bitmap
import android.util.LruCache
import coil3.disk.DiskCache
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import okio.Path.Companion.toOkioPath

private const val MIB = 1024 * 1024
private const val MAX_SOURCE = 10 * MIB
private const val MAX_HEADER = 512L
private const val DISK_BYTES = 80L * MIB
private const val MEMORY_BYTES = 16L * MIB
private const val HEAP_DIVISOR = 16
private const val PREVIEW_BYTES = 5L * MIB
private val bitmapBudget = minOf(MEMORY_BYTES, Runtime.getRuntime().maxMemory() / HEAP_DIVISOR)
internal val previewBudget = (bitmapBudget * PREVIEW_BYTES / MEMORY_BYTES).toInt()

/** One application-scoped journal, separate from Coil's protected loader and the audio cache. */
internal class CoverStorage(
    private val directory: () -> File,
    private val budget: Long = DISK_BYTES,
    memoryBytes: Int = bitmapBudget.toInt() - previewBudget,
) {
    private val disk by lazy {
        DiskCache.Builder().directory(directory().toOkioPath()).maxSizeBytes(budget).build()
    }
    private val bitmaps = object : LruCache<String, Bitmap>(memoryBytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun bitmap(key: String): Bitmap? = bitmaps.get(key)
    fun remember(key: String, bitmap: Bitmap) { bitmaps.put(key, bitmap) }

    /** Access is per object, even when two published objects reference the same immutable bytes. */
    fun trustedAt(owner: String, version: String, now: Long): Long? {
        val fields = read(owner) { header, _ -> header.split(' ') }
        if (fields == null || fields.size != 2 || fields.first() != version) return null
        return fields.last().toLongOrNull()?.takeIf { validProof(it, now) }
    }

    fun confirm(owner: String, version: String, now: Long) {
        write(owner, "$version $now", byteArrayOf())
    }

    fun revoke(owner: String) {
        bestEffort { disk.remove(owner) }
    }

    fun load(version: String): EncodedCover? = read(version) { header, data ->
        val mime = header.substringBefore(' ')
        if (data.length() !in 1..MAX_SOURCE.toLong()) return@read null
        val bytes = data.readBytes()
        if (digest(bytes) == header.substringAfter(' ')) EncodedCover(bytes, mime) else null
    }

    fun save(version: String, image: EncodedCover) {
        if (image.bytes.size < budget) write(version, "${image.mime} ${digest(image.bytes)}", image.bytes)
    }

    fun discard(version: String) {
        bitmaps.snapshot().keys.filter { it.startsWith("$version/") }.forEach { bitmaps.remove(it) }
        bestEffort { disk.remove(version) }
    }

    private fun <T> read(key: String, block: (String, File) -> T?): T? = bestEffort {
        disk.openSnapshot(key)?.use { entry ->
            val header = entry.metadata.toFile()
            if (header.length() in 1..MAX_HEADER) block(header.readText(), entry.data.toFile()) else null
        }
    }

    private fun write(key: String, header: String, bytes: ByteArray) {
        bestEffort {
            val editor = disk.openEditor(key) ?: return@bestEffort
            var committed = false
            try {
                editor.data.toFile().writeBytes(bytes)
                editor.metadata.toFile().writeText(header)
                editor.commit()
                committed = true
            } finally {
                if (!committed) bestEffort { editor.abort() }
            }
        }
    }

    private inline fun <T> bestEffort(block: () -> T): T? = try {
        block()
    } catch (_: IOException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
}

internal class EncodedCover(val bytes: ByteArray, val mime: String)

internal fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
