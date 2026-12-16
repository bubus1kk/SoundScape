package com.soundscape.app.presentation.reorder

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import java.util.UUID

const val SETTLE_MILLIS = 190
private const val PICKED_UP_SCALE = .97f

@Composable
fun reorderRowMotion(
    order: List<UUID>, lifted: Boolean, holding: Boolean, preview: Float,
    modifier: Modifier = Modifier, translation: () -> Float,
): Modifier {
    val offset = remember(order) { Animatable(0f) }
    LaunchedEffect(offset, preview) { offset.animateTo(preview, tween(SETTLE_MILLIS)) }
    val scale by animateFloatAsState(
        if (lifted && holding) PICKED_UP_SCALE else 1f, tween(SETTLE_MILLIS), label = "Reorder scale",
    )
    return modifier
        .zIndex(if (lifted) 1f else 0f)
        .graphicsLayer {
            translationY = if (lifted) translation() else offset.value
            scaleX = scale
            scaleY = scale
        }
}
