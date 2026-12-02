package com.soundscape.app.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan

/** Evicts least-recently-used spans while active readers finish their current resource. */
@UnstableApi
internal class AudioCacheEvictor(initialBudget: Long, private val pinned: (String) -> Boolean) : CacheEvictor {
    @Volatile var limit = initialBudget

    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = Unit
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) =
        trim(cache, length.coerceAtLeast(0))
    override fun onSpanAdded(cache: Cache, span: CacheSpan) = trim(cache)
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) = Unit
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) = Unit

    fun trim(cache: Cache, reserve: Long = 0) {
        if (cache.cacheSpace <= limit - reserve) return
        val victims = cache.keys.asSequence().filterNot(pinned).flatMap { cache.getCachedSpans(it).asSequence() }
            .sortedWith(compareBy(CacheSpan::lastTouchTimestamp, CacheSpan::key, CacheSpan::position))
        for (span in victims) {
            if (cache.cacheSpace <= limit - reserve) break
            if (!pinned(span.key)) cache.removeSpan(span)
        }
    }
}
