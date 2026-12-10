package com.soundscape.app.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.RepeatMode
import com.soundscape.app.presentation.R as Art

@Composable
internal fun FullPlayerTransport(
    state: PlaybackState, actions: FullPlayerActions, compact: Boolean, adaptive: Boolean,
) {
    val queue = state.queue
    val hasTrack = queue.current != null
    val shuffled = queue.shuffleOrder != null
    val repeated = queue.repeat
    Row(Modifier.widthIn(max = if (adaptive) 370.dp else 600.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        FullPlayerIcon(Art.drawable.ic_ss03_shuffle,
            if (shuffled) R.string.playback_shuffle_on else R.string.playback_shuffle_off,
            enabled = hasTrack, selected = shuffled, action = actions.shuffle)
        FullPlayerIcon(Art.drawable.ic_ss05_skip_back, R.string.playback_previous,
            enabled = queue.previous() != null) { actions.skip(false) }
        FullPlayerPlayPause(state, compact, actions.toggle)
        FullPlayerIcon(Art.drawable.ic_ss05_skip_forward, R.string.playback_next,
            enabled = queue.advance() != null) { actions.skip(true) }
        FullPlayerIcon(if (repeated == RepeatMode.ONE) Art.drawable.ic_ss05_repeat_1 else Art.drawable.ic_ss05_repeat,
            repeated.label(), enabled = hasTrack, selected = repeated != RepeatMode.OFF, action = actions.repeat)
    }
}

private fun RepeatMode.label(): Int = when (this) {
    RepeatMode.OFF -> R.string.playback_repeat_off
    RepeatMode.ONE -> R.string.playback_repeat_one
    RepeatMode.ALL -> R.string.playback_repeat_all
}

@Composable
private fun FullPlayerPlayPause(state: PlaybackState, compact: Boolean, toggle: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val playing = state.status == PlaybackStatus.PLAYING || state.status == PlaybackStatus.BUFFERING
    val enabled = state.queue.current != null && state.external == null && state.status != PlaybackStatus.FAILED
    Box(Modifier.size(if (compact) 56.dp else 64.dp)
        .background(if (enabled) colors.primary else colors.playerTrack, CircleShape)
        .clickable(enabled = enabled, role = Role.Button, onClick = toggle), contentAlignment = Alignment.Center) {
        Icon(painterResource(if (playing) Art.drawable.ic_ss03_pause_filled else Art.drawable.ic_ss03_play_filled),
            stringResource(if (playing) R.string.playback_pause else R.string.playback_play),
            Modifier.size(23.dp), colors.onPrimary)
    }
}

@Composable
internal fun FullPlayerFooter(ui: FullPlayerUi, actions: FullPlayerActions, compact: Boolean) {
    val notice = ui.notice()
    if (notice != null) {
        Spacer(Modifier.height(if (compact) 4.dp else 14.dp))
        FullPlayerNotice(notice, actions)
    }
    Spacer(Modifier.height(if (compact) 18.dp else if (notice == null) 64.dp else 7.dp))
    val colors = SoundScapeTheme.colors
    val output = actions.output
    val tint = if (output == null) colors.outline else colors.text
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = output != null, role = Role.Button) { output?.invoke() }
            .padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(Art.drawable.ic_ss05_speaker), stringResource(R.string.full_player_output),
                Modifier.size(22.dp), tint)
            Text(ui.device, color = tint, style = SoundScapeTypography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FullPlayerIcon(Art.drawable.ic_list_music, R.string.playback_queue, action = actions.queue)
    }
    Spacer(Modifier.height(18.dp))
}

private enum class PlayerNotice(val label: Int, val glyph: Int) {
    External(R.string.full_player_external_hint, Art.drawable.ic_external_link),
    Offline(R.string.full_player_offline_hint, Art.drawable.ic_offline),
    StreamFailed(R.string.full_player_failed, Art.drawable.ic_alert),
    Loading(R.string.full_player_loading, Art.drawable.ic_ss03_loader_circle),
    Buffering(R.string.full_player_buffering, Art.drawable.ic_ss03_loader_circle),
}

private fun FullPlayerUi.notice() = when {
    state.external != null -> PlayerNotice.External
    state.status == PlaybackStatus.FAILED -> if (offline && !cached) PlayerNotice.Offline else PlayerNotice.StreamFailed
    state.status == PlaybackStatus.BUFFERING && state.duration == null -> PlayerNotice.Loading
    state.status == PlaybackStatus.BUFFERING -> PlayerNotice.Buffering
    else -> null
}

@Composable
private fun FullPlayerNotice(notice: PlayerNotice, actions: FullPlayerActions) {
    val colors = SoundScapeTheme.colors
    val failed = notice == PlayerNotice.StreamFailed || notice == PlayerNotice.Offline
    Row(Modifier.fillMaxWidth().background(if (failed) colors.danger.copy(alpha = 0.09f) else colors.surfaceAlt,
        RoundedCornerShape(10.dp)).padding(start = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(notice.glyph), null, Modifier.size(20.dp), if (failed) colors.danger else colors.primary)
        Text(stringResource(notice.label), Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 10.dp),
            color = colors.text, style = SoundScapeTypography.bodySmall)
        when (notice) {
            PlayerNotice.External -> FullPlayerIcon(Art.drawable.ic_external_link, R.string.playback_external,
                action = actions.external)
            PlayerNotice.StreamFailed -> FullPlayerIcon(Art.drawable.ic_refresh_cw, R.string.full_player_retry,
                selected = true, glyph = 20.dp, action = actions.toggle)
            else -> Unit
        }
    }
}
