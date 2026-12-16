package com.soundscape.app.presentation.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.home.HomeSkeleton
import com.soundscape.app.presentation.media.TrackArtwork
import java.util.UUID

@Composable
internal fun LibraryItemRow(
    item: LibraryItem,
    layout: HomeLayout,
    playbackAvailable: Boolean,
    menu: (LibraryItem) -> Unit,
    actions: LibraryActions,
    cover: @Composable (UUID, Modifier) -> Unit,
) {
    val portrait = layout == HomeLayout.Portrait
    val landscape = layout == HomeLayout.Landscape
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (portrait) 56.dp else 44.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LibraryArtwork(item, Modifier.size(if (portrait) 56.dp else 42.dp), cover)
            val titleTarget = item.openEditorOrViewer(actions)?.let {
                Modifier.clickable(role = Role.Button, onClick = it)
            } ?: Modifier
            LibraryItemText(item.title.ifBlank { stringResource(R.string.library_untitled) },
                librarySubtitle(item), Modifier.weight(1f).then(titleTarget),
                (item as? LibraryItem.Favorite)?.track?.id)
            when {
                landscape || item is LibraryItem.Favorite -> LibraryPlayButton(item, playbackAvailable, actions.play)
                portrait && item is LibraryItem.Playlist -> LibraryItemMenuButton(item) { menu(item) }
                !portrait -> Icon(painterResource(R.drawable.ic_chevron_right), null,
                    Modifier.padding(end = 4.dp).size(18.dp), tint = SoundScapeTheme.colors.textMuted)
            }
        }
        if (!portrait) HorizontalDivider(color = SoundScapeTheme.colors.outline.copy(alpha = 0.4f))
    }
}

@Composable
internal fun LibraryFavoritesRow(portrait: Boolean, open: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open)
        .heightIn(min = if (portrait) 56.dp else 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LibraryArtwork(null, Modifier.size(if (portrait) 56.dp else 42.dp)) { _, _ -> }
        LibraryItemText(stringResource(R.string.library_favorite_tracks),
            stringResource(R.string.library_track_collection), Modifier.weight(1f))
        if (!portrait) Icon(painterResource(R.drawable.ic_chevron_right), null,
            Modifier.padding(end = 4.dp).size(18.dp), tint = colors.textMuted)
    }
}

@Composable
internal fun LibraryGridRow(
    row: List<LibraryItem?>, openFavorites: () -> Unit, menu: (LibraryItem) -> Unit, actions: LibraryActions,
    cover: @Composable (UUID, Modifier) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        row.forEach { item ->
            key(item?.id) {
                LibraryTile(item, Modifier.weight(1f), openFavorites, menu, actions, cover)
            }
        }
        if (row.size == 1) Box(Modifier.weight(1f))
    }
}

@Composable
private fun LibraryTile(
    item: LibraryItem?, modifier: Modifier, openFavorites: () -> Unit,
    menu: (LibraryItem) -> Unit, actions: LibraryActions,
    cover: @Composable (UUID, Modifier) -> Unit,
) {
    val choose = when (item) {
        null -> openFavorites
        is LibraryItem.Favorite -> ({ actions.play(item) })
        else -> item.openEditorOrViewer(actions)
    }
    val clickable = choose?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier
    Column(modifier.then(clickable), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            LibraryArtwork(item, Modifier.matchParentSize(), cover)
            if (item is LibraryItem.Playlist) {
                val colors = SoundScapeTheme.colors
                LibraryItemMenuButton(item, Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .size(36.dp).clip(RoundedCornerShape(12.dp)).background(colors.surface)) { menu(item) }
            }
        }
        LibraryItemText(
            item?.title?.ifBlank { stringResource(R.string.library_untitled) }
                ?: stringResource(R.string.library_favorite_tracks),
            item?.let { librarySubtitle(it) } ?: stringResource(R.string.library_track_collection),
            track = (item as? LibraryItem.Favorite)?.track?.id,
        )
    }
}

private fun LibraryItem.openEditorOrViewer(actions: LibraryActions): (() -> Unit)? = when (this) {
    is LibraryItem.Playlist -> { { actions.openSaved(this) } }
    is LibraryItem.Journey -> actions.openJourney?.let { open -> { open(id) } }
    is LibraryItem.Draft -> actions.openDraft?.let {
        { it(this) }
    }
    else -> null
}

@Composable
private fun LibraryArtwork(item: LibraryItem?, modifier: Modifier, cover: @Composable (UUID, Modifier) -> Unit) {
    val colors = SoundScapeTheme.colors
    val icon = when (item) {
        null, is LibraryItem.Favorite -> R.drawable.ic_heart
        is LibraryItem.Journey -> R.drawable.ic_route
        else -> R.drawable.ic_music
    }
    val background = if (item == null) colors.primarySoft else colors.surfaceAlt
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(background), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = colors.primary)
        if (item is LibraryItem.Favorite) {
            TrackArtwork(item.track.id, Modifier.matchParentSize(), RoundedCornerShape(10.dp))
        }
        if (item is LibraryItem.Playlist && !item.summary.coverPath.isNullOrBlank()) {
            key(item.summary.coverPath) { cover(item.id, Modifier.matchParentSize()) }
        }
    }
}

@Composable
private fun LibraryItemText(title: String, subtitle: String, modifier: Modifier = Modifier, track: UUID? = null) {
    val colors = SoundScapeTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = colors.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(artistLinks(track, subtitle), style = MaterialTheme.typography.bodySmall, color = colors.textMuted,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun librarySubtitle(item: LibraryItem): String = when (item) {
    is LibraryItem.Playlist ->
        stringResource(if (item.saved) R.string.library_saved_playlist else R.string.library_self_playlist)
    is LibraryItem.Journey -> stringResource(R.string.library_journey)
    is LibraryItem.Favorite -> item.track.artist
    is LibraryItem.Draft -> stringResource(if (item.draft.input is LocalContentInput.Pin) {
        R.string.library_pin_draft
    } else R.string.library_draft)
}

@Composable
private fun LibraryItemMenuButton(item: LibraryItem.Playlist, modifier: Modifier = Modifier, open: () -> Unit) {
    LibraryIconButton(R.drawable.ic_ss02_ellipsis_vertical, stringResource(R.string.library_actions, item.title),
        open, modifier)
}

@Composable
private fun LibraryPlayButton(item: LibraryItem, playbackAvailable: Boolean, play: (LibraryItem) -> Unit) {
    val external = item is LibraryItem.Favorite && item.track.availability == TrackAvailability.EXTERNAL_ONLY
    val enabled = playbackAvailable && when (item) {
        is LibraryItem.Playlist, is LibraryItem.Favorite -> true
        is LibraryItem.Journey -> item.journey.playlistId != null
        is LibraryItem.Draft -> false
    }
    LibraryIconButton(
        if (external) R.drawable.ic_external_link else R.drawable.ic_play,
        stringResource(if (external) R.string.library_external else R.string.library_play, item.title),
        { play(item) }, enabled = enabled,
    )
}

@Composable
internal fun LibraryLoadingRow() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        HomeSkeleton(Modifier.size(56.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeSkeleton(Modifier.width(136.dp).height(11.dp), radius = 4.dp)
            HomeSkeleton(Modifier.width(100.dp).height(9.dp), radius = 4.dp)
        }
    }
}
