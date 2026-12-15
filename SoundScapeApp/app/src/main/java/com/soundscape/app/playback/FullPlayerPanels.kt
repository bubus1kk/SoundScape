package com.soundscape.app.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.presentation.R as Art
import com.soundscape.app.presentation.media.TrackArtwork

@Composable
internal fun FullPlayerTrackSheet(
    state: PlaybackState, model: FullPlayerDetailsViewModel, openArtist: (() -> Unit)?,
    addPlaylist: () -> Unit, close: () -> Unit,
) {
    val selected = state.queue.current ?: return
    val grant by produceState(false, selected.id, state.status) { value = model.canDownload(selected.id) }
    var details by rememberSaveable(selected.id) { mutableStateOf(false) }
    PlayerActionSheet(state.tracks[selected.trackId] ?: PlaybackTrack(selected.trackId),
        if (details) R.string.full_player_details else R.string.full_player_more,
        close, if (details) ({ details = false }) else null) {
        if (details) {
            val metadata by produceState<TrackMetadata?>(null, selected.trackId) {
                value = model.readTrack(selected.trackId)
            }
            FullPlayerTrackDetails(state, metadata)
        } else {
            FullPlayerMenuRow(Art.drawable.ic_ss05_list_plus, R.string.full_player_add_playlist, addPlaylist)
            FullPlayerMenuRow(Art.drawable.ic_ss05_user_round, R.string.full_player_artist, openArtist)
            FullPlayerMenuRow(Art.drawable.ic_info, R.string.full_player_details) { details = true }
            if (grant) FullPlayerMenuRow(Art.drawable.ic_ss05_download, R.string.full_player_download) {
                close()
                model.download(selected.id)
            }
        }
    }
}

private const val TRACK_WIDTH_FRACTION = 0.4f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerActionSheet(
    track: PlaybackTrack, label: Int, close: () -> Unit, back: (() -> Unit)? = null,
    actions: @Composable () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    ModalBottomSheet(onDismissRequest = close, containerColor = colors.surface,
        sheetMaxWidth = if (landscape) 840.dp else 640.dp,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = colors.text.copy(alpha = 0.42f), shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = { FullPlayerPanelHandle() }) {
        BoxWithConstraints(Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp)) {
            val split = landscape && maxWidth >= 460.dp
            val short = maxHeight < 180.dp
            Column(Modifier.heightIn(min = if (split) 300.dp else 450.dp)) {
                if (!short) FullPlayerPanelHeader(label, close, back)
                val scroll = Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)
                if (split) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(TRACK_WIDTH_FRACTION).verticalScroll(rememberScrollState())) {
                            if (short) FullPlayerPanelHeader(label, close, back)
                            FullPlayerPanelTrack(track)
                        }
                        Column(Modifier.weight(1f - TRACK_WIDTH_FRACTION).then(scroll)) { actions() }
                    }
                } else {
                    Column(Modifier.fillMaxWidth().then(scroll)) {
                        if (short) FullPlayerPanelHeader(label, close, back)
                        FullPlayerPanelTrack(track)
                        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = colors.outline)
                        actions()
                    }
                }
            }
        }
    }
}

@Composable
private fun FullPlayerTrackDetails(state: PlaybackState, metadata: TrackMetadata?) {
    val colors = SoundScapeTheme.colors
    val duration = state.duration?.inWholeMilliseconds?.takeIf { it > 0 } ?: metadata?.durationMs
    val artist = metadata?.artists?.takeIf(String::isNotBlank)
    if (artist != null) Text(artistLinks(metadata.id, artist, metadata.credits),
        color = colors.text, style = SoundScapeTypography.bodyMedium)
    if (duration != null && duration > 0) Text(
        stringResource(R.string.full_player_duration, PlayerPosition(duration, duration).elapsedLabel),
        color = colors.text, style = SoundScapeTypography.bodyMedium,
    )
}

@Composable
internal fun FullPlayerPanelHandle() {
    Box(Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp, 4.dp).background(SoundScapeTheme.colors.outline, CircleShape))
    }
}

@Composable
internal fun FullPlayerPanelHeader(label: Int, close: () -> Unit, back: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (back != null) FullPlayerIcon(Art.drawable.ic_ss03_chevron_left, R.string.full_player_back, action = back)
        Text(stringResource(label), Modifier.weight(1f), color = SoundScapeTheme.colors.text,
            style = SoundScapeTypography.titleMedium)
        FullPlayerIcon(Art.drawable.ic_x, R.string.full_player_panel_close, glyph = 20.dp, action = close)
    }
}

@Composable
internal fun FullPlayerPanelTrack(
    track: PlaybackTrack?, modifier: Modifier = Modifier, artworkId: java.util.UUID? = track?.id,
    actions: @Composable () -> Unit = {},
) {
    val colors = SoundScapeTheme.colors
    Row(modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(48.dp).background(colors.primarySoft, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center) {
            Icon(painterResource(Art.drawable.ic_music), null, Modifier.size(20.dp), colors.primary)
            TrackArtwork(artworkId, Modifier.matchParentSize(), RoundedCornerShape(8.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(track?.title ?: stringResource(R.string.playback_track), color = colors.text,
                style = SoundScapeTypography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            track?.artist?.let { Text(artistLinks(track.id, it, track.credits), color = colors.textMuted,
                style = SoundScapeTypography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        actions()
    }
}

@Composable
internal fun FullPlayerMenuRow(icon: Int, label: Int, action: (() -> Unit)? = null) {
    val colors = SoundScapeTheme.colors
    val tint = if (action == null) colors.textMuted else colors.text
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
        .clickable(enabled = action != null, role = Role.Button) { action?.invoke() }.padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint)
        Text(stringResource(label), color = tint, style = SoundScapeTypography.bodyMedium)
    }
}

@Composable
internal fun FullPlayerSignIn(close: () -> Unit, signIn: () -> Unit, hint: Int = R.string.full_player_sign_in_hint) {
    val colors = SoundScapeTheme.colors
    Dialog(onDismissRequest = close) {
        Surface(shape = RoundedCornerShape(20.dp), color = colors.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(painterResource(Art.drawable.ic_ss03_lock_keyhole), null, Modifier.size(30.dp), colors.primary)
                Text(stringResource(R.string.full_player_sign_in), color = colors.text,
                    style = SoundScapeTypography.titleLarge, textAlign = TextAlign.Center)
                Text(stringResource(hint), color = colors.textMuted,
                    style = SoundScapeTypography.bodyMedium, textAlign = TextAlign.Center)
                Button(onClick = signIn, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp)) { Text(stringResource(R.string.full_player_login)) }
                Text(stringResource(R.string.full_player_cancel), color = colors.textMuted,
                    modifier = Modifier.clickable(role = Role.Button, onClick = close).padding(10.dp))
            }
        }
    }
}
