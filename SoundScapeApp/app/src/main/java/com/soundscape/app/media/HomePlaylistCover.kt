package com.soundscape.app.media

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import coil3.Extras
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import java.util.UUID
import kotlin.math.sqrt

internal val previewKey = Extras.Key<CoverPreviews?>(null)
private const val SHELF_SIZE = 20
private const val BYTES_PER_PIXEL = 4

/** Per loader (one origin). Only the public fetcher can populate it, on IO. */
internal class CoverPreviews(budget: Int) {
    private val edge = sqrt(budget.toDouble() / SHELF_SIZE / BYTES_PER_PIXEL).toInt().coerceAtLeast(1)
    private val previews = object : LruCache<MediaImageRequest, Preview>(budget) {
        override fun sizeOf(key: MediaImageRequest, value: Preview) = value.bitmap.allocationByteCount
    }

    class Preview(val path: String, val bitmap: Bitmap, @Volatile var verifiedAt: Long) {
        var revoked by mutableStateOf(false)
    }

    fun peek(cover: PublishedCover, now: Long): Preview? = previews.get(cover.request)?.takeIf {
        it.path == cover.path && validProof(it.verifiedAt, now)
    }

    fun revoke(request: MediaImageRequest) {
        previews.remove(request)?.revoked = true
    }

    fun invalidateOtherVersion(cover: PublishedCover) {
        val current = previews.get(cover.request) ?: return
        if (current.path != cover.path) revoke(cover.request)
    }

    fun remember(cover: PublishedCover, bitmap: Bitmap, verifiedAt: Long) {
        if (cover.request.objectType != MediaObjectType.PLAYLIST) return
        val current = previews.get(cover.request)
        if (current?.path == cover.path) {
            current.verifiedAt = verifiedAt
            return
        }
        val scale = minOf(1f, edge.toFloat() / maxOf(bitmap.width, bitmap.height))
        val small = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        previews.put(cover.request, Preview(cover.path, small, verifiedAt))
    }
}

@Composable
internal fun HomePlaylistCover(id: UUID, path: String?, loader: ImageLoader, modifier: Modifier) {
    val model = remember(id, path) { MediaImageRequest(MediaObjectType.PLAYLIST, id).coverModel(path) }
    val preview = remember(model, loader) {
        if (model is PublishedCover) loader.defaults.extras[previewKey]?.peek(model, System.currentTimeMillis())
        else null
    }
    // Draw from the first composition, even before Coil dispatches its Loading state.
    var pending by remember(model, loader) { mutableStateOf(true) }
    val layer = if (pending && preview != null && !preview.revoked) {
        val painter = remember(preview) { BitmapPainter(preview.bitmap.asImageBitmap()) }
        modifier.paint(painter, sizeToIntrinsics = false, contentScale = ContentScale.Crop)
    } else modifier
    AsyncImage(model, null, loader, layer, contentScale = ContentScale.Crop,
        onSuccess = { pending = false }, onError = { pending = false })
}
