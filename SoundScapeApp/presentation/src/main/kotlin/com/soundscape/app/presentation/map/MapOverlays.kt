package com.soundscape.app.presentation.map

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeRadii
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.media.TrackArtwork

@Composable
internal fun BoxScope.MapControls(
    layer: MapLayer, landscape: Boolean, onNearby: (() -> Unit)?, open: (MapPanel) -> Unit,
) {
    val spacing = SoundScapeTheme.spacing
    val colors = SoundScapeTheme.colors
    Surface(
        onClick = { open(MapPanel.Layers) },
        modifier = Modifier.align(Alignment.TopStart).padding(spacing.space12),
        color = colors.surface,
        shape = CircleShape,
    ) {
        Row(
            Modifier.size(width = 193.dp, height = 44.dp).padding(horizontal = spacing.space12),
            horizontalArrangement = Arrangement.spacedBy(spacing.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).background(
                if (layer == MapLayer.Own) colors.success else colors.primary, CircleShape,
            ))
            Text(
                stringResource(layer.label),
                Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
            )
            Icon(painterResource(R.drawable.ic_chevron_down), null, Modifier.size(spacing.space16),
                tint = colors.textMuted)
        }
    }
    Column(
        Modifier.align(Alignment.TopEnd).padding(spacing.space12),
        verticalArrangement = Arrangement.spacedBy(if (landscape) 8.dp else 6.dp),
    ) {
        MapTool(R.drawable.ic_sliders_horizontal, R.string.map_filters, compact = landscape) { open(MapPanel.Filters) }
        MapTool(if (landscape) R.drawable.ic_map else R.drawable.ic_globe,
            R.string.map_globe_unavailable, enabled = false, compact = landscape) {}
        MapTool(if (landscape) R.drawable.ic_map_pin else R.drawable.ic_locate_fixed,
            R.string.map_nearby, enabled = onNearby != null, compact = landscape) { onNearby?.invoke() }
        MapTool(if (landscape) R.drawable.ic_ss09_shuffle else R.drawable.ic_dice_5,
            R.string.map_random, compact = landscape) { open(MapPanel.Random) }
    }
    Box(Modifier.align(Alignment.BottomEnd).padding(spacing.space12)) {
        MapTool(R.drawable.ic_plus, R.string.map_add_pin, accent = true, compact = landscape) {
            open(MapPanel.AddPin)
        }
    }
}

@Composable
internal fun MapTool(@DrawableRes icon: Int, description: Int, enabled: Boolean = true,
                    accent: Boolean = false, compact: Boolean = false, action: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Surface(
        shape = if (accent) MaterialTheme.shapes.medium else MaterialTheme.shapes.small,
        color = if (accent && enabled) colors.primary else colors.surface,
    ) {
        val buttonSize = if (compact) {
            if (accent) 42.dp else 36.dp
        } else if (accent) 52.dp else 48.dp
        IconButton(onClick = action, enabled = enabled, modifier = Modifier.size(buttonSize)) {
            Icon(painterResource(icon), stringResource(description), Modifier.size(if (compact) 18.dp else 24.dp),
                tint = when {
                    !enabled -> colors.textMuted
                    accent -> colors.onPrimary
                    else -> colors.primary
                })
        }
    }
}

@Composable
internal fun MapSheet(title: Int, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    MapSheetContent(stringResource(title), close, content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapSheetContent(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val spacing = SoundScapeTheme.spacing
    val colors = SoundScapeTheme.colors
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        scrimColor = colors.text.copy(alpha = 0.18f),
        shape = RoundedCornerShape(topStart = SoundScapeRadii.radius28, topEnd = SoundScapeRadii.radius28),
        dragHandle = {
            Box(Modifier.padding(top = spacing.space8, bottom = spacing.space16)
                .size(width = 38.dp, height = spacing.space4).background(colors.outline, CircleShape))
        },
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 398.dp).padding(
                start = spacing.space20, end = spacing.space20, bottom = spacing.space12,
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.space12),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = colors.text)
                IconButton(onClick = close) {
                    Box(
                        Modifier.size(44.dp).background(colors.background, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_x), stringResource(R.string.map_card_close),
                            Modifier.size(spacing.space20), tint = colors.textMuted)
                    }
                }
            }
            content()
        }
    }
}

@Composable
internal fun MapPlaceCard(
    place: MapPlace, track: Track?, play: ((Track) -> Unit)?, openPlaylist: (() -> Unit)?,
    artwork: @Composable (MapPlace, Modifier) -> Unit, close: () -> Unit, music: DiscoveryMusic? = null,
    edit: (() -> Unit)? = null,
) {
    val spacing = SoundScapeTheme.spacing
    val colors = SoundScapeTheme.colors
    MapSheetContent(place.title, close) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.space8),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_map_pin), null, Modifier.size(spacing.space16), tint = colors.textMuted)
            val kind = if (place.kind == MapPlaceKind.CITY) R.string.map_card_city else R.string.map_card_pin
            Text(stringResource(kind), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = spacing.space12),
            verticalArrangement = Arrangement.spacedBy(spacing.space20)) {
            if (place.coverPath != null) artwork(place, Modifier.size(100.dp))
            place.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
            }
            HorizontalDivider(color = colors.outline)
            Text(stringResource(R.string.map_card_music), style = MaterialTheme.typography.labelLarge)
            if (track != null) {
                RelatedTrack(track, play)
            } else if (music != null && music.result !is com.soundscape.app.core.domain.model.DomainResult.Success) {
                DiscoveryMusicNotice(music)
            } else if (openPlaylist == null) {
                Text(stringResource(R.string.map_card_no_playlist), style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted)
            }
        }
        if (openPlaylist != null) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                SoundScapeButton(stringResource(R.string.map_card_open), openPlaylist, Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small)
                Icon(painterResource(R.drawable.ic_ss09_arrow_right), null, Modifier.padding(end = 12.dp).size(20.dp),
                    tint = colors.onPrimary)
            }
        }
        if (edit != null) SoundScapeButton(stringResource(R.string.pin_edit), edit, Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small)
    }
}

@Composable
internal fun DiscoveryMusicNotice(music: DiscoveryMusic) {
    val label = when (music.result) {
        null -> R.string.map_card_music_loading
        is com.soundscape.app.core.domain.model.DomainResult.Failure -> R.string.map_card_music_failed
        else -> return
    }
    Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = SoundScapeTheme.colors.textMuted)
}

@Composable
private fun RelatedTrack(track: Track, play: ((Track) -> Unit)?) {
    val colors = SoundScapeTheme.colors
    val external = track.availability == TrackAvailability.EXTERNAL_ONLY
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(56.dp).background(colors.primarySoft, MaterialTheme.shapes.small),
            contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_music), null, tint = colors.primary)
            TrackArtwork(track.id, Modifier.matchParentSize(), MaterialTheme.shapes.small)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(track.title, style = MaterialTheme.typography.labelLarge, color = colors.text)
            Text(artistLinks(track.id, track.artist), style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted)
        }
        if (play != null) {
            Surface(shape = CircleShape, color = colors.primarySoft) {
                IconButton(onClick = { play(track) }) {
                    Icon(
                        painterResource(if (external) R.drawable.ic_external_link else R.drawable.ic_play),
                        stringResource(if (external) R.string.map_external else R.string.map_play),
                        tint = colors.primary,
                    )
                }
            }
        } else Spacer(Modifier.size(48.dp))
    }
}
