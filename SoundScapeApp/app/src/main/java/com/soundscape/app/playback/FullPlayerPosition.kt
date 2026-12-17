package com.soundscape.app.playback

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import java.util.UUID
import kotlin.math.roundToLong

private const val MILLIS_PER_SECOND = 1000
private const val SECONDS_PER_MINUTE = 60
private val SeekThumbSize = 12.dp

internal data class PlayerPosition(val elapsedMs: Long, val durationMs: Long?) {
    val fraction: Float
        get() = durationMs?.let { (elapsedMs.toDouble() / it).toFloat().coerceIn(0f, 1f) } ?: 0f

    fun at(fraction: Float): PlayerPosition = copy(
        elapsedMs = durationMs?.let { (fraction.coerceIn(0f, 1f).toDouble() * it).roundToLong() } ?: elapsedMs,
    )

    val elapsedLabel: String get() = elapsedMs.asPlayerTime()
    val remainingLabel: String get() = durationMs?.let { "−${(it - elapsedMs).asPlayerTime()}" } ?: "—:—"
}

private fun Long.asPlayerTime(): String {
    val seconds = coerceAtLeast(0) / MILLIS_PER_SECOND
    return "${seconds / SECONDS_PER_MINUTE}:${(seconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FullPlayerPosition(state: PlaybackState, seek: (UUID, Long) -> Unit, modifier: Modifier = Modifier) {
    val colors = SoundScapeTheme.colors
    val occurrence = state.queue.currentId
    val elapsed = state.position.inWholeMilliseconds.coerceAtLeast(0)
    val duration = state.duration?.inWholeMilliseconds?.takeIf { it > 0 }
    val enabled = occurrence != null && duration != null && state.external == null &&
        state.status !in setOf(PlaybackStatus.IDLE, PlaybackStatus.FAILED)
    var pending by remember(occurrence, duration, enabled) { mutableStateOf<Float?>(null) }
    val actual = PlayerPosition(elapsed, duration)
    val position = pending?.let(actual::at) ?: actual
    val label = stringResource(R.string.full_player_seek)
    val active = if (enabled) colors.primary else colors.outline
    Column(modifier.fillMaxWidth()) {
        Slider(
            value = position.fraction,
            onValueChange = { pending = it },
            onValueChangeFinished = {
                if (enabled && occurrence != null) {
                    pending?.let { seek(occurrence, actual.at(it).elapsedMs) }
                }
                pending = null
            },
            modifier = Modifier.fillMaxWidth().height(32.dp).semantics { contentDescription = label },
            enabled = enabled,
            thumb = {
                Box(Modifier.size(SeekThumbSize).then(
                    if (enabled) Modifier.background(active, CircleShape) else Modifier,
                ))
            },
            track = {
                Canvas(Modifier.fillMaxWidth().height(SeekThumbSize)) {
                    val start = Offset(0f, center.y)
                    val width = 3.dp.toPx()
                    drawLine(colors.playerTrack, start, Offset(size.width, center.y), width, StrokeCap.Round)
                    drawLine(active, start, Offset(size.width * position.fraction, center.y), width, StrokeCap.Round)
                }
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (occurrence == null) "—:—" else position.elapsedLabel,
                color = colors.textMuted, style = SoundScapeTypography.bodySmall)
            Text(position.remainingLabel, color = colors.textMuted, style = SoundScapeTypography.bodySmall)
        }
    }
}
