@file:Suppress("MagicNumber")

package com.soundscape.app

import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import coil3.decode.DataSource
import com.soundscape.app.presentation.playlist.PlaylistViewer
import com.soundscape.app.presentation.playlist.PlaylistViewerActions
import com.soundscape.app.presentation.playlist.PlaylistViewerControls
import com.soundscape.app.presentation.playlist.PlaylistViewerState
import com.soundscape.app.presentation.playlist.PlaylistViewerContent
import com.soundscape.app.presentation.playlist.PlaylistOccurrence
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.core.domain.model.TrackAvailability
import java.io.File
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.ErrorResult
import coil3.request.CachePolicy
import com.soundscape.app.core.domain.model.MediaShareToken
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import com.soundscape.app.core.data.NetworkErrorMapper
import com.soundscape.app.core.data.RemoteCall
import com.soundscape.app.core.data.PublicCoverSource
import com.soundscape.app.core.network.PublicCoverApi
import com.soundscape.app.core.network.MapContentApi
import com.soundscape.app.media.coverModel
import com.soundscape.app.media.CoverStorage
import com.soundscape.app.core.data.RemoteMediaReader
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.network.AccessTokenProvider
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.core.network.MediaApi
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.NetworkModule
import com.soundscape.app.media.createEditorialMediaImageLoader
import com.soundscape.app.presentation.home.HomeFeed
import com.soundscape.app.presentation.home.HomeScreen
import com.soundscape.app.presentation.home.HomeShelf
import com.soundscape.app.presentation.home.HomeUiState
import dagger.Lazy
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

open class CoverFixture {
    protected val context = InstrumentationRegistry.getInstrumentation().targetContext
    protected val args = InstrumentationRegistry.getArguments()
    private val offline = args.getString("coverMode") == "offline"
    protected val disk = args.getString("coverMode") == "disk" || offline
    protected val mainReads = AtomicInteger()
    protected val downloads = AtomicInteger()
    protected val bytes = AtomicLong()
    protected var account: String? = null
    protected val playlists = (1L..3L).map {
        PlaylistSummary(UUID(0, it), UUID(1, 1), "Город $it", Visibility.PUBLIC, revision = 1,
            isEditorial = true, coverPath = "editorial/covers/${UUID(1, it)}.png")
    }

    protected fun png(seed: Long): ByteArray {
        val bitmap = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
        val random = java.util.Random(seed)
        val pixels = IntArray(1024 * 1024) { random.nextInt() or 0xff000000.toInt() }
        bitmap.setPixels(pixels, 0, 1024, 0, 0, 1024, 1024)
        return try {
            ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    protected fun fixture(server: MockWebServer): ImageLoader {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val tls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
        server.start(args.getString("coverPort")?.toInt() ?: 0)
        val origin = server.url("/").newBuilder().host("localhost").build()
        val config = NetworkConfig(origin.toString(), "sb_publishable_test")
        val client = NetworkModule.client(config, AccessTokenProvider { account }).newBuilder()
            .sslSocketFactory(tls.sslSocketFactory(), tls.trustManager)
            .eventListener(object : EventListener() {
                override fun responseBodyStart(call: Call) {
                    if (Looper.myLooper() == Looper.getMainLooper()) mainReads.incrementAndGet()
                }
            }).build()
        val json = NetworkModule.json()
        val retrofit = Retrofit.Builder().baseUrl(origin).client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
        val remote = RemoteCall(config, ConnectivityChecker { offline }, NetworkErrorMapper(json))
        val reader = RemoteMediaReader(Lazy { retrofit.create(MediaApi::class.java) }, remote)
        val source = PublicCoverSource(Lazy { retrofit.create(PublicCoverApi::class.java) },
            Lazy { retrofit.create(MapContentApi::class.java) }, remote, config)
        val store = CoverStorage({ context.cacheDir.resolve("fixture-covers") })
        return createEditorialMediaImageLoader(context, reader, source, store,
            args.getString("parallelism")?.toInt() ?: 2)
    }

    protected suspend fun withImages(gate: CountDownLatch? = null, block: suspend (ImageLoader) -> Unit) {
        val images = playlists.associate { it.id.toString() to png(it.id.leastSignificantBits) }
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.method == "GET") {
                        val item = playlists.first { request.path!!.contains(it.id.toString()) }
                        return MockResponse().setHeader("Content-Type", "application/json").setBody(
                            """[{"id":"${item.id}","cover_path":"${item.coverPath}","is_editorial":true,
                               "visibility":"PUBLIC","published_at":"2026-12-01T00:00:00Z"}]""")
                    }
                    val body = request.body.readUtf8()
                    val image = images.entries.first { body.contains(it.key) }.value
                    downloads.incrementAndGet()
                    bytes.addAndGet(image.size.toLong())
                    gate?.await(15, TimeUnit.SECONDS)
                    return MockResponse().setHeader("Content-Type", "image/png")
                        .setHeader("Cache-Control", "no-store").setBody(Buffer().write(image))
                        .setBodyDelay(400, TimeUnit.MILLISECONDS)
                }
            }
            val loader = fixture(server)
            try {
                block(loader)
                if (offline) check(server.requestCount == 0)
            } finally {
                gate?.countDown()
                loader.shutdown()
            }
        }
    }

    fun whileDownloading(interact: () -> Unit) = runBlocking {
        val gate = CountDownLatch(1)
        withImages(gate) { loader ->
            coroutineScope {
                val transfers = playlists.map { item ->
                    async(kotlinx.coroutines.Dispatchers.Default) {
                        val model = MediaImageRequest(MediaObjectType.PLAYLIST, item.id).coverModel(item.coverPath)
                        loader.execute(ImageRequest.Builder(context).data(model).size(384).build())
                    }
                }
                try {
                    kotlinx.coroutines.withTimeout(10_000) { while (downloads.get() < 2) delay(10) }
                    val start = SystemClock.elapsedRealtime()
                    interact()
                    val elapsed = SystemClock.elapsedRealtime() - start
                    android.util.Log.i("CoverProbe", "tabs+pause+resume=$elapsed")
                    check(elapsed < 10_000 && transfers.none { it.isCompleted })
                } finally {
                    gate.countDown()
                }
                check(transfers.awaitAll().all { it is SuccessResult } && mainReads.get() == 0)
            }
        }
    }
}

