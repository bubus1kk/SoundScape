package com.soundscape.app.presentation.playlist

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.media.TrackArtwork
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.library.LibraryMenuDialog
import com.soundscape.app.presentation.library.LibraryMenuOption

@Composable
internal fun PlaylistToolbar(
    content: PlaylistViewerContent,
    controls: PlaylistViewerControls,
    actions: PlaylistViewerActions,
    layout: HomeLayout,
    modifier: Modifier = Modifier,
) {
    val colors = SoundScapeTheme.colors
    val portrait = layout == HomeLayout.Portrait
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Surface(shape = CircleShape, color = colors.surface, border = BorderStroke(1.dp, colors.outline)) {
            Row(Modifier.padding(end = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PlaylistIconButton(if (portrait) R.drawable.ic_ss02_share_2 else R.drawable.ic_external_link,
                    stringResource(R.string.playlist_viewer_share), {}, enabled = false)
                PlaylistPrimarySocial(content, controls, actions, portrait)
                PlaylistMore(content, controls, actions, portrait)
            }
        }
        if (layout != HomeLayout.Landscape) {
            val enabled = controls.playback && content.playable.isNotEmpty()
            val shuffleState = if (controls.shuffling) {
                val description = stringResource(R.string.playlist_viewer_shuffling)
                Modifier.semantics { stateDescription = description }
            } else Modifier
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PlaylistIconButton(R.drawable.ic_ss03_shuffle, stringResource(R.string.playlist_viewer_shuffle),
                    actions.shuffle, shuffleState, enabled = enabled,
                    tint = if (controls.shuffling) colors.primary else colors.textMuted)
                val play = if (controls.playing) R.string.playlist_viewer_pause else R.string.playlist_viewer_play
                val icon = if (controls.playing) R.drawable.ic_ss03_pause_filled else R.drawable.ic_ss03_play_filled
                PlaylistIconButton(icon, stringResource(play), actions.play, enabled = enabled,
                    tint = colors.onPrimary, fill = if (enabled) colors.primary else colors.playerTrack, size = 24.dp)
            }
        }
    }
}

@Composable
private fun PlaylistPrimarySocial(
    content: PlaylistViewerContent,
    controls: PlaylistViewerControls,
    actions: PlaylistViewerActions,
    portrait: Boolean,
) {
    val colors = SoundScapeTheme.colors
    val public = content.visibility == Visibility.PUBLIC
    val saveLabel = if (controls.saved == true) R.string.playlist_viewer_unsave else R.string.playlist_viewer_save
    val likeLabel = if (controls.liked == true) R.string.playlist_viewer_unlike else R.string.playlist_viewer_like
    when {
        portrait && controls.owner -> PlaylistIconButton(
            R.drawable.ic_ss02_pencil, stringResource(R.string.playlist_viewer_edit), { actions.edit?.invoke() },
            enabled = actions.edit != null)
        portrait -> PlaylistIconButton(
            if (controls.saved == true) R.drawable.ic_ss03_bookmark_check else R.drawable.ic_ss03_bookmark_plus,
            stringResource(saveLabel),
            actions.save, enabled = public && controls.canToggle(controls.saved),
            tint = if (controls.saved == true) colors.primary else colors.textMuted)
        else -> PlaylistIconButton(
            heartIcon(controls.liked),
            stringResource(likeLabel),
            actions.like, enabled = public && controls.canToggle(controls.liked),
            tint = if (controls.liked == true) colors.primary else colors.textMuted)
    }
}

@Composable
private fun PlaylistMore(
    content: PlaylistViewerContent,
    controls: PlaylistViewerControls,
    actions: PlaylistViewerActions,
    portrait: Boolean,
) {
    val public = content.visibility == Visibility.PUBLIC
    val saveLabel = if (controls.saved == true) R.string.playlist_viewer_unsave else R.string.playlist_viewer_save
    val likeLabel = if (controls.liked == true) R.string.playlist_viewer_unlike else R.string.playlist_viewer_like
    var menu by remember { mutableStateOf(false) }
    PlaylistIconButton(R.drawable.ic_ellipsis, stringResource(R.string.playlist_viewer_more), { menu = true })
    if (menu) {
        val close = { menu = false }
        LibraryMenuDialog(content.title, close) {
            if (portrait) {
                PlaylistMenuItem(heartIcon(controls.liked), likeLabel,
                    public && controls.canToggle(controls.liked), close, actions.like)
            } else {
                PlaylistMenuItem(R.drawable.ic_ss03_bookmark_plus, saveLabel,
                    public && !controls.owner && controls.canToggle(controls.saved), close, actions.save)
            }
            if (!controls.owner && public) {
                PlaylistMenuItem(R.drawable.ic_ss02_copy, R.string.playlist_viewer_copy,
                    controls.socialOnline, close, actions.copy)
            }
            if (controls.owner) {
                if (!portrait) LibraryMenuOption(R.drawable.ic_ss02_pencil, R.string.playlist_viewer_edit,
                    actions.edit != null) { close(); actions.edit?.invoke() }
                LibraryMenuOption(R.drawable.ic_trash_2, R.string.playlist_viewer_delete)
            }
        }
    }
}

