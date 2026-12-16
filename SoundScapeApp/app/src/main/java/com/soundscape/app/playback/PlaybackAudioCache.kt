package com.soundscape.app.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheDataSink
import com.soundscape.app.core.data.settings.AudioStoragePreferences
import com.soundscape.app.core.domain.model.AudioCacheLimit
import com.soundscape.app.core.domain.model.CachedAudio
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.repository.AudioCache
import com.soundscape.app.core.domain.repository.ProfileSession
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URI
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val KEY_PREFIX = "soundscape-audio/"
internal const val LOCAL_CACHE_SCHEME = "soundscape-cache"
private val providerName = Regex("[a-zA-Z0-9_-]{1,64}")

/** Shares one private media cache between the single player and local cache management. */
@Singleton
@UnstableApi
internal class PlaybackAudioCache @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val profile: ProfileSession,
    private val preferences: AudioStoragePreferences,
) : AudioCache {
    private val files = AudioCacheFiles(context)

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            preferences.limits.collect { limit -> files.applyLimit(limit) }
        }
    }

    val limits get() = preferences.limits

    /** Returns a range-complete source with a private URI and no network fallback. */
    suspend fun offlineSource(trackId: UUID, owner: UUID?): PlaybackSource.InApp? = withContext(Dispatchers.IO) {
        val id = files.matchingKeys(trackId, owner).singleOrNull { files.completeLength(it) != null }
        id?.let { PlaybackSource.InApp(trackId, URI.create("$LOCAL_CACHE_SCHEME://recording/$trackId"),
            cacheAllowed = true, provider = it.substringAfterLast('/').substringBefore(':'),
            cacheVariant = it.substringAfterLast('/').substringAfter(':', "").ifEmpty { null }) }
    }

    override suspend fun read(trackId: UUID): CachedAudio? = withContext(Dispatchers.IO) {
        val keys = files.matchingKeys(trackId, profile.accountId.value)
        if (keys.isEmpty()) null else CachedAudio(trackId,
            keys.sumOf { key -> files.cache.getCachedSpans(key).sumOf { it.length } },
            keys.count { files.completeLength(it) != null } == 1)
    }

    /** Invalidates stale or explicitly revoked grants when an online resolution succeeds. */
    suspend fun reviewSource(source: PlaybackSource, owner: UUID?) = withContext(Dispatchers.IO) {
        val allowed = (source as? PlaybackSource.InApp)?.takeIf { it.cacheAllowed }?.let { key(it, owner) }
        files.matchingKeys(source.trackId, owner).filter { it != allowed }.forEach(files::invalidate)
    }

    /** Returns a stable key for a provider, recording and local partition. */
    fun key(source: PlaybackSource.InApp, owner: UUID? = profile.accountId.value): String? {
        val provider = source.provider?.takeIf(providerName::matches) ?: return null
        val variant = source.cacheVariant?.let { ":$it" }.orEmpty()
        val allowed = source.cacheAllowed && source.cacheVariant?.matches(providerName) != false
        return if (allowed) "$KEY_PREFIX${owner ?: "guest"}/${source.trackId}/$provider$variant" else null
    }

    /** Builds source routing with writable cache only for explicitly marked MediaItems. */
    fun factory(): DataSource.Factory {
        val upstream = DefaultDataSource.Factory(context)
        return DataSource.Factory {
            AuthorizedAudioDataSource(upstream) { uri, key ->
                val local = uri.scheme == LOCAL_CACHE_SCHEME
                val grant = key?.takeIf { files.accepts(it) }
                val release = grant?.let(files::acquire)
                val allowed = grant != null && files.accepts(grant)
                if (!allowed || (local && files.completeLength(checkNotNull(grant)) == null)) {
                    release?.invoke()
                    if (local) {
                        val reason = if (allowed) "Incomplete audio" else "Audio cache authorization unavailable"
                        throw Cache.CacheException(reason)
                    }
                    upstream.createDataSource() to null
                } else {
                    val selected = CacheDataSource.Factory().setCache(files.cache)
                    if (local) selected.setCacheWriteDataSinkFactory(null)
                    else selected.setUpstreamDataSourceFactory(upstream)
                        .setCacheWriteDataSinkFactory {
                            OptionalCacheSink(CacheDataSink.Factory().setCache(files.cache).createDataSink())
                        }
                        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                    selected.createDataSource() to release
                }
            }
        }
    }

    /** A definitive denial applies even when the resolver returned no playable source. */
    suspend fun revoke(track: UUID, owner: UUID?) = withContext(Dispatchers.IO) {
        files.matchingKeys(track, owner).forEach(files::invalidate)
    }

    /** Counts only unambiguous full recordings of this account, never another profile's library. */
    suspend fun completeCount() = withContext(Dispatchers.IO) {
        val prefix = "$KEY_PREFIX${profile.accountId.value ?: "guest"}/"
        files.cache.keys.asSequence().filter {
            it.startsWith(prefix) && files.accepts(it) && files.completeLength(it) != null
        }.groupingBy { it.removePrefix(prefix).substringBefore('/') }.eachCount().count { it.value == 1 }
    }

    /** Reports cache bytes across partitions without exposing any partition's track metadata. */
    suspend fun bytes() = withContext(Dispatchers.IO) { files.cache.cacheSpace }

    override suspend fun setLimit(limit: AudioCacheLimit): DomainResult<Unit> = storage {
        preferences.save(limit)
        files.applyLimit(limit)
    }

    override suspend fun clear(): DomainResult<Unit> = storage {
        files.cache.keys.forEach(files::invalidate)
    }

    /** Retires only the deleted account's audio and defers removal when a reader holds a span. */
    suspend fun purgeAccount(account: UUID) = withContext(Dispatchers.IO) { files.purge(account) }
}

private suspend inline fun storage(crossinline block: suspend () -> Unit): DomainResult<Unit> =
    withContext(Dispatchers.IO) {
        try {
            block()
            DomainResult.Success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            DomainResult.Failure(DomainError.Unexpected)
        }
    }
