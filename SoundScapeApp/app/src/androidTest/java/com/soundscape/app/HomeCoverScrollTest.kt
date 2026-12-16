@file:Suppress("MagicNumber")

package com.soundscape.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.media.HomePlaylistCover
import com.soundscape.app.media.coverModel
import com.soundscape.app.presentation.home.HomeFeed
import com.soundscape.app.presentation.home.HomeScreen
import com.soundscape.app.presentation.home.HomeShelf
import com.soundscape.app.presentation.home.HomeUiState
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Rule
import org.junit.Test

class HomeCoverScrollTest : CoverFixture() {
    @get:Rule val compose = createComposeRule()
    private val shelf = (1L..20L).map {
        playlists.first().copy(id = UUID(0, it), title = "Город $it", coverPath = "editorial/covers/${UUID(1, it)}.png")
    }
    private val returning = AtomicBoolean()
    private val release = CountDownLatch(1)
    private val checking = CountDownLatch(1)

    @Test fun warmShelfShowsRightPhotoWhileRecheckingAndRemovesItOnDenial() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = replies()
            val loader = fixture(server)
            try {
                for (item in shelf) {
                    val request = MediaImageRequest(MediaObjectType.PLAYLIST, item.id)
                    val model = request.coverModel(item.coverPath)
                    check(loader.execute(ImageRequest.Builder(context).data(model).size(384).build()) is SuccessResult)
                }
                check(downloads.get() == shelf.size)
                scroll(loader)
            } finally {
                release.countDown()
                loader.shutdown()
            }
        }
    }

    private fun scroll(loader: ImageLoader) {
        compose.setContent {
            SoundScapeTheme {
                HomeScreen(HomeUiState.Empty(), {}, {}, feed = HomeFeed(playlists = HomeShelf(shelf)),
                    playlistCover = { id, modifier ->
                        val item = shelf.first { it.id == id }
                        HomePlaylistCover(id, item.coverPath, loader, modifier.testTag("photo-$id"))
                    })
            }
        }
        val row = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and
            SemanticsMatcher("playlist shelf with ${shelf.size} items") {
                it.config.getOrNull(SemanticsProperties.CollectionInfo)?.columnCount == shelf.size
            })
        compose.waitUntil(10_000) { pixel(0) == Color.RED }
        row.performScrollToIndex(shelf.lastIndex)
        compose.waitUntil(10_000) { pixel(shelf.lastIndex) == Color.BLUE }
        returning.set(true)
        row.performScrollToIndex(0)
        check(checking.await(5, TimeUnit.SECONDS))
        val color = pixel(0)
        check(color == Color.RED) { "Warm cover replaced by ${Integer.toHexString(color)} while waiting for metadata" }
        capture("warm")
        release.countDown()
        compose.waitUntil(5_000) { pixel(0) != Color.RED }
        capture("revoked")
        check(downloads.get() == shelf.size && mainReads.get() == 0)
    }

    private fun capture(name: String) {
        if (args.getString("coverScreens") != "true") return
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        context.cacheDir.resolve("scroll-$name.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun pixel(index: Int): Int {
        val pixels = compose.onNodeWithTag("photo-${shelf[index].id}", useUnmergedTree = true)
            .captureToImage().toPixelMap()
        return pixels[pixels.width / 3, pixels.height / 3].toArgb()
    }

    private fun replies() = object : Dispatcher() {
        val red = solid(Color.RED)
        val blue = solid(Color.BLUE)

        override fun dispatch(request: RecordedRequest): MockResponse {
            if (request.method == "GET") {
                val item = shelf.first { request.path!!.contains(it.id.toString()) }
                if (returning.get() && item == shelf.first()) {
                    checking.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    return MockResponse().setResponseCode(403)
                }
                return MockResponse().setHeader("Content-Type", "application/json").setBody(
                    """[{"id":"${item.id}","cover_path":"${item.coverPath}","is_editorial":true,
                       "visibility":"PUBLIC","published_at":"2026-12-01T00:00:00Z"}]""")
            }
            downloads.incrementAndGet()
            val image = if (request.body.readUtf8().contains(shelf.first().id.toString())) red else blue
            return MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(image))
        }
    }

    private fun solid(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(color)
            ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }
}
