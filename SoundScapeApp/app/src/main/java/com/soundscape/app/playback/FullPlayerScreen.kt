package com.soundscape.app.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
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
import com.soundscape.app.presentation.media.TrackArtwork
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.R as Art
import java.util.UUID

private const val COMPACT_CONTENT_HEIGHT_DP = 470
private const val NARROW_LANDSCAPE_DP = 420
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
    val openSource: (() -> Unit)? = null,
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
    BoxWithConstraints(
        Modifier.fillMaxSize().background(colors.background).navigationBarsPadding().testTag("full-player"),
    ) {
        val wide = layout == HomeLayout.Landscape || (layout == HomeLayout.Tablet && maxWidth > maxHeight)
        val compact = wide || maxHeight < COMPACT_CONTENT_HEIGHT_DP.dp
        val narrow = maxWidth < NARROW_LANDSCAPE_DP.dp
        val bottomSpace = playerBottomSpace(layout, compact, maxHeight)
        val controlsGap = if (layout == HomeLayout.Portrait) (maxHeight - 660.dp).coerceIn(0.dp, 24.dp) else 0.dp
        val phoneCoverLimit = minOf(320.dp, maxWidth - 56.dp)
        Column(Modifier.fillMaxSize().padding(bottom = bottomSpace)) {
            FullPlayerHeader(ui, actions, compact)
            if (wide) {
                val tablet = layout == HomeLayout.Tablet
                val gutter = if (narrow) 8.dp else 12.dp
                Row(Modifier.fillMaxSize().padding(horizontal = gutter),
                    horizontalArrangement = Arrangement.spacedBy(gutter)) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        FullPlayerCover(ui.state, Modifier.weight(1f).fillMaxWidth(), 246.dp)
                        FullPlayerFeedback(ui, actions, compact)
                        if (!tablet) FullPlayerFooter(ui, actions)
                    }
                    FullPlayerControls(ui.state, actions, compact, favorite,
                        Modifier.weight(if (narrow) NARROW_PLAYER_WEIGHT else 2f).fillMaxHeight()) {
                        if (tablet) FullPlayerFooter(ui, actions)
                    }
                }
            } else {
                val tablet = layout == HomeLayout.Tablet
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val coverLimit = if (tablet) 420.dp else phoneCoverLimit
                    FullPlayerCover(ui.state, Modifier.weight(1f).fillMaxWidth(), coverLimit)
                    Column(Modifier.widthIn(max = if (tablet) 750.dp else 600.dp).fillMaxWidth()) {
                        FullPlayerControls(ui.state, actions, compact, favorite, Modifier.fillMaxWidth())
                        FullPlayerFeedback(ui, actions, compact)
                        Spacer(Modifier.height(controlsGap))
                        FullPlayerFooter(ui, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun FullPlayerCover(state: PlaybackState, modifier: Modifier, limit: Dp) {
    // Measured after the unweighted controls: the artwork takes only the remaining space.
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val size = minOf(maxWidth, maxHeight, limit)
        if (size > 0.dp) PlayerArtwork(state, Modifier.size(size))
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
            val open = actions.openSource
            val sourceAction = if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open)
            Text(ui.origin, modifier = sourceAction, color = colors.text, style = SoundScapeTypography.bodyMedium,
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
        if (track != null) TrackArtwork(track, Modifier.matchParentSize(), RoundedCornerShape(16.dp))
    }
}

@Composable
private fun FullPlayerControls(
    state: PlaybackState, actions: FullPlayerActions, compact: Boolean,
    favorite: @Composable (UUID) -> Unit, modifier: Modifier,
    footer: @Composable () -> Unit = {},
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 8.dp, Alignment.CenterVertically),
    ) {
        FullPlayerTrack(state, compact, favorite)
        FullPlayerPosition(state, actions.seek)
        FullPlayerTransport(state, actions, compact, adaptive = true)
        footer()
    }
}

@Composable
private fun FullPlayerFeedback(ui: FullPlayerUi, actions: FullPlayerActions, compact: Boolean) {
    val showCached = ui.offline && ui.cached && ui.state.status != PlaybackStatus.FAILED
    if (showCached) {
        Text(stringResource(R.string.full_player_cached), Modifier.fillMaxWidth(),
            color = SoundScapeTheme.colors.success, style = SoundScapeTypography.bodySmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    FullPlayerStatus(ui, actions, compact)
}

@Composable
private fun FullPlayerTrack(state: PlaybackState, compact: Boolean, favorite: @Composable (UUID) -> Unit) {
    val colors = SoundScapeTheme.colors
    val id = state.queue.current?.trackId
    val track = state.tracks[id]
    val loading = state.status == PlaybackStatus.BUFFERING && track?.title == null
    Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 56.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (loading) {
                Box(Modifier.fillMaxWidth(TITLE_SKELETON_FRACTION).height(20.dp)
                    .background(colors.playerTrack, RoundedCornerShape(7.dp)))
                Box(Modifier.fillMaxWidth(ARTIST_SKELETON_FRACTION).height(13.dp)
                    .background(colors.playerTrack, RoundedCornerShape(7.dp)))
            } else {
                Text(track?.title ?: stringResource(if (id == null) R.string.full_player_empty_title
                    else R.string.playback_track), color = colors.text, style = SoundScapeTypography.titleLarge,
                    maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                val artist = track?.artist ?: if (id == null) stringResource(R.string.full_player_empty_hint) else null
                artist?.let { Text(artistLinks(id, it, track?.credits.orEmpty()),
                    color = colors.textMuted, style = SoundScapeTypography.bodyMedium,
                    maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis) }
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

private fun playerBottomSpace(layout: HomeLayout, compact: Boolean, height: Dp) = when {
    compact -> 0.dp
    layout == HomeLayout.Tablet -> 64.dp
    else -> (height - 560.dp).coerceIn(0.dp, 36.dp)
}

private const val NARROW_PLAYER_WEIGHT = 3f