class EditorialCoverPerformanceTest : CoverFixture() {
    @get:Rule val compose = createComposeRule()

    @Test fun delayedShowcase() = runBlocking { withImages { showcase(it) } }

    private suspend fun showcase(loader: ImageLoader) {
        val epoch = mutableIntStateOf(0)
        val count = AtomicInteger()
        val first = AtomicLong()
        val sources = java.util.concurrent.ConcurrentLinkedQueue<DataSource>()
        val requests = playlists.associate { item ->
            item.id to ImageRequest.Builder(context)
                .data(MediaImageRequest(MediaObjectType.PLAYLIST, item.id).coverModel(item.coverPath))
                .listener(onSuccess = { _, result ->
                    sources.add(result.dataSource)
                    first.compareAndSet(0, SystemClock.elapsedRealtime())
                    count.incrementAndGet()
                }, onError = { _, result -> android.util.Log.e("CoverProbe", result.throwable.javaClass.name) })
                .build()
        }
        compose.setContent {
            SoundScapeTheme {
                HomeScreen(HomeUiState.Empty(), {}, {}, feed = HomeFeed(playlists = HomeShelf(playlists)),
                    playlistCover = { id, modifier ->
                        if (epoch.intValue != 0) key(epoch.intValue) {
                            AsyncImage(requests.getValue(id), null, loader, modifier, contentScale = ContentScale.Crop)
                        }
                    })
            }
        }
        compose.waitForIdle()
        delay(400)
        for (i in 1..3) {
            first.set(0)
            count.set(0)
            sources.clear()
            probeFrames("pass=$i") { start ->
                epoch.intValue = i
                compose.waitUntil(20_000) { count.get() >= 3 }
                check(mainReads.get() == 0)
                if (i > 1 || disk) check(downloads.get() == 0)
                if (i > 1) check(sources.all { it == DataSource.MEMORY_CACHE })
                if (i == 1 && disk) check(sources.all { it == DataSource.DISK })
                "first=${first.get()-start} downloads=${downloads.getAndSet(0)} bytes=${bytes.getAndSet(0)} main=${mainReads.getAndSet(0)}"
            }
        }
        capture("ss01")
    }

