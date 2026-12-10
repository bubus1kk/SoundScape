package com.soundscape.app.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.R as Art
import java.util.UUID

private const val TABLET_TOP_SPACE = 0.152f
private const val TITLE_SKELETON_FRACTION = 0.65f
private const val ARTIST_SKELETON_FRACTION = 0.43f

internal data class FullPlayerActions(
    val close: () -> Unit,
    val more: () -> Unit,
    val toggle: () -> Unit,
    val skip: (Boolean) -> Unit,
    val seek: (UUID, Long) -> Unit,
    val shuffle: () -> Unit,
    val repeat: () -> Unit,
    val queue: () -> Unit,
    val output: (() -> Unit)?,
    val external: () -> Unit,
)

internal data class FullPlayerUi(
    val state: PlaybackState,
    val origin: String,
    val device: String,
    val offline: Boolean,
    val cached: Boolean,
)

@Composable
internal fun FullPlayerScreen(
    ui: FullPlayerUi, layout: HomeLayout, actions: FullPlayerActions, favorite: @Composable (UUID) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxSize().background(colors.background).navigationBarsPadding().testTag("full-player")) {
        FullPlayerHeader(ui, actions, layout == HomeLayout.Landscape)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val height = maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (layout == HomeLayout.Landscape) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 13.dp),
                        horizontalArrangement = Arrangement.spacedBy(25.dp)) {
                        PlayerArtwork(ui.state, Modifier.size((height - 44.dp).coerceIn(112.dp, 246.dp)))
                        FullPlayerControls(ui, actions, layout, favorite, Modifier.weight(1f))
                    }
                } else {
                    val tablet = layout == HomeLayout.Tablet
                    val cover = if (tablet) 420.dp else 344.dp
                    Spacer(Modifier.height(if (tablet) (height * TABLET_TOP_SPACE).coerceAtLeast(24.dp) else 24.dp))
                    PlayerArtwork(ui.state,
                        Modifier.padding(horizontal = 24.dp).widthIn(max = cover).fillMaxWidth().aspectRatio(1f))
                    Spacer(Modifier.height(20.dp))
                    FullPlayerControls(ui, actions, layout, favorite,
                        Modifier.widthIn(max = if (tablet) 750.dp else 600.dp).fillMaxWidth()
                            .padding(horizontal = 24.dp))
                }
            }
        }
    }
}

@Composable
private fun FullPlayerHeader(ui: FullPlayerUi, actions: FullPlayerActions, compact: Boolean) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 56.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        FullPlayerIcon(Art.drawable.ic_chevron_down, R.string.full_player_collapse, action = actions.close)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.full_player_source), color = colors.textMuted,
                style = SoundScapeTypography.labelSmall, textAlign = TextAlign.Center)
            Text(ui.origin, color = colors.text, style = SoundScapeTypography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FullPlayerIcon(Art.drawable.ic_ellipsis, R.string.full_player_more,
            enabled = ui.state.queue.current != null, action = actions.more)
    }
}

@Composable
internal fun PlayerArtwork(state: PlaybackState, modifier: Modifier) {
    val colors = SoundScapeTheme.colors
    val track = state.queue.current?.trackId
    val empty = track == null
    val loading = state.status == PlaybackStatus.BUFFERING && state.tracks[track]?.title == null
    Box(modifier.background(if (loading) colors.playerTrack else colors.primarySoft, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center) {
        if (!loading) {
            Icon(painterResource(if (empty) Art.drawable.ic_headphones else Art.drawable.ic_music),
                contentDescription = null, modifier = Modifier.size(50.dp), tint = colors.primary)
        }
    }
}

@Composable
private fun FullPlayerControls(
    ui: FullPlayerUi, actions: FullPlayerActions, layout: HomeLayout,
    favorite: @Composable (UUID) -> Unit, modifier: Modifier,
) {
    val compact = layout == HomeLayout.Landscape
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        FullPlayerTrack(ui.state, favorite)
        val showCached = ui.offline && ui.cached && ui.state.status != PlaybackStatus.FAILED
        if (showCached) {
            Text(stringResource(R.string.full_player_cached), Modifier.fillMaxWidth(),
                color = SoundScapeTheme.colors.success, style = SoundScapeTypography.bodySmall)
        }
        if (!showCached || compact) Spacer(Modifier.height(if (compact) 13.dp else 10.dp))
        FullPlayerPosition(ui.state, actions.seek)
        Spacer(Modifier.height(if (compact) 14.dp else 29.dp))
        FullPlayerTransport(ui.state, actions, compact, layout != HomeLayout.Portrait)
        FullPlayerFooter(ui, actions, compact)
    }
}

@Composable
private fun FullPlayerTrack(state: PlaybackState, favorite: @Composable (UUID) -> Unit) {
    val colors = SoundScapeTheme.colors
    val id = state.queue.current?.trackId
    val track = state.tracks[id]
    val loading = state.status == PlaybackStatus.BUFFERING && track?.title == null
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (loading) {
                Box(Modifier.fillMaxWidth(TITLE_SKELETON_FRACTION).height(20.dp)
                    .background(colors.playerTrack, RoundedCornerShape(7.dp)))
                Box(Modifier.fillMaxWidth(ARTIST_SKELETON_FRACTION).height(13.dp)
                    .background(colors.playerTrack, RoundedCornerShape(7.dp)))
            } else {
                Text(track?.title ?: stringResource(if (id == null) R.string.full_player_empty_title
                    else R.string.playback_track), color = colors.text, style = SoundScapeTypography.titleLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val artist = track?.artist ?: if (id == null) stringResource(R.string.full_player_empty_hint) else null
                artist?.let { Text(it, color = colors.textMuted, style = SoundScapeTypography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (id != null && !loading) favorite(id)
    }
}

@Composable
internal fun FullPlayerIcon(
    icon: Int, label: Int, modifier: Modifier = Modifier, enabled: Boolean = true,
    selected: Boolean = false, glyph: Dp = 24.dp, action: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val tint = when {
        !enabled -> colors.outline
        selected -> colors.primary
        else -> colors.text
    }
    Box(modifier.size(48.dp).clickable(enabled = enabled, role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(glyph), tint)
    }
}
