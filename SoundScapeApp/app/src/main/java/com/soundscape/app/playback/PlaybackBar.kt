package com.soundscape.app.playback

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.PlaybackIssue
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.RepeatMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme

@Composable
internal fun PlaybackBar(model: PlaybackViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val openPlayer = LocalOpenFullPlayer.current
    val openLabel = stringResource(R.string.full_player_open)
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    if (state.queue.entries.isEmpty()) return
    val track = state.tracks[state.queue.current?.trackId]
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).then(
                    if (openPlayer == null) Modifier else Modifier.clickable(
                        role = Role.Button, onClickLabel = openLabel, onClick = openPlayer,
                    ),
                )) {
                    Text(track?.title ?: stringResource(R.string.playback_track), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    val skipped = state.skippedExternal.takeIf { it > 0 }?.let {
                        pluralStringResource(R.plurals.playback_external_skipped, it, it)
                    }
                    val message = state.message()?.let { stringResource(it) } ?: skipped ?: track?.artist
                    if (message != null) Text(message, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall)
                }
                PlaybackAction(state, model)
                TextButton({ queueOpen = true }) { Text(stringResource(R.string.playback_queue)) }
            }
        }
    }
    if (queueOpen) PlaybackQueueSheet(state, model) { queueOpen = false }
}

@Composable
private fun PlaybackAction(state: PlaybackState, model: PlaybackViewModel) {
    val external = state.external
    if (external != null) {
        val uriHandler = LocalUriHandler.current
        TextButton({ runCatching { uriHandler.openUri(external.uri.toString()) } }) {
            Text(stringResource(R.string.playback_external))
        }
    } else {
        val requested = state.status == PlaybackStatus.PLAYING || state.status == PlaybackStatus.BUFFERING
        TextButton(model::toggle) {
            Text(stringResource(if (requested) R.string.playback_pause else R.string.playback_play))
        }
    }
}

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

internal fun PlaybackState.message() = when (status) {
    PlaybackStatus.BUFFERING -> R.string.playback_loading
    PlaybackStatus.ENDED -> R.string.playback_finished
    PlaybackStatus.FAILED -> when (issue) {
        PlaybackIssue.AUDIO_FOCUS -> R.string.playback_focus
        PlaybackIssue.SERVICE -> R.string.playback_service
        PlaybackIssue.DECODING, PlaybackIssue.FORMAT -> R.string.playback_decoder
        else -> when (error) {
            DomainError.Network, DomainError.Timeout -> R.string.playback_network
            is DomainError.RateLimited -> R.string.playback_rate_limit
            else -> R.string.playback_unavailable
        }
    }
    else -> null
}
