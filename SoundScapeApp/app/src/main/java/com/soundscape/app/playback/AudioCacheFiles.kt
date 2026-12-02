package com.soundscape.app.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.SimpleCache
import com.soundscape.app.core.domain.model.AudioCacheLimit
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Owns the private spans, metadata policy and reader lifetimes for the single app cache. */
@UnstableApi
internal class AudioCacheFiles(context: Context) {
    private val readers = ConcurrentHashMap<String, Int>()
    private val invalidated = ConcurrentHashMap.newKeySet<String>()
    private val retired = ConcurrentHashMap.newKeySet<String>()
    private val evictor = AudioCacheEvictor(AudioCacheLimit.MB_500.bytes, readers::containsKey)
    val cache by lazy {
        val physical = SimpleCache(File(context.cacheDir, "allowed-audio"), evictor,
            StandaloneDatabaseProvider(context))
        physical.keys.filter { physical.getContentMetadata(it).get(REVOKED, 0L) != 0L }.forEach { key ->
            physical.applyContentMetadataMutations(key, ContentMetadataMutations().remove(REVOKED))
            physical.removeResource(key)
        }
        object : Cache by physical {
            override fun applyContentMetadataMutations(key: String, mutations: ContentMetadataMutations) {
                physical.applyContentMetadataMutations(key, mutations.remove(ContentMetadata.KEY_REDIRECTED_URI))
            }
        }
    }

    fun applyLimit(limit: AudioCacheLimit) {
        evictor.limit = limit.bytes
        evictor.trim(cache)
    }

    fun matchingKeys(trackId: UUID, owner: UUID?) =
        cache.keys.filter { it.startsWith("$KEY_PREFIX${owner ?: "guest"}/$trackId/") && accepts(it) }

    fun completeLength(key: String): Long? {
        val size = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return size.takeIf { it > 0 && cache.isCached(key, 0, it) }
    }

    fun invalidate(key: String) {
        invalidated.add(key)
        cache.applyContentMetadataMutations(key, ContentMetadataMutations().set(REVOKED, 1L))
        if (!readers.containsKey(key)) remove(key)
    }

    fun purge(account: UUID) {
        val scope = account.toString()
        retired.add(scope)
        cache.keys.filter { it.startsWith("$KEY_PREFIX$scope/") }.forEach(::invalidate)
    }

    private fun remove(key: String) {
        cache.applyContentMetadataMutations(key, ContentMetadataMutations().remove(REVOKED))
        cache.removeResource(key)
        invalidated.remove(key)
    }

    fun acquire(key: String): () -> Unit {
        readers.merge(key, 1, Int::plus)
        return {
            val remaining = readers.computeIfPresent(key) { _, count -> (count - 1).takeIf { it > 0 } }
            if (remaining == null && key in invalidated) remove(key)
            evictor.trim(cache)
        }
    }

    fun accepts(key: String) = key.startsWith(KEY_PREFIX) &&
        key.removePrefix(KEY_PREFIX).substringBefore('/') !in retired && key !in invalidated &&
        cache.getContentMetadata(key).get(REVOKED, 0L) == 0L
}

private const val REVOKED = "custom_revoked"
