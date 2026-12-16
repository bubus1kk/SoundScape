package com.soundscape.app.presentation.home

import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.presentation.R
import java.util.UUID

@Composable
internal fun HomeRecommendations(
    feed: HomeFeed,
    layout: HomeLayout,
    playlistCover: @Composable (UUID, Modifier) -> Unit,
    retry: () -> Unit,
    showRefreshBanner: Boolean,
    openArtist: (UUID, String) -> Unit = { _, _ -> },
    openPlaylist: (UUID) -> Unit = {},
) {
    if (layout == HomeLayout.Portrait) {
        Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
            HomeShelfSection(R.string.home_playlists, feed.playlists, retry, showRefreshBanner) { items ->
                HomePlaylistCarousel(items, playlistCover, openPlaylist)
            }
            HomeArtists(feed, layout, openArtist)
        }
    } else {
        HomeWideRecommendations(feed, layout, retry, showRefreshBanner, openArtist)
    }
}

@Composable
private fun HomeWideRecommendations(
    feed: HomeFeed,
    layout: HomeLayout,
    retry: () -> Unit,
    showRefreshBanner: Boolean,
    openArtist: (UUID, String) -> Unit,
) {
    val empty = stringResource(R.string.home_section_empty)
    val playlist = feed.playlists
    val advertised = playlist.items.orEmpty().take(2).joinToString(" · ") { it.title }
    val listing = when {
        advertised.isNotBlank() -> advertised
        playlist.error != null -> stringResource(R.string.home_section_error)
        playlist.items == null -> stringResource(R.string.home_feed_loading)
        else -> empty
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            HomeSectionTitle(R.string.home_for_you, layout)
            if (layout == HomeLayout.Tablet) HomeSectionCaption(stringResource(R.string.home_catalog_caption))
        }
        WideRecommendation(R.string.home_playlists, listing, layout)
        HomeArtists(feed, layout, openArtist)
        if (playlist.error != null && !showRefreshBanner) {
            TextButton(onClick = retry) { Text(stringResource(R.string.settings_retry)) }
        }
    }
}

@Composable
private fun WideRecommendation(title: Int, subtitle: String, layout: HomeLayout) {
    val colors = SoundScapeTheme.colors
    val tablet = layout == HomeLayout.Tablet
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (tablet) 60.dp else 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (tablet) 14.dp else 9.dp),
        ) {
            Surface(color = colors.primarySoft, shape = RoundedCornerShape(if (tablet) 10.dp else 8.dp)) {
                Box(Modifier.size(if (tablet) 42.dp else 40.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        painterResource(if (tablet) R.drawable.ic_list_music else R.drawable.ic_music),
                        null, Modifier.size(20.dp), tint = colors.primary,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                val label = MaterialTheme.typography.labelMedium
                Text(
                    stringResource(title), color = colors.text,
                    style = if (tablet) label.copy(fontSize = 14.sp, lineHeight = 19.sp) else label,
                )
                Text(subtitle, style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = if (tablet) 12.sp else 11.sp,
                    lineHeight = if (tablet) 17.sp else 16.sp,
                ), color = colors.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(
                painterResource(if (tablet) R.drawable.ic_chevron_right else R.drawable.ic_ellipsis),
                null, Modifier.size(18.dp), tint = colors.textMuted,
            )
        }
        HorizontalDivider(color = colors.outline.copy(alpha = 0.4f))
    }
}

@Composable
private fun <T> HomeShelfSection(
    title: Int,
    shelf: HomeShelf<T>,
    retry: () -> Unit,
    showRefreshBanner: Boolean,
    content: @Composable (List<T>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeSectionTitle(title)
        if (shelf.error != null && (!showRefreshBanner || shelf.items.isNullOrEmpty())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.home_section_error), Modifier.weight(1f),
                    color = SoundScapeTheme.colors.textMuted, style = MaterialTheme.typography.bodySmall)
                if (!showRefreshBanner) TextButton(onClick = retry) { Text(stringResource(R.string.settings_retry)) }
            }
        }
        when {
            !shelf.items.isNullOrEmpty() -> content(shelf.items)
            shelf.error != null -> Unit
            shelf.isLoading -> HomeLoadingShelf(148.dp, centerPlaylist = true)
            else -> HomeMusicNotice(R.string.home_section_empty, R.drawable.ic_headphones)
        }
    }
}

