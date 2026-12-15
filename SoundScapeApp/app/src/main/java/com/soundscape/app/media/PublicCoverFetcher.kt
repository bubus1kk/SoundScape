package com.soundscape.app.media

import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import com.soundscape.app.core.data.PublicCoverSource
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

private const val LOCK_COUNT = 32

private data class Verified(val cover: PublishedCover, val completed: Long = System.nanoTime())

/** Object permissions are independent. Identical versions share the expensive transfer and decode. */
internal class PublicCoverFetcher(
    private val source: PublicCoverSource,
    private val storage: CoverStorage,
    private val permits: Semaphore,
    private val previews: CoverPreviews,
    private val now: () -> Long = System::currentTimeMillis,
) : Fetcher.Factory<PublishedCover> {
    private val owners = Array(LOCK_COUNT) { Mutex() }
    private val versions = Array(LOCK_COUNT) { Mutex() }
    private val last = android.util.LruCache<String, Verified>(LOCK_COUNT)

    override fun create(data: PublishedCover, options: Options, imageLoader: ImageLoader): Fetcher = Fetcher {
        val owner = digest("${source.origin}/${data.request.objectType}/${data.request.objectId}".toByteArray())
        val started = System.nanoTime()
        owners.stripe(owner).withLock {
            // Only callers already waiting for this same read can share its online verification.
            val joined = last.get(owner)?.takeIf { it.completed >= started && it.cover == data }
            val confirmed = if (options.networkCachePolicy.readEnabled) {
                joined?.cover ?: verify(data, owner)
            } else null
            val cover = confirmed ?: data
            val version = digest("${source.origin}/${cover.path}".toByteArray())
            if (confirmed != null) previews.invalidateOtherVersion(cover)
            val trustedAt = storage.trustedAt(owner, version, now())
            if (trustedAt == null) {
                if (confirmed == null) throw MediaImageException(DomainError.Network)
                // Invalidate the previous version even if transfer of its replacement is cancelled.
                storage.revoke(owner)
            }
            val (bitmap, from) = render(cover, options, owner, version, confirmed != null)
            val verifiedAt = if (confirmed != null) now() else requireNotNull(trustedAt)
            if (confirmed != null && joined == null) {
                storage.confirm(owner, version, verifiedAt)
                last.put(owner, Verified(cover))
            }
            previews.remember(cover, bitmap, verifiedAt)
            ImageFetchResult(bitmap.asImage(), true, from)
        }
    }

    private suspend fun render(
        cover: PublishedCover, options: Options, owner: String, version: String, online: Boolean,
    ): Pair<Bitmap, DataSource> = versions.stripe(version).withLock {
        val key = "$version/${target(options.size.width)}x${target(options.size.height)}"
        val cached = storage.bitmap(key)
        if (cached != null) {
            cached to DataSource.MEMORY_CACHE
        } else {
            permits.withPermit {
                val image = fromDisk(version, options) ?: download(cover, options, owner, version, online)
                storage.remember(key, image.first)
                image
            }
        }
    }

    private fun Array<Mutex>.stripe(key: String) = get(Math.floorMod(key.hashCode(), size))

    private suspend fun verify(data: PublishedCover, owner: String): PublishedCover? =
        when (val proof = source.publishedPath(data.request)) {
            is DomainResult.Success -> {
                data.request.coverModel(proof.value) as? PublishedCover ?: deny(data, owner, DomainError.NotFound)
            }
            is DomainResult.Failure -> when (proof.error) {
                DomainError.Network, DomainError.Timeout -> null
                else -> deny(data, owner, proof.error)
            }
        }

    private fun deny(data: PublishedCover, owner: String, error: DomainError): Nothing {
        previews.revoke(data.request)
        last.remove(owner)
        storage.revoke(owner)
        throw MediaImageException(error)
    }

    private suspend fun fromDisk(version: String, options: Options): Pair<Bitmap, DataSource>? {
        val encoded = storage.load(version) ?: return null
        return try {
            decodeCover(encoded, options) to DataSource.DISK
        } catch (_: IllegalArgumentException) {
            storage.discard(version)
            null
        }
    }

    private suspend fun download(
        data: PublishedCover, options: Options, owner: String, version: String, online: Boolean,
    ): Pair<Bitmap, DataSource> {
        if (!online) throw MediaImageException(DomainError.Network)
        val bytes = when (val response = source.download(data.request)) {
            is DomainResult.Success -> EncodedCover(response.value.bytes, response.value.mimeType)
            is DomainResult.Failure -> deny(data, owner, response.error)
        }
        // v1-media resolves the object, not a path. Reject a publication change during the transfer.
        val confirmed = source.publishedPath(data.request)
        if (confirmed !is DomainResult.Success || confirmed.value != data.path) deny(data, owner, DomainError.NotFound)
        val bitmap = try {
            decodeCover(bytes, options)
        } catch (_: IllegalArgumentException) {
            throw MediaImageException(DomainError.Unexpected)
        }
        var delivered = false
        try {
            currentCoroutineContext().ensureActive()
            storage.save(version, bytes)
            currentCoroutineContext().ensureActive()
            delivered = true
            return bitmap to DataSource.NETWORK
        } finally {
            if (!delivered) bitmap.recycle()
        }
    }
}