@Composable
internal fun PlaylistTrackRow(
    track: PlaylistOccurrence,
    layout: HomeLayout,
    controls: PlaylistViewerControls,
    favorite: Boolean?,
    actions: PlaylistViewerActions,
) {
    val colors = SoundScapeTheme.colors
    val portrait = layout == HomeLayout.Portrait
    val tablet = layout == HomeLayout.Tablet
    val external = track.availability == TrackAvailability.EXTERNAL_ONLY
    val current = controls.currentPosition == track.position
    val status = stringResource(R.string.playlist_viewer_playing)
    val state = if (current && controls.playing) Modifier.semantics { stateDescription = status } else Modifier
    val height = if (tablet) 84.dp else if (portrait) 64.dp else 50.dp
    var menu by remember { mutableStateOf(false) }
    val menuLabel = stringResource(R.string.playlist_viewer_track_more, track.title)
    val rowAction = Modifier.trackRowAction(controls.playback && !external, tablet, menuLabel,
        play = { actions.track(track) }, menu = { menu = true })
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = height).then(rowAction).then(state),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(if (tablet) 56.dp else if (portrait) 48.dp else 42.dp)
                .background(colors.primarySoft, RoundedCornerShape(if (portrait) 9.dp else 12.dp)),
                contentAlignment = Alignment.Center) {
                PlaylistIcon(R.drawable.ic_music, null, colors.primary, size = 20.dp)
                TrackArtwork(track.id, Modifier.matchParentSize(), RoundedCornerShape(if (portrait) 9.dp else 12.dp))
            }
            PlaylistTrackText(track, Modifier.weight(1f).padding(start = if (portrait) 12.dp else 8.dp))
            PlaylistTrackActions(track, layout, controls.playback, current, actions, menuLabel) { menu = true }
        }
        if (tablet) HorizontalDivider(color = colors.outline.copy(alpha = 0.3f))
    }
    if (menu) PlaylistTrackMenu(track, controls, favorite, actions) { menu = false }
}

private fun Modifier.trackRowAction(
    playable: Boolean, tablet: Boolean, menuLabel: String, play: () -> Unit, menu: () -> Unit,
): Modifier = when {
    !playable -> this
    tablet -> combinedClickable(role = Role.Button, onClick = play, onLongClickLabel = menuLabel,
        onLongClick = menu)
    else -> clickable(role = Role.Button, onClick = play)
}

@Composable
private fun PlaylistTrackActions(
    track: PlaylistOccurrence,
    layout: HomeLayout,
    playbackAvailable: Boolean,
    current: Boolean,
    actions: PlaylistViewerActions,
    menuLabel: String,
    openMenu: () -> Unit,
) {
    val external = track.availability == TrackAvailability.EXTERNAL_ONLY
    val tablet = layout == HomeLayout.Tablet
    if (external) {
        PlaylistIconButton(R.drawable.ic_external_link, stringResource(R.string.playlist_viewer_open_external),
            { actions.external(track) }, enabled = playbackAvailable, size = 18.dp)
    }
    if (tablet && !external && !current) {
        PlaylistIconButton(R.drawable.ic_play, stringResource(R.string.playlist_viewer_play),
            { actions.track(track) }, enabled = playbackAvailable, size = 18.dp)
    }
    if (!tablet || current || external) {
        val portrait = layout == HomeLayout.Portrait
        PlaylistIconButton(if (portrait) R.drawable.ic_ss02_ellipsis_vertical else R.drawable.ic_ellipsis,
            menuLabel, openMenu, size = if (portrait) 22.dp else 18.dp)
    }
}

@Composable
private fun PlaylistTrackText(track: PlaylistOccurrence, modifier: Modifier) {
    val colors = SoundScapeTheme.colors
    val external = track.availability == TrackAvailability.EXTERNAL_ONLY
    val subtitle = if (external) listOfNotNull(track.artist, stringResource(R.string.playlist_viewer_external))
        .joinToString(" · ") else track.artist
    Column(modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        val tint = if (external) colors.textMuted else colors.text
        Text(track.title, color = tint, style = SoundScapeTypography.labelLarge)
        subtitle?.let { Text(artistLinks(track.id, it, track.credits, track.artist),
            color = colors.textMuted, style = SoundScapeTypography.bodySmall) }
    }
}

@Composable
private fun PlaylistTrackMenu(
    track: PlaylistOccurrence,
    controls: PlaylistViewerControls,
    favorite: Boolean?,
    actions: PlaylistViewerActions,
    close: () -> Unit,
) {
    val queueable = controls.playback && track.availability == TrackAvailability.IN_APP
    val favoriteLabel = if (favorite == true) R.string.playlist_viewer_unfavorite else R.string.playlist_viewer_favorite
    LaunchedEffect(track.id) { actions.observeFavorite(track) }
    LibraryMenuDialog(track.title, close) {
        PlaylistMenuItem(null, R.string.playlist_viewer_next, queueable, close) { actions.next(track) }
        PlaylistMenuItem(null, R.string.playlist_viewer_append, queueable, close) { actions.append(track) }
        PlaylistMenuItem(heartIcon(favorite), favoriteLabel, controls.canToggle(favorite), close) {
            actions.favorite(track)
        }
        if (queueable && controls.socialOnline) actions.download?.invoke(track.id)
    }
}

private fun heartIcon(selected: Boolean?) =
    if (selected == true) R.drawable.ic_ss05_heart_filled else R.drawable.ic_heart

@Composable
private fun PlaylistMenuItem(icon: Int?, label: Int, enabled: Boolean, dismiss: () -> Unit, click: () -> Unit) {
    LibraryMenuOption(icon, label, enabled) {
        dismiss()
        click()
    }
}
