package com.soundscape.app.playback

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.RepeatMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackQueueSheet(state: PlaybackState, model: PlaybackViewModel, close: () -> Unit) {
    QueuePanel(close) { LegacyQueueContent(state, model) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueuePanel(close: () -> Unit, fullPlayer: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    if (fullPlayer) {
        val colors = SoundScapeTheme.colors
        ModalBottomSheet(onDismissRequest = close, containerColor = colors.surface,
            scrimColor = colors.text.copy(alpha = 0.42f), shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            dragHandle = { FullPlayerPanelHandle() }, content = content)
    } else {
        ModalBottomSheet(onDismissRequest = close, content = content)
    }
}

@Composable
private fun LegacyQueueContent(state: PlaybackState, model: PlaybackViewModel) {
    val queue = state.queue
    val entriesById = queue.entries.associateBy { it.id }
    val ordered = queue.shuffleOrder?.map(entriesById::getValue) ?: queue.entries
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            QueueControls(state, model)
            LazyColumn {
                itemsIndexed(ordered, key = { _, entry -> entry.id }) { index, entry ->
                    Column {
                        TextButton({ model.select(entry.id) }) {
                            val title = state.tracks[entry.trackId]?.title ?: stringResource(R.string.playback_track)
                            Text(title, color = if (entry.id == queue.currentId) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                        }
                        Row {
                            TextButton({ model.edit { move(entry.id, index - 1) } }, enabled = index > 0) {
                                Text(stringResource(R.string.playback_move_up))
                            }
                            TextButton(
                                onClick = { model.edit { move(entry.id, index + 1) } },
                                enabled = index < ordered.lastIndex,
                            ) {
                                Text(stringResource(R.string.playback_move_down))
                            }
                            TextButton({ model.edit { remove(entry.id) } }) {
                                Text(stringResource(R.string.playback_remove))
                            }
                        }
                    }
                }
            }
    }
}

@Composable
private fun QueueControls(state: PlaybackState, model: PlaybackViewModel) {
    val queue = state.queue
    val duration = state.duration?.inWholeMilliseconds?.takeIf { it > 0 }
    var seeking by remember(queue.currentId) { mutableStateOf<Float?>(null) }
    if (duration != null) {
        val ratio = (state.position.inWholeMilliseconds.toDouble() / duration).toFloat().coerceIn(0f, 1f)
        Slider(value = seeking ?: ratio, onValueChange = { seeking = it }, onValueChangeFinished = {
            seeking?.let { model.seek((it * duration).toLong()) }
            seeking = null
        })
    }
    Row {
        TextButton({ model.skip(false) }, enabled = queue.previous() != null) {
            Text(stringResource(R.string.playback_previous))
        }
        TextButton({ model.skip(true) }, enabled = queue.advance() != null) {
            Text(stringResource(R.string.playback_next))
        }
    }
    Row {
        val shuffle = if (queue.shuffleOrder == null) R.string.playback_shuffle_off else R.string.playback_shuffle_on
        TextButton(model::shuffle, Modifier.weight(1f)) { Text(stringResource(shuffle)) }
        val repeat = when (queue.repeat) {
            RepeatMode.OFF -> R.string.playback_repeat_off
            RepeatMode.ONE -> R.string.playback_repeat_one
            RepeatMode.ALL -> R.string.playback_repeat_all
        }
        TextButton(model::repeat, Modifier.weight(1f)) { Text(stringResource(repeat)) }
    }
}