    private fun capture(name: String) {
        if (args.getString("coverScreens") != "true") return
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(context.cacheDir, "$name.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun openPlaylistBackAndScrollDuringDownload() = runBlocking {
        val capturing = args.getString("coverScreens") == "true"
        val gate = if (capturing) null else CountDownLatch(1)
        withImages(gate) { loader ->
            val detail = mutableStateOf(false)
            val plays = AtomicInteger()
            val first = playlists.first()
            val viewer = PlaylistViewerContent(first.id, first.ownerId, first.title, null, Visibility.PUBLIC,
                true, 1, listOf(PlaylistOccurrence(0, UUID(0, 7), "Море", "Группа", TrackAvailability.IN_APP)))
            val actions = PlaylistViewerActions({ detail.value = false }, {}, {}, { plays.incrementAndGet() },
                {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
            compose.setContent {
                SoundScapeTheme {
                    if (detail.value) {
                        PlaylistViewer(PlaylistViewerState(viewer, false), HomeLayout.Portrait, false, "",
                            PlaylistViewerControls(playback = true), emptyMap(), actions) {
                            Tile(first, loader, it)
                        }
                    } else {
                        HomeScreen(HomeUiState.Empty(), {}, { detail.value = true },
                            feed = HomeFeed(playlists = HomeShelf(playlists)), playlistCover = { id, modifier ->
                                Tile(playlists.first { it.id == id }, loader, modifier)
                            })
                    }
                }
            }
            compose.waitUntil(15_000) { downloads.get() > 0 }
            val start = SystemClock.elapsedRealtime()
            compose.onNodeWithText(first.title).performClick()
            compose.onNodeWithContentDescription("Воспроизвести").performClick()
            check(plays.get() == 1)
            android.util.Log.i("CoverProbe", "open+play=${SystemClock.elapsedRealtime() - start}")
            compose.onNodeWithTag("playlist-viewer-list").performScrollToIndex(0)
            if (capturing) delay(1800)
            capture("ss03")
            compose.onNodeWithContentDescription("Назад").performClick()
            compose.onNodeWithTag("home-feed").performScrollToIndex(3)
            compose.onNodeWithTag("home-feed").performScrollToIndex(0)
            check(!detail.value)
            val elapsed = SystemClock.elapsedRealtime() - start
            android.util.Log.i("CoverProbe", "open+play+back+scroll=$elapsed")
            // The server holds every image until all four interactions have completed.
            if (!capturing) check(elapsed < 10_000)
            check(mainReads.get() == 0)
        }
    }

    @androidx.compose.runtime.Composable
    private fun Tile(item: PlaylistSummary, loader: ImageLoader, modifier: Modifier) {
        val model = MediaImageRequest(MediaObjectType.PLAYLIST, item.id).coverModel(item.coverPath)
        AsyncImage(model, null, loader, modifier, contentScale = ContentScale.Crop)
    }

    private fun metadata(path: String?, visibility: String = "PUBLIC"): MockResponse {
        val row = """{"id":"${playlists.first().id}","cover_path":"$path","is_editorial":true,
            "visibility":"$visibility","published_at":"2026-12-01T00:00:00Z"}"""
        return MockResponse().setHeader("Content-Type", "application/json")
            .setBody(if (path == null) "[]" else "[$row]")
    }

    private fun media(image: ByteArray) = MockResponse().setHeader("Content-Type", "image/png")
        .setHeader("Cache-Control", "no-store").setBody(Buffer().write(image))

    private fun request(
        path: String, kind: MediaObjectType = MediaObjectType.PLAYLIST, offlineOnly: Boolean = false,
        size: Int = 384, token: MediaShareToken? = null,
    ): ImageRequest {
        val model = MediaImageRequest(kind, playlists.first().id, shareToken = token)
        return ImageRequest.Builder(context).data(model.coverModel(path)).size(size)
            .networkCachePolicy(if (offlineOnly) CachePolicy.DISABLED else CachePolicy.ENABLED).build()
    }

    private fun cacheTest(run: suspend (MockWebServer, ImageLoader, String) -> Unit) = runBlocking {
        MockWebServer().use { server ->
            val loader = fixture(server)
            try {
                run(server, loader, "editorial/covers/${UUID.randomUUID()}.png")
                check(mainReads.get() == 0)
            } finally {
                loader.shutdown()
            }
        }
    }

    @Test fun publicationChangeRevocationAndTwoAccounts() = cacheTest { server, loader, path ->
        val image = png(9)
        val alternate = "editorial/covers/${UUID.randomUUID()}.png"
        for (version in listOf(path, alternate)) {
            server.enqueue(metadata(version))
            server.enqueue(media(image))
            server.enqueue(metadata(version))
            // A stale shelf still has the old path. The current anonymous projection wins.
            check((loader.execute(request(path)) as SuccessResult).dataSource == DataSource.NETWORK)
            account = "account-A"
            server.enqueue(metadata(version))
            check((loader.execute(request(version)) as SuccessResult).dataSource == DataSource.MEMORY_CACHE)
            account = "account-B"
            check(loader.execute(request(version, offlineOnly = true)) is SuccessResult)
        }
        check(loader.execute(request(path, offlineOnly = true)) is ErrorResult)
        for (denied in listOf(metadata(null), metadata(alternate, "PRIVATE"), metadata(alternate, "UNLISTED"),
            MockResponse().setResponseCode(403), MockResponse().setResponseCode(404))) {
            server.enqueue(metadata(alternate))
            check(loader.execute(request(alternate)) is SuccessResult)
            server.enqueue(denied)
            check(loader.execute(request(alternate)) is ErrorResult)
            check(loader.execute(request(alternate, offlineOnly = true)) is ErrorResult)
        }
        repeat(server.requestCount) {
            val http = server.takeRequest()
            check(http.getHeader("Authorization") == null)
            check(http.getHeader("X-Soundscape-Share-Token") == null)
        }
    }

    @Test fun sharedPlaceUsesDiskButNeedsOwnPermission() = cacheTest { server, loader, path ->
        server.enqueue(metadata(path))
        server.enqueue(media(png(7)))
        server.enqueue(metadata(path))
        check(loader.execute(request(path)) is SuccessResult)
        check(loader.execute(request(path, MediaObjectType.PLACE, true)) is ErrorResult)
        val city = """{"id":"${playlists.first().id}","kind":"CITY","isEditorialCity":true,
            "latitude":0,"longitude":0,"title":"Test","coverPath":"$path"}"""
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
            .setBody("""{"limit":2,"offset":0,"hasMore":false,"items":[$city]}"""))
        val large = loader.execute(request(path, MediaObjectType.PLACE, size = 768)) as SuccessResult
        check(large.dataSource == DataSource.DISK && large.image.width == 1024)
        check(server.requestCount == 4)
        server.enqueue(metadata(null))
        check(loader.execute(request(path)) is ErrorResult)
        check(loader.execute(request(path, offlineOnly = true)) is ErrorResult)
        check(loader.execute(request(path, MediaObjectType.PLACE, true, 768)) is SuccessResult)
    }

    @Test fun tokenAndProfileAlwaysUseProtectedTransport() = cacheTest { server, loader, path ->
        val token = MediaShareToken("x".repeat(32))
        val image = png(3)
        account = "account-B"
        for (kind in listOf(MediaObjectType.PROFILE, MediaObjectType.PLAYLIST)) {
            val access = token.takeIf { kind == MediaObjectType.PLAYLIST }
            repeat(2) {
                server.enqueue(media(image))
                check((loader.execute(request(path, kind, token = access)) as SuccessResult)
                    .dataSource == DataSource.NETWORK)
                val http = server.takeRequest()
                check(http.getHeader("Cache-Control") == "no-store")
                check(http.getHeader("X-Soundscape-Share-Token") == access?.value)
                // This reader has an explicit Guest identity. Never inherit a later account's token.
                check(http.getHeader("Authorization") == null)
            }
        }
        check(loader.execute(request(path, offlineOnly = true)) is ErrorResult)
    }

    @Test fun cancelledAndCorruptTransfersDoNotPoisonRetry() = cacheTest { server, loader, path ->
        server.enqueue(metadata(path))
        server.enqueue(media(byteArrayOf(1)).setBodyDelay(2, TimeUnit.SECONDS))
        coroutineScope {
            val pending = async { loader.execute(request(path)) }
            kotlinx.coroutines.withTimeout(10_000) {
                while (server.requestCount < 2) delay(10)
            }
            pending.cancelAndJoin()
        }
        for (reply in listOf(media(byteArrayOf(1, 2)), MockResponse().setResponseCode(503))) {
            server.enqueue(metadata(path))
            server.enqueue(reply)
            if (reply.status.contains("200")) server.enqueue(metadata(path))
            check(loader.execute(request(path)) is ErrorResult)
            check(loader.execute(request(path, offlineOnly = true)) is ErrorResult)
        }
        val image = png(1)
        val sent = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "GET") return metadata(path)
                sent.incrementAndGet()
                return media(image).setBodyDelay(200, TimeUnit.MILLISECONDS)
            }
        }
        val loads = coroutineScope { List(5) { async { loader.execute(request(path)) } }.awaitAll() }
        check(loads.all { it is SuccessResult } && sent.get() == 1)
    }
}
