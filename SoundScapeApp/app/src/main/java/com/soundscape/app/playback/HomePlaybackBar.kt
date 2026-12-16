package com.soundscape.app.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.PlaybackIssue
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.presentation.media.TrackArtwork
import com.soundscape.app.presentation.R as PresentationR
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID

internal val LocalOpenFullPlayer = compositionLocalOf<(() -> Unit)?> { null }
internal val LocalPlaybackFavorite = compositionLocalOf<HomeFavoriteViewModel?> { null }

@Composable
internal fun HomePlaybackBar(
    model: PlaybackViewModel,
    layout: HomeLayout,
    signIn: () -> Unit,
    onError: suspend () -> Unit,
) {
    val playback by model.state.collectAsStateWithLifecycle()
    val openPlayer = LocalOpenFullPlayer.current
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    val trackId = playback.queue.current?.trackId ?: return
    val metrics = layout.playbackMetrics()
    Surface(modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 4.dp),
        color = SoundScapeTheme.colors.surfaceAlt, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().testTag("home-mini-player")) {
            Row(Modifier.fillMaxWidth().heightIn(min = metrics.rowHeight).padding(end = metrics.actionEnd),
                verticalAlignment = Alignment.CenterVertically) {
                HomePlayingTrack(playback, trackId, openPlayer, { queueOpen = true }, metrics, Modifier.weight(1f))
                HomeFavoriteButton(trackId, signIn, onError, metrics.heartSize)
                HomePlaybackAction(playback, model, metrics.playSize)
            }
            HomeProgress(playback, metrics.progressHeight)
        }
    }
    if (queueOpen) PlaybackQueueSheet(playback, model) { queueOpen = false }
}

private data class HomePlaybackMetrics(
    val rowHeight: Dp,
    val coverSize: Dp,
    val coverStart: Dp,
    val titleGap: Dp,
    val heartSize: Dp,
    val playSize: Dp,
    val progressHeight: Dp,
    val actionEnd: Dp,
)

private fun HomeLayout.playbackMetrics(): HomePlaybackMetrics = when (this) {
    HomeLayout.Portrait -> HomePlaybackMetrics(
        rowHeight = 62.dp, coverSize = 44.dp, coverStart = 13.dp, titleGap = 11.dp,
        heartSize = 20.dp, playSize = 22.dp, progressHeight = 2.dp, actionEnd = 8.dp,
    )
    HomeLayout.Landscape -> HomePlaybackMetrics(
        rowHeight = 45.dp, coverSize = 38.dp, coverStart = 8.dp, titleGap = 9.dp,
        heartSize = 20.dp, playSize = 20.dp, progressHeight = 3.dp, actionEnd = 4.dp,
    )
    HomeLayout.Tablet -> HomePlaybackMetrics(
        rowHeight = 70.dp, coverSize = 54.dp, coverStart = 14.dp, titleGap = 14.dp,
        heartSize = 22.dp, playSize = 22.dp, progressHeight = 2.dp, actionEnd = 8.dp,
    )
}

