package com.soundscape.app

import android.content.ContextWrapper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.AudioCacheLimit
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.playback.CachedPlaybackSources
import com.soundscape.app.playback.AudioCacheEvictor
import com.soundscape.app.playback.PlaybackResources
import com.soundscape.app.playback.PlaybackSnapshot
import com.soundscape.app.playback.PlaybackStore
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uses real Media3 spans with the production evictor and a small test budget. */
@OptIn(UnstableApi::class)
class AudioCacheEvictionTest {
    @Test
    fun accountDeletionClearsItsPlaybackSnapshotAndFencesLateWrites() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val home = Files.createTempDirectory(context.cacheDir.toPath(), "offline-playback").toFile()
        val privateContext = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir(): File = home
        }
        val store = PlaybackStore(privateContext)
        val a = PlaybackSnapshot(UUID.randomUUID(), PlaybackQueue(), 250, emptyMap())
        val b = a.copy(account = UUID.randomUUID())
        val guest = a.copy(account = null)
        try {
            val owner = checkNotNull(a.account)
            store.write(a)
            store.purge(owner)
            assertNull(store.read())
            store.write(b)
            store.purge(owner)
            store.write(a)
            assertEquals(b, store.read())
            store.write(guest)
            store.purge(owner)
            assertEquals(guest, store.read())
        } finally {
            store.write(null)
            home.delete()
        }
    }

    @Test
    fun accountDeletionDefersPinnedSpanRemovalAndPreservesOtherScopes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cache = EntryPointAccessors.fromApplication(context, PlaybackResources::class.java).audioCache()
        val account = UUID.randomUUID()
        val other = UUID.randomUUID()
        val track = UUID.randomUUID()
        val file = File.createTempFile("offline-scopes-", ".wav", context.cacheDir)
        val source = PlaybackSource.InApp(track, file.toURI(), cacheAllowed = true, provider = "fixture")
        val denied = source.copy(cacheAllowed = false)
        val data = ByteArray(9_000)
        try {
            file.writeBytes(data)
            for (owner in listOf(account, other, null)) {
                val spec = DataSpec.Builder().setUri(android.net.Uri.fromFile(file))
                    .setKey(checkNotNull(cache.key(source, owner))).build()
                cache.factory().createDataSource().useLoad(spec) {
                    val buffer = ByteArray(4096)
                    while (it.read(buffer, 0, buffer.size) >= 0) Unit
                }
                assertNotNull(cache.offlineSource(track, owner))
            }
            val before = cache.bytes()
            val local = checkNotNull(cache.offlineSource(track, account))
            val spec = DataSpec.Builder().setUri(android.net.Uri.parse(local.streamUri.toString()))
                .setKey(checkNotNull(cache.key(local, account))).build()
            cache.factory().createDataSource().useLoad(spec) {
                cache.purgeAccount(account)
                assertNull(cache.offlineSource(track, account))
                assertEquals(before, cache.bytes())
                assertTrue(it.read(ByteArray(64), 0, 64) > 0)
            }
            assertEquals(before - data.size, cache.bytes())
            assertNotNull(cache.offlineSource(track, other))
            assertNotNull(cache.offlineSource(track, null))
        } finally {
            cache.reviewSource(denied, other)
            cache.reviewSource(denied, null)
            cache.purgeAccount(account)
            file.delete()
        }
        Unit
    }

    @Test
    fun offlineNeverResolvesRemotelyAndDefinitiveDenialRevokesVariant() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SoundScapeApplication
        val cache = EntryPointAccessors.fromApplication(app, PlaybackResources::class.java).audioCache()
        val track = UUID.randomUUID()
        val file = File.createTempFile("variant-", ".wav", app.cacheDir)
        val owner = app.profile.accountId.value
        val source = PlaybackSource.InApp(track, file.toURI(), cacheAllowed = true,
            provider = "fixture", cacheVariant = "version1")
        var offline = true
        var calls = 0
        var verdict: DomainResult<PlaybackSource> = DomainResult.Failure(DomainError.Network)
        val remote = object : PlaybackSourceResolver {
            override suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource> {
                calls++
                return verdict
            }
        }
        val sources = CachedPlaybackSources(remote, app.profile, cache, ConnectivityChecker { offline })
        try {
            assertTrue(sources.resolve(track) is DomainResult.Failure)
            file.writeBytes(ByteArray(9_000))
            val spec = DataSpec.Builder().setUri(android.net.Uri.fromFile(file)).setKey(cache.key(source)).build()
            cache.factory().createDataSource().useLoad(spec) {
                val data = ByteArray(4096)
                while (it.read(data, 0, data.size) >= 0) Unit
            }
            val local = checkNotNull(cache.offlineSource(track, owner))
            assertEquals(cache.key(source), cache.key(local))
            assertTrue(cache.key(local) != cache.key(source.copy(cacheVariant = "version2")))
            assertEquals(DomainResult.Success(local), sources.resolve(track))
            assertEquals(0, calls)
            offline = false
            assertEquals(DomainResult.Success(local), sources.resolve(track))
            verdict = DomainResult.Success(source.copy(expiresAt = java.time.Instant.now().plusSeconds(120)))
            assertEquals(verdict, sources.resolve(track))
            assertEquals(DomainResult.Success(local), sources.resolve(track))
            assertEquals(2, calls)
            verdict = DomainResult.Failure(DomainError.Forbidden)
            val cold = CachedPlaybackSources(remote, app.profile, cache, ConnectivityChecker { false })
            assertTrue(cold.resolve(track) is DomainResult.Failure)
            assertNull(cache.offlineSource(track, owner))
            assertEquals(3, calls)
        } finally {
            cache.revoke(track, owner)
            file.delete()
        }
        Unit
    }

    @Test
    fun shrinkingBudgetEvictsOldestButPreservesActiveReader() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "offline-lru").toFile()
        val database = StandaloneDatabaseProvider(context)
        val pinned = mutableSetOf<String>()
        val evictor = AudioCacheEvictor(48, pinned::contains)
        val cache = SimpleCache(directory, evictor, database)
        try {
            assertEquals(500_000_000L, AudioCacheLimit.MB_500.bytes)
            cache.writeSpan("pinned")
            Thread.sleep(20)
            cache.writeSpan("old")
            Thread.sleep(20)
            cache.writeSpan("recent")
            pinned.add("pinned")

            evictor.limit = 32
            evictor.trim(cache)
            assertEquals(setOf("pinned", "recent"), cache.keys)
            assertEquals(32L, cache.cacheSpace)

            evictor.limit = 0
            evictor.trim(cache)
            assertEquals(setOf("pinned"), cache.keys)
            pinned.clear()
            evictor.trim(cache)
            assertTrue(cache.keys.isEmpty())
            assertEquals(0L, cache.cacheSpace)
        } finally {
            cache.release()
            SimpleCache.delete(directory, database)
            database.close()
        }
    }

    @Test
    fun realCacheWriteFailureDoesNotPublishASpanAndRecoversAfterRestoringItsDirectory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "offline-cache-write").toFile()
        val directory = File(root, "cache")
        val backup = File(root, "preserved")
        val database = StandaloneDatabaseProvider(context)
        val cache = SimpleCache(directory, AudioCacheEvictor(1024, { false }), database)
        try {
            cache.writeSpan("before")
            assertTrue(directory.renameTo(backup))
            try {
                directory.writeText("fixture blocks cache writes")
                assertThrows(IOException::class.java) { cache.writeThroughMedia3("failed") }
            } finally {
                directory.delete()
                check(backup.renameTo(directory))
            }

            assertFalse(cache.isCached("failed", 0, 16))
            assertTrue(cache.isCached("before", 0, 16))
            val saved = checkNotNull(cache.getCachedSpans("before").single().file)
            assertTrue(saved.readBytes().contentEquals(ByteArray(16)))
            cache.writeThroughMedia3("after-retry")
            assertTrue(cache.isCached("after-retry", 0, 16))
        } finally {
            cache.release()
            SimpleCache.delete(directory, database)
            database.close()
            root.delete()
        }
    }

    private fun SimpleCache.writeThroughMedia3(key: String) {
        val data = ByteArray(16)
        val size = data.size.toLong()
        val hole = startReadWrite(key, 0, size)
        val sink = CacheDataSink(this, CacheDataSink.DEFAULT_FRAGMENT_SIZE)
        try {
            val spec = DataSpec.Builder().setUri("file:///cache-fixture").setKey(key).setLength(size).build()
            sink.open(spec)
            sink.write(data, 0, data.size)
        } finally {
            try {
                sink.close()
            } finally {
                releaseHoleSpan(hole)
            }
        }
    }

    private fun SimpleCache.writeSpan(key: String) {
        val size = 16L
        val hole = startReadWrite(key, 0, size)
        try {
            val file = startFile(key, 0, size)
            file.writeBytes(ByteArray(size.toInt()))
            commitFile(file, size)
        } finally {
            releaseHoleSpan(hole)
        }
    }

    private suspend fun DataSource.useLoad(spec: DataSpec, block: suspend (DataSource) -> Unit) {
        try {
            open(spec)
            block(this)
        } finally { close() }
    }
}
