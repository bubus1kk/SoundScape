package com.soundscape.app.navigation

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.editor.EditorCoverMenu
import com.soundscape.app.presentation.editor.EditorOutlineButton
import com.soundscape.app.presentation.editor.EditorPanelHeader
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_IMAGE_EDGE = 1600
private const val CROP_ZOOM_MAX = 4f

internal class EditorCoverController(
    val openMenu: () -> Unit,
    private val overlays: @Composable (Boolean) -> Unit,
) {
    @Composable fun Dialogs(hasCover: Boolean) = overlays(hasCover)
}

@Composable
internal fun rememberEditorCover(stage: (Bitmap?) -> Unit, failed: () -> Unit = {}): EditorCoverController {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var crop by remember { mutableStateOf<Bitmap?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val bitmap = withContext(Dispatchers.IO) { decodeEditorImage(resolver, uri) }
            if (bitmap == null) failed() else crop = bitmap
        }
    }
    return EditorCoverController({ menu = true }) { hasCover ->
        if (menu) EditorCoverMenu(close = { menu = false }, pick = {
            menu = false
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }, reset = { menu = false; stage(null) }, canReset = hasCover)
        crop?.let { bitmap ->
            EditorCropDialog(bitmap, close = { crop = null }) { cropped ->
                crop = null
                stage(cropped)
            }
        }
    }
}

private fun decodeEditorImage(resolver: ContentResolver, uri: Uri): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val largest = max(info.size.width, info.size.height)
            if (largest > MAX_IMAGE_EDGE) {
                val ratio = MAX_IMAGE_EDGE.toFloat() / largest
                decoder.setTargetSize((info.size.width * ratio).roundToInt().coerceAtLeast(1),
                    (info.size.height * ratio).roundToInt().coerceAtLeast(1))
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply {
            inSampleSize = max(bounds.outHeight, bounds.outWidth).div(MAX_IMAGE_EDGE).coerceAtLeast(1)
        }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
}.getOrNull()

@Composable
private fun EditorCropDialog(bitmap: Bitmap, close: () -> Unit, apply: (Bitmap) -> Unit) {
    val colors = SoundScapeTheme.colors
    var crop by remember(bitmap) { mutableStateOf(EditorCrop()) }
    Dialog(onDismissRequest = close) {
        Surface(shape = RoundedCornerShape(20.dp), color = colors.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                EditorPanelHeader(R.string.playlist_editor_crop_title, close)
                BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))) {
                    val viewport = with(LocalDensity.current) { maxWidth.toPx() }
                    val bitmapImage = remember(bitmap) { bitmap.asImageBitmap() }
                    Canvas(Modifier.matchParentSize().pointerInput(bitmap, viewport) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            crop = crop.transform(pan / viewport, zoom, bitmap.width, bitmap.height)
                        }
                    }) {
                        val area = crop.area(bitmap.width, bitmap.height)
                        drawImage(bitmapImage, srcOffset = IntOffset(area.x, area.y),
                            srcSize = IntSize(area.edge, area.edge),
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    }
                }
                Text(stringResource(R.string.playlist_editor_crop_hint), color = colors.textMuted,
                    style = SoundScapeTypography.bodyMedium, textAlign = TextAlign.Center)
                SoundScapeButton(stringResource(R.string.playlist_editor_apply), {
                    val area = crop.area(bitmap.width, bitmap.height)
                    apply(Bitmap.createBitmap(bitmap, area.x, area.y, area.edge, area.edge))
                }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp))
                EditorOutlineButton(R.string.playlist_editor_cancel, close)
            }
        }
    }
}

internal data class EditorCrop(val zoom: Float = 1f, val offset: Offset = Offset.Zero) {
    fun transform(pan: Offset, gestureZoom: Float, width: Int, height: Int): EditorCrop {
        val scale = (zoom * gestureZoom).coerceIn(1f, CROP_ZOOM_MAX)
        val edge = min(width, height)
        val limit = Offset((width * scale / edge - 1f) / 2f, (height * scale / edge - 1f) / 2f)
        val position = offset + pan
        return EditorCrop(scale, Offset(position.x.coerceIn(-limit.x, limit.x), position.y.coerceIn(-limit.y, limit.y)))
    }

    fun area(width: Int, height: Int): EditorCropArea {
        val edge = (min(width, height) / zoom).roundToInt().coerceAtLeast(1)
        val left = ((width - edge) / 2f - offset.x * edge).roundToInt().coerceIn(0, width - edge)
        val top = ((height - edge) / 2f - offset.y * edge).roundToInt().coerceIn(0, height - edge)
        return EditorCropArea(left, top, edge)
    }
}

internal data class EditorCropArea(val x: Int, val y: Int, val edge: Int)
