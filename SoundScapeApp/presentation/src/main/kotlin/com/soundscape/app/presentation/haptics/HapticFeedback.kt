package com.soundscape.app.presentation.haptics

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

enum class HapticEffect { Light, Selection, Medium, Success }

fun interface HapticFeedbackController {
    suspend fun play(effect: HapticEffect)

    companion object {
        val None = HapticFeedbackController {}
    }
}

val LocalHapticFeedbackController = staticCompositionLocalOf { HapticFeedbackController.None }

@Composable
fun rememberHapticAction(): (HapticEffect) -> Unit {
    val controller = rememberUpdatedState(LocalHapticFeedbackController.current)
    val scope = rememberCoroutineScope()
    return remember(scope) {
        { effect -> scope.launch(start = CoroutineStart.UNDISPATCHED) { controller.value.play(effect) } }
    }
}

@Composable
fun rememberReorderHaptics(): ReorderHaptics {
    val play = rememberHapticAction()
    return remember(play) { ReorderHaptics(play, SystemClock::uptimeMillis) }
}

/** Tracks a single drag's target and limits feedback when the pointer crosses boundaries quickly. */
class ReorderHaptics(private val play: (HapticEffect) -> Unit, private val now: () -> Long) {
    private var target: Int? = null
    private var lastTick: Long? = null

    fun grab(position: Int) {
        target = position
        lastTick = now()
        play(HapticEffect.Light)
    }

    fun moveTo(position: Int) {
        if (target == null || target == position) return
        target = position
        val time = now()
        val previous = lastTick
        if (previous == null || time - previous >= MIN_INTERVAL_MS) {
            lastTick = time
            play(HapticEffect.Selection)
        }
    }

    fun release() {
        target = null
    }

    private companion object {
        const val MIN_INTERVAL_MS = 60L
    }
}