@Composable
private fun HomePlaylistCarousel(
    playlists: List<PlaylistSummary>,
    cover: @Composable (UUID, Modifier) -> Unit,
    openPlaylist: (UUID) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val emphasize = playlists.size >= 3
        val offset = if (emphasize) centeredPlaylistOffset(maxWidth) else 0.dp
        val state = rememberLazyListState(initialFirstVisibleItemScrollOffset = with(LocalDensity.current) {
            offset.roundToPx()
        })
        val centeredIndex by remember(state) {
            derivedStateOf {
                val layout = state.layoutInfo
                val middle = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
                layout.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - middle) }?.index
            }
        }
        LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(homeShelfSpacing)) {
            itemsIndexed(playlists, key = { _, item -> item.id }) { index, item ->
                PlaylistTile(item, cover, emphasized = !emphasize || index == (centeredIndex ?: 1)) {
                    openPlaylist(item.id)
                }
            }
        }
    }
}

@Composable
private fun PlaylistTile(
    item: PlaylistSummary,
    cover: @Composable (UUID, Modifier) -> Unit,
    emphasized: Boolean,
    open: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.width(homePlaylistWidth).heightIn(min = 208.dp).clickable(role = Role.Button, onClick = open),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(homePlaylistWidth), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(if (emphasized) homePlaylistWidth else 140.dp)
                    .clip(RoundedCornerShape(12.dp)).background(colors.primarySoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_music), null, Modifier.size(24.dp), tint = colors.primary)
                if (!item.coverPath.isNullOrBlank()) cover(item.id, Modifier.matchParentSize())
            }
        }
        Text(item.title, style = MaterialTheme.typography.labelLarge, color = colors.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        item.description?.let {
            Text(it, color = colors.textMuted, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HomeEmptySection(title: Int, loading: Boolean, artwork: Dp) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeSectionTitle(title)
        if (loading) HomeLoadingShelf(artwork)
        else HomeMusicNotice(R.string.home_section_empty, R.drawable.ic_headphones)
    }
}

@Composable
internal fun HomeSectionTitle(title: Int, layout: HomeLayout = HomeLayout.Portrait) {
    val typography = MaterialTheme.typography
    val style = when (layout) {
        HomeLayout.Portrait -> typography.titleLarge
        HomeLayout.Landscape -> typography.titleLarge.copy(fontSize = 15.sp, lineHeight = 21.sp)
        HomeLayout.Tablet -> typography.labelMedium.copy(fontSize = 18.sp, lineHeight = 25.sp)
    }
    Text(stringResource(title), Modifier.semantics { heading() }, style = style,
        color = SoundScapeTheme.colors.text)
}

@Composable
internal fun HomeSectionCaption(text: String) {
    Text(text, color = SoundScapeTheme.colors.textMuted, style = MaterialTheme.typography.bodySmall)
}


@Composable
private fun HomeArtists(feed: HomeFeed, layout: HomeLayout, open: (UUID, String) -> Unit) {
    val recent = (feed.recent as? com.soundscape.app.core.domain.model.DomainResult.Success)?.value.orEmpty()
    val artists = (recent.flatMap { it.credits } + feed.artists)
        .filter { it.id != null && it.name.isNotBlank() }.distinctBy { it.id }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeSectionTitle(R.string.home_artists, layout)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(artists, key = { _, artist -> artist.id!! }) { _, artist ->
                Column(Modifier.width(88.dp).clickable(role = Role.Button) { open(artist.id!!, artist.name) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.foundation.Image(painterResource(R.drawable.portrait_placeholder), null,
                        Modifier.size(80.dp).clip(androidx.compose.foundation.shape.CircleShape),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    Text(artist.name, color = SoundScapeTheme.colors.text,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
