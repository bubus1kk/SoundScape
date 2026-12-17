package com.soundscape.app.presentation.generation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.haptics.ReorderHaptics
import com.soundscape.app.presentation.reorder.SETTLE_MILLIS
import com.soundscape.app.presentation.reorder.reorderRowMotion
import java.util.UUID
import kotlinx.coroutines.launch

private const val EDGE_ZONE_DP = 56
private const val MAX_SCROLL_DP_PER_SECOND = 620
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val MAX_FRAME_SECONDS = .05f

@Composable
internal fun JourneyStops(state: WorkshopState, model: PlaylistWorkshopViewModel, drag: JourneyDragState) {
    val stops = state.form.stops
    val order = remember(stops) { stops.map { it.id } }
    val spacing = SoundScapeTheme.spacing.space8
    val density = LocalDensity.current
    val gap = with(density) { spacing.roundToPx() }
    val move: (UUID, Int) -> Unit = { id, destination ->
        model.form { form ->
            val from = form.stops.indexOfFirst { it.id == id }
            form.copy(stops = form.stops.reordered(from, destination))
        }
    }

    DisposableEffect(drag) { onDispose(drag::reset) }
    JourneyAutoScroll(drag)
    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        stops.forEachIndexed { index, stop ->
            key(stop.id) {
                val handleEnabled = !state.generating && stops.size > 1
                val handle = reorderHandle(drag, order, index, stop.title, gap, handleEnabled, move)
                GeneratorStop(
                    index, stops.size, stop.title, !state.generating && !drag.active,
                    orderedRowMotion(drag, order, index), handle,
                ) {
                    if (!drag.active) {
                        model.form { form -> form.copy(stops = form.stops.filterNot { it.id == stop.id }) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun orderedRowMotion(drag: JourneyDragState, order: List<UUID>, index: Int): Modifier {
    val id = order[index]
    val lifted = drag.draggedId == id
    val measured = Modifier.onSizeChanged { drag.heights[id] = it.height }
    return reorderRowMotion(order, lifted, drag.holding, drag.neighborOffset(index), measured) { drag.translation }
}

@Composable
internal fun reorderHandle(
    drag: JourneyDragState, order: List<UUID>, index: Int, title: String, gap: Int,
    enabled: Boolean, move: (UUID, Int) -> Unit, longPress: Boolean = true,
    label: String = "Изменить порядок: $title",
): Modifier {
    val scope = rememberCoroutineScope()
    val currentMove by rememberUpdatedState(move)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val id = order[index]
    val actions = Modifier.semantics {
        contentDescription = label
        customActions = if (enabled && !drag.active) buildList {
            if (index > 0) add(CustomAccessibilityAction("Переместить выше") { currentMove(id, index - 1); true })
            if (index < order.lastIndex) {
                add(CustomAccessibilityAction("Переместить ниже") { currentMove(id, index + 1); true })
            }
        } else emptyList()
    }
    if (!enabled) return actions

    return actions.onGloballyPositioned { coordinates = it }.pointerInput(order, index, gap, drag) {
        fun finish(commit: Boolean) {
            scope.launch { drag.finish(id, commit, currentMove) }
        }
        val start: (Offset) -> Unit = { point ->
            coordinates?.takeIf { it.isAttached }?.let {
                drag.begin(order, index, gap, it.localToRoot(point).y, snapToNearest = !longPress)
            }
        }
        val update: (PointerInputChange, Offset) -> Unit = { change, _ ->
            change.consume()
            coordinates?.takeIf { it.isAttached }?.let {
                drag.move(id, it.localToRoot(change.position).y)
            }
        }
        if (longPress) {
            detectDragGesturesAfterLongPress(start, { finish(true) }, { finish(false) }, update)
        } else {
            detectDragGestures(
                onDragStart = { down, _, _ -> start(down.position) },
                onDragEnd = { finish(true) }, onDragCancel = { finish(false) }, onDrag = update,
                orientationLock = null,
            )
        }
    }
}

@Composable
internal fun JourneyAutoScroll(drag: JourneyDragState) {
    val density = LocalDensity.current
    val edge = with(density) { EDGE_ZONE_DP * density.density }
    val speed = with(density) { MAX_SCROLL_DP_PER_SECOND * density.density }
    val holding = drag.holding
    LaunchedEffect(drag, holding, edge, speed) {
        if (!holding) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (drag.holding) {
            val now = withFrameNanos { it }
            drag.scrollAtEdge(edge, speed * ((now - previous) / NANOS_PER_SECOND).coerceAtMost(MAX_FRAME_SECONDS))
            previous = now
        }
    }
}

@Stable
internal class JourneyDragState(private val scroll: ScrollState, private val haptics: ReorderHaptics? = null) {
    val heights = mutableStateMapOf<UUID, Int>()
    var viewportTop = 0f
    var viewportHeight = 0
    private var gesture by mutableStateOf<JourneyGesture?>(null)
    private var finger by mutableFloatStateOf(0f)
    private var settling by mutableStateOf<Animatable<Float, AnimationVector1D>?>(null)

    private var settlingDestination by mutableStateOf<Int?>(null)

    private val previewDestination by derivedStateOf {
        settlingDestination ?: gesture?.destination(translation)
    }

    val active: Boolean get() = gesture != null
    val holding: Boolean get() = active && settling == null
    val draggedId: UUID? get() = gesture?.id
    val translation: Float
        get() = settling?.value ?: gesture?.let {
            it.constrain(finger - it.startFinger + scroll.value - it.startScroll)
        } ?: 0f

    fun begin(order: List<UUID>, index: Int, gap: Int, y: Float, snapToNearest: Boolean = false) {
        if (active) return
        val sizes = order.map { heights[it] ?: return }
        finger = y
        gesture = JourneyGesture(order[index], index, sizes, gap, y, scroll.value, snapToNearest)
        haptics?.grab(index)
    }

    fun move(id: UUID, y: Float) {
        if (holding && id == draggedId) {
            finger = y
            tickTarget()
        }
    }

    fun neighborOffset(index: Int): Float {
        val current = gesture
        val destination = previewDestination
        if (current == null || destination == null) return 0f
        return when {
            index in (current.index + 1)..destination -> -current.span
            index in destination until current.index -> current.span
            else -> 0f
        }
    }

    fun scrollAtEdge(edge: Float, distance: Float) {
        if (!holding || viewportHeight == 0) return
        val above = ((viewportTop + edge - finger) / edge).coerceIn(0f, 1f)
        val below = ((finger - (viewportTop + viewportHeight - edge)) / edge).coerceIn(0f, 1f)
        if (above != below) {
            scroll.dispatchRawDelta(distance * (below - above))
            tickTarget()
        }
    }

    suspend fun finish(id: UUID, commit: Boolean, move: (UUID, Int) -> Unit) {
        val current = gesture?.takeIf { holding && it.id == id } ?: return
        val destination = if (commit) current.destination(translation) else current.index
        val animation = Animatable(translation)
        settlingDestination = destination
        settling = animation
        haptics?.release()
        try {
            animation.animateTo(current.displacementTo(destination), tween(SETTLE_MILLIS))
            if (destination != current.index) move(id, destination)
        } finally {
            reset()
        }
    }

    fun reset() {
        haptics?.release()
        gesture = null
        settling = null
        settlingDestination = null
    }

    private fun tickTarget() {
        previewDestination?.let { haptics?.moveTo(it) }
    }
}

private data class JourneyGesture(
    val id: UUID,
    val index: Int,
    val heights: List<Int>,
    val gap: Int,
    val startFinger: Float,
    val startScroll: Int,
    val snapToNearest: Boolean,
) {
    private val slots = if (snapToNearest) heights.indices.map(::displacementTo) else null

    fun constrain(distance: Float) = slots?.let { distance.coerceIn(it.first(), it.last()) } ?: distance

    val span: Float get() = (heights[index] + gap).toFloat()

    fun displacementTo(destination: Int): Float = if (destination >= index) {
        ((index + 1)..destination).sumOf { heights[it] + gap }.toFloat()
    } else {
        -(destination until index).sumOf { heights[it] + gap }.toFloat()
    }

    fun destination(translation: Float): Int = when {
        slots != null -> slots.indices.minBy { kotlin.math.abs(slots[it] - translation) }
        translation > 0f -> ((index + 1)..heights.lastIndex).lastOrNull {
            translation >= displacementTo(it) + (heights[index] - heights[it]) / 2f
        } ?: index
        translation < 0f -> (0 until index).firstOrNull {
            translation <= displacementTo(it) + (heights[it] - heights[index]) / 2f
        } ?: index
        else -> index
    }
}