@Composable
private fun HomePlayingTrack(
    state: PlaybackState,
    id: UUID,
    openPlayer: (() -> Unit)?,
    openQueue: () -> Unit,
    metrics: HomePlaybackMetrics,
    modifier: Modifier,
) {
    val colors = SoundScapeTheme.colors
    val track = state.tracks[id]
    Row(modifier.clickable(
        role = Role.Button,
        onClickLabel = stringResource(if (openPlayer == null) R.string.playback_queue else R.string.full_player_open),
        onClick = openPlayer ?: openQueue,
    )
        .padding(start = metrics.coverStart, end = 6.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Surface(Modifier.size(metrics.coverSize), color = colors.primarySoft, shape = RoundedCornerShape(8.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(PresentationR.drawable.ic_music), null, Modifier.size(20.dp), tint = colors.primary,
                )
                TrackArtwork(id, Modifier.matchParentSize(), RoundedCornerShape(8.dp))
            }
        }
        Column(Modifier.padding(start = metrics.titleGap)) {
            Text(track?.title ?: stringResource(R.string.playback_track), color = colors.text,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val message = state.message()
            val artist = message?.let { stringResource(it) } ?: track?.artist
            if (artist != null) Text(artistLinks(id.takeIf { message == null }, artist, track?.credits.orEmpty()),
                color = colors.textMuted, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun HomeFavoriteButton(
    track: UUID, signIn: () -> Unit, onError: suspend () -> Unit, size: Dp, fullPlayer: Boolean = false,
) {
    val model = LocalPlaybackFavorite.current ?: hiltViewModel<HomeFavoriteViewModel>()
    val favorite = playbackFavoriteControl(model, track, signIn, onError)
    val colors = SoundScapeTheme.colors
    val tint = when {
        !favorite.enabled -> colors.textMuted
        favorite.selected || fullPlayer -> colors.primary
        else -> colors.text
    }
    HomePlaybackButton(
        if (favorite.selected) PresentationR.drawable.ic_ss05_heart_filled
        else PresentationR.drawable.ic_heart,
        favorite.label, size, favorite.enabled, tint, favorite.toggle,
    )
}

internal data class PlaybackFavoriteControl(val selected: Boolean, val enabled: Boolean, val toggle: () -> Unit) {
    val label: Int get() = if (selected) R.string.home_unfavorite else R.string.home_favorite
}

@Composable
internal fun playbackFavoriteControl(
    model: HomeFavoriteViewModel, track: UUID, signIn: () -> Unit, onError: suspend () -> Unit,
): PlaybackFavoriteControl {
    val account by model.account.collectAsStateWithLifecycle()
    val identity by model.identity.collectAsStateWithLifecycle()
    val favorite by model.state.collectAsStateWithLifecycle()
    val key = account?.let { user -> identity?.let { HomeFavoriteKey(user, it, track) } }
    val confirmed = favorite.takeIf { it.key == key }
    val selected = confirmed?.active == true
    LaunchedEffect(model, key) { model.select(key) }
    LaunchedEffect(model) { model.failures.collect { onError() } }
    val enabled = account == null || (confirmed != null && !confirmed.loading)
    return PlaybackFavoriteControl(selected, enabled) {
        if (account == null) signIn() else key?.let(model::toggle)
    }
}

@Composable
private fun HomePlaybackAction(state: PlaybackState, model: PlaybackViewModel, size: Dp) {
    val uriHandler = LocalUriHandler.current
    val external = state.external
    val playing = state.status == PlaybackStatus.PLAYING || state.status == PlaybackStatus.BUFFERING
    val icon = when {
        external != null -> PresentationR.drawable.ic_external_link
        playing -> PresentationR.drawable.ic_pause
        else -> PresentationR.drawable.ic_play
    }
    val label = when {
        external != null -> R.string.playback_external
        playing -> R.string.playback_pause
        else -> R.string.playback_play
    }
    HomePlaybackButton(icon, label, size, enabled = true, tint = SoundScapeTheme.colors.text) {
        if (external == null) model.toggle() else runCatching { uriHandler.openUri(external.uri.toString()) }
    }
}

@Composable
private fun HomePlaybackButton(
    icon: Int,
    label: Int,
    size: Dp,
    enabled: Boolean,
    tint: Color,
    action: () -> Unit,
) {
    Box(
        Modifier.size(48.dp, 44.dp).clickable(enabled = enabled, role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(size), tint = tint)
    }
}

@Composable
private fun HomeProgress(state: PlaybackState, height: Dp) {
    val colors = SoundScapeTheme.colors
    val duration = state.duration?.inWholeMilliseconds?.takeIf { it > 0 }
    val progress = duration?.let { (state.position.inWholeMilliseconds.toFloat() / it).coerceIn(0f, 1f) } ?: 0f
    Box(Modifier.fillMaxWidth().height(height).background(colors.playerTrack)) {
        Box(Modifier.fillMaxWidth(progress).height(height).background(colors.primary))
    }
}

private fun PlaybackState.message() = when (status) {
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
