package com.soundscape.app.playback

import com.soundscape.app.presentation.haptics.rememberReorderHaptics

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.presentation.R as Art
import java.util.UUID
import kotlin.math.roundToInt

private const val MAX_QUEUE_HEIGHT = 0.85f
private val queueRowStep = 74.dp

internal fun PlaybackState.activeOrder(): List<QueueEntry> {
    val byId = queue.entries.associateBy(QueueEntry::id)
    return queue.shuffleOrder?.mapNotNull(byId::get) ?: queue.entries
}

@Composable
internal fun FullPlayerQueue(
    state: PlaybackState, model: PlaybackViewModel, close: () -> Unit,
    signIn: () -> Unit, onError: suspend () -> Unit,
) {
    var menu by remember { mutableStateOf<UUID?>(null) }
    val ordered = state.activeOrder()
    val current = state.queue.current
    val first = ordered.indexOfFirst { it.id == current?.id } + 1
    val selected = ordered.firstOrNull { it.id == menu }
    QueuePanel(close, fullPlayer = true) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth().height((maxHeight * MAX_QUEUE_HEIGHT).coerceAtMost(615.dp))) {
                if (selected == null) {
                    FullPlayerPanelHeader(R.string.full_player_queue_title, close)
                    FullPlayerQueueList(state, model, ordered, first) { menu = it }
                } else {
                    val actions = QueueMenuActions(close, { menu = null }, signIn, onError)
                    FullPlayerQueueMenu(state, ordered, first, selected, model, actions)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.FullPlayerQueueList(
    state: PlaybackState, model: PlaybackViewModel, ordered: List<QueueEntry>, first: Int, menu: (UUID) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    state.queue.current?.let { current ->
        QueueHeading(R.string.full_player_queue_now)
        FullPlayerPanelTrack(state.tracks[current.trackId]) {
            FullPlayerIcon(Art.drawable.ic_ellipsis, R.string.full_player_more) { menu(current.id) }
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = colors.outline)
    }
    QueueHeading(R.string.full_player_queue_next)
    if (first >= ordered.size) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(painterResource(Art.drawable.ic_list_music), null, Modifier.size(24.dp), colors.textMuted)
                Text(stringResource(R.string.full_player_queue_empty), color = colors.text,
                    style = SoundScapeTypography.titleMedium)
            }
        }
    } else {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(ordered.drop(first), key = { _, entry -> entry.id }) { relativeIndex, entry ->
                val index = first + relativeIndex
                FullPlayerPanelTrack(state.tracks[entry.trackId]) {
                    QueueGrip(index, first, ordered.lastIndex) { target -> model.edit { move(entry.id, target) } }
                    FullPlayerIcon(Art.drawable.ic_ellipsis, R.string.full_player_more) { menu(entry.id) }
                }
            }
        }
    }
}

@Composable
private fun QueueHeading(label: Int) {
    Text(stringResource(label), Modifier.padding(top = 8.dp, bottom = 6.dp),
        color = SoundScapeTheme.colors.textMuted, style = SoundScapeTypography.labelSmall)
}

@Composable
private fun QueueGrip(index: Int, first: Int, last: Int, move: (Int) -> Unit) {
    val rowHeight = with(LocalDensity.current) { queueRowStep.toPx() }
    val latest by rememberUpdatedState(move)
    val up = stringResource(R.string.playback_move_up)
    val down = stringResource(R.string.playback_move_down)
    val haptics = rememberReorderHaptics()
    val accessibility = buildList {
        if (index > first) add(CustomAccessibilityAction(up) { latest(index - 1); true })
        if (index < last) add(CustomAccessibilityAction(down) { latest(index + 1); true })
    }
    Box(Modifier.size(48.dp).semantics { customActions = accessibility }
        .pointerInput(index, first, last, rowHeight, haptics) {
            var delta = 0f
            fun target() = (index + (delta / rowHeight).roundToInt()).coerceIn(first, last)
            detectDragGestures(onDragStart = {
                delta = 0f
                haptics.grab(index)
            }, onDragEnd = {
                val destination = target()
                haptics.release()
                if (destination != index) latest(destination)
            }, onDragCancel = haptics::release) { change, amount ->
                change.consume()
                delta += amount.y
                haptics.moveTo(target())
            }
        }, contentAlignment = Alignment.Center) {
        Icon(painterResource(Art.drawable.ic_grip_vertical), stringResource(R.string.full_player_reorder),
            Modifier.size(20.dp), SoundScapeTheme.colors.textMuted)
    }
}

private data class QueueMenuActions(
    val close: () -> Unit, val back: () -> Unit, val signIn: () -> Unit, val onError: suspend () -> Unit,
)

@Composable
private fun FullPlayerQueueMenu(
    state: PlaybackState, ordered: List<QueueEntry>, first: Int, selected: QueueEntry,
    model: PlaybackViewModel, actions: QueueMenuActions,
) {
    FullPlayerPanelHeader(R.string.full_player_more, actions.close, actions.back)
    FullPlayerPanelTrack(state.tracks[selected.trackId])
    HorizontalDivider(Modifier.padding(vertical = 12.dp), color = SoundScapeTheme.colors.outline)
    val current = state.queue.currentId == selected.id
    val favorite = if (current) LocalPlaybackFavorite.current ?: hiltViewModel<HomeFavoriteViewModel>()
        else hiltViewModel<HomeFavoriteViewModel>(key = "ss05-queue-favorite")
    val heart = playbackFavoriteControl(favorite, selected.trackId, actions.signIn, actions.onError)
    LazyColumn {
        if (!current) item {
            FullPlayerMenuRow(Art.drawable.ic_play, R.string.full_player_queue_play) { model.select(selected.id) }
            FullPlayerMenuRow(Art.drawable.ic_ss05_list_plus, R.string.full_player_queue_play_next) {
                model.edit { move(selected.id, first) }
                actions.back()
            }
            FullPlayerMenuRow(Art.drawable.ic_ss05_list_end, R.string.full_player_queue_move_last) {
                model.edit { move(selected.id, ordered.lastIndex) }
                actions.back()
            }
        }
        item {
            FullPlayerMenuRow(Art.drawable.ic_heart, heart.label, heart.toggle.takeIf { heart.enabled })
            FullPlayerMenuRow(Art.drawable.ic_ss05_disc_3, R.string.full_player_album)
            FullPlayerMenuRow(Art.drawable.ic_ss05_user_round, R.string.full_player_artist)
        }
        if (!current) item {
            FullPlayerMenuRow(Art.drawable.ic_trash_2, R.string.playback_remove) {
                model.edit { remove(selected.id) }
                actions.back()
            }
        }
    }
}
