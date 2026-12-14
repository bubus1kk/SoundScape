package com.soundscape.app.playback

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.presentation.R as Art
import com.soundscape.app.presentation.haptics.rememberReorderHaptics
import com.soundscape.app.presentation.reorder.SETTLE_MILLIS
import com.soundscape.app.presentation.reorder.reorderRowMotion
import java.util.UUID
import kotlinx.coroutines.delay

@Composable
internal fun UpcomingQueue(
    state: PlaybackState, entries: List<QueueEntry>, modifier: Modifier,
    menu: (UUID) -> Unit, move: (UUID, Int) -> Unit,
) {
    val list = rememberLazyListState()
    val order = remember(entries) { entries.map { it.id } }
    val haptics = rememberReorderHaptics()
    val latest by rememberUpdatedState(move)
    var drag by remember(order) { mutableStateOf<QueueDrag?>(null) }
    DisposableEffect(order) { onDispose { haptics.release() } }
    val active = drag
    LaunchedEffect(order, active, active?.holding) {
        if (active != null && !active.holding) {
            haptics.release()
            active.settle { destination -> latest(order[active.source], destination) }
            drag = null
        }
    }
    LazyColumn(modifier.fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
            val motion = reorderRowMotion(order, active?.source == index, active?.holding == true,
                active?.neighbor(index) ?: 0f) { active?.translation ?: 0f }
            FullPlayerPanelTrack(state.tracks[entry.trackId], motion, artworkId = entry.trackId) {
                val handle = Modifier.pointerInput(order, index, haptics) {
                    var gesture: QueueDrag? = null
                    detectDragGestures(
                        onDragStart = {
                            gesture = if (drag == null) queueDrag(list.layoutInfo, index) else null
                            gesture?.let { drag = it; haptics.grab(index) }
                        },
                        onDragEnd = { gesture?.finish(true) },
                        onDragCancel = { gesture?.finish(false) },
                    ) { change, amount ->
                        change.consume()
                        gesture?.let { haptics.moveTo(it.advance(amount.y)) }
                    }
                }
                QueueGrip(handle, index, order.lastIndex) { latest(entry.id, it) }
                FullPlayerIcon(Art.drawable.ic_ellipsis, R.string.full_player_more) { menu(entry.id) }
            }
        }
    }
}

@Composable
private fun QueueGrip(handle: Modifier, index: Int, last: Int, move: (Int) -> Unit) {
    val up = stringResource(R.string.playback_move_up)
    val down = stringResource(R.string.playback_move_down)
    val accessibility = buildList {
        if (index > 0) add(CustomAccessibilityAction(up) { move(index - 1); true })
        if (index < last) add(CustomAccessibilityAction(down) { move(index + 1); true })
    }
    Box(handle.size(48.dp).semantics { customActions = accessibility }, contentAlignment = Alignment.Center) {
        Icon(painterResource(Art.drawable.ic_grip_vertical), stringResource(R.string.full_player_reorder),
            Modifier.size(20.dp), SoundScapeTheme.colors.textMuted)
    }
}

private fun queueDrag(layout: LazyListLayoutInfo, index: Int): QueueDrag? {
    val rows = layout.visibleItemsInfo
    val source = rows.firstOrNull { it.index == index } ?: return null
    val offsets = rows.associate { row ->
        val adjustment = if (row.index > index) row.size - source.size else 0
        row.index to (row.offset - source.offset + adjustment).toFloat()
    }
    return QueueDrag(index, offsets, (source.size + layout.mainAxisItemSpacing).toFloat())
}

private class QueueDrag(val source: Int, val offsets: Map<Int, Float>, val span: Float) {
    private var distance = 0f
    private var offset by mutableFloatStateOf(0f)
    private var target by mutableStateOf(source)
    private val animation = Animatable(0f)
    private var settling by mutableStateOf(false)
    var holding by mutableStateOf(true)
        private set
    val translation get() = if (settling) animation.value else offset

    fun advance(delta: Float): Int {
        distance += delta
        offset = distance.coerceIn(offsets.values.min(), offsets.values.max())
        target = offsets.minBy { kotlin.math.abs(it.value - offset) }.key
        return target
    }

    fun neighbor(index: Int) = when (index) {
        in (source + 1)..target -> -span
        in target until source -> span
        else -> 0f
    }

    fun finish(commit: Boolean) {
        if (!commit) target = source
        holding = false
    }

    suspend fun settle(move: (Int) -> Unit) {
        animation.snapTo(offset)
        settling = true
        animation.animateTo(offsets.getValue(target), tween(SETTLE_MILLIS))
        if (target != source) {
            move(target)
            // Keep the preview until playback publishes the new order, with a fallback for rejected edits.
            delay(SETTLE_MILLIS.toLong())
        }
    }
}
