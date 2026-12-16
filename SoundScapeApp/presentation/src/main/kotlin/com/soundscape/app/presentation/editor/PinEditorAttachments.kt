package com.soundscape.app.presentation.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.core.domain.model.MAX_PIN_PHOTOS
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.playlist.PlaylistIcon
import com.soundscape.app.presentation.playlist.PlaylistIconButton

@Composable
internal fun PinEditorAttachments(
    state: PinEditorScreenState, actions: PinEditorActions, photo: @Composable (MediaReference, Modifier) -> Unit,
) {
    PinPhotos(state, actions, photo)
    PinTracks(state, actions)
}

@Composable
private fun PinPhotos(
    state: PinEditorScreenState, actions: PinEditorActions, photo: @Composable (MediaReference, Modifier) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val photos = state.input.photos
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PinLabel(stringResource(R.string.pin_photos))
            Text(stringResource(R.string.pin_photos_count, photos.size, MAX_PIN_PHOTOS),
                Modifier.background(colors.surfaceAlt, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp),
                color = colors.textMuted, style = SoundScapeTypography.bodySmall)
        }
        Text(stringResource(R.string.pin_photos_limit), color = colors.textMuted,
            style = SoundScapeTypography.bodySmall)
        if (photos.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(photos, key = { _, reference -> reference.value }) { index, reference ->
                    Box(Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceAlt)) {
                        photo(reference, Modifier.matchParentSize())
                        if (state.editable) {
                            Box(Modifier.align(Alignment.TopEnd)) {
                                PlaylistIconButton(R.drawable.ic_x,
                                    stringResource(R.string.pin_photo_remove, index + 1),
                                    { actions.edit { it.copy(photos = it.photos - reference) } },
                                    fill = colors.surface, tint = colors.text, visualSize = 26.dp)
                            }
                        }
                    }
                }
            }
        }
        Surface(color = colors.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, colors.outline)) {
            Column(Modifier.fillMaxWidth().heightIn(min = 110.dp)
                .clickable(enabled = state.editable, onClick = actions.photos).padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(36.dp).background(colors.primarySoft, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center) {
                    PlaylistIcon(R.drawable.ic_image_plus, null, colors.primary, size = 22.dp)
                }
                PinLabel(stringResource(R.string.pin_photo_add))
                Text(stringResource(R.string.pin_photo_source), color = colors.textMuted,
                    style = SoundScapeTypography.bodySmall)
            }
        }
    }
}

@Composable
private fun PinTracks(state: PinEditorScreenState, actions: PinEditorActions) {
    val colors = SoundScapeTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PinLabel(stringResource(R.string.pin_music))
        Text(stringResource(R.string.pin_catalog_only), color = colors.textMuted,
            style = SoundScapeTypography.bodySmall)
        for (id in state.input.trackIds) {
            val track = state.tracks[id]
            val title = track?.title ?: stringResource(R.string.pin_track_unavailable)
            Surface(color = colors.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    EditorTrackArtwork(id)
                    Column(Modifier.weight(1f)) {
                        PinLabel(title)
                        track?.artist?.let {
                            Text(artistLinks(id, it, track.credits), color = colors.textMuted,
                                style = SoundScapeTypography.bodySmall)
                        }
                    }
                    if (state.editable) {
                        PlaylistIconButton(R.drawable.ic_x, stringResource(R.string.playlist_editor_remove, title),
                            { actions.edit { it.copy(trackIds = it.trackIds - id) } },
                            fill = colors.surface, tint = colors.text)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 45.dp).clip(RoundedCornerShape(16.dp))
            .background(colors.primarySoft).clickable(enabled = state.editable, onClick = actions.tracks),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            PlaylistIcon(R.drawable.ic_plus, null, colors.primary, size = 20.dp)
            Text(stringResource(R.string.pin_track_add), color = colors.primary,
                style = SoundScapeTypography.labelLarge)
        }
    }
}

@Composable
internal fun PinVisibilityRow(value: Visibility, enabled: Boolean, click: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PinLabel(stringResource(R.string.playlist_editor_visibility))
        PinVisibilityOption(value, enabled, click = click)
    }
}

@Composable
fun PinVisibilityOption(value: Visibility, enabled: Boolean, checked: Boolean? = null, click: () -> Unit) {
    val label = when (value) {
        Visibility.PUBLIC -> R.string.playlist_editor_public
        Visibility.UNLISTED -> R.string.playlist_editor_unlisted
        Visibility.PRIVATE -> R.string.playlist_editor_private
    }
    val details = when (value) {
        Visibility.PUBLIC -> R.string.pin_public_help
        Visibility.UNLISTED -> R.string.pin_unlisted_help
        Visibility.PRIVATE -> R.string.pin_private_help
    }
    val icon = when (value) {
        Visibility.PUBLIC -> R.drawable.ic_globe
        Visibility.UNLISTED -> R.drawable.ic_external_link
        Visibility.PRIVATE -> R.drawable.ic_lock
    }
    if (checked == null) {
        PinEditorRow(stringResource(label), icon, enabled, click, subtitle = stringResource(details))
    } else {
        PinEditorRow(stringResource(label), icon, enabled, click, subtitle = stringResource(details)) {
            RadioButton(selected = checked, onClick = null)
        }
    }
}
