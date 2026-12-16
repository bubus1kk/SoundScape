package com.soundscape.app.presentation.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapePalettes
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID

private const val LANDSCAPE_DETAILS_WEIGHT = 3f
private const val LANDSCAPE_TRACKS_WEIGHT = 5f
private const val VERTICAL_ACTIONS_INDEX = 3
private val atlasLightTrackPanel = Color(0xFFDCE6F5)

data class PlaylistViewerControls(
    val owner: Boolean = false,
    val saved: Boolean? = null,
    val liked: Boolean? = null,
    val playback: Boolean = false,
    val playing: Boolean = false,
    val shuffling: Boolean = false,
    val currentPosition: Int? = null,
    val signedIn: Boolean = false,
    val socialOnline: Boolean = true,
) {
    internal fun canToggle(active: Boolean?): Boolean = socialOnline && (!signedIn || active != null)
}

data class PlaylistViewerActions(
    val back: () -> Unit,
    val retry: () -> Unit,
    val query: (String) -> Unit,
    val play: () -> Unit,
    val shuffle: () -> Unit,
    val track: (PlaylistOccurrence) -> Unit,
    val external: (PlaylistOccurrence) -> Unit,
    val next: (PlaylistOccurrence) -> Unit,
    val append: (PlaylistOccurrence) -> Unit,
    val favorite: (PlaylistOccurrence) -> Unit,
    val observeFavorite: (PlaylistOccurrence) -> Unit,
    val save: () -> Unit,
    val like: () -> Unit,
    val copy: () -> Unit,
    val edit: (() -> Unit)? = null,
    val download: (@Composable (UUID) -> Unit)? = null,
)

@Composable
fun PlaylistViewer(
    state: PlaylistViewerState,
    layout: HomeLayout,
    offline: Boolean,
    query: String,
    controls: PlaylistViewerControls,
    favorites: Map<UUID, Boolean>,
    actions: PlaylistViewerActions,
    cover: @Composable (Modifier) -> Unit,
) {
    val content = state.content
    val colors = SoundScapeTheme.colors
    Box(Modifier.fillMaxSize().background(colors.background)) {
        when {
            content == null -> PlaylistWithoutContent(state, layout, offline, actions)
            layout == HomeLayout.Landscape ->
                LandscapePlaylist(state, offline, query, controls, favorites, actions, cover)
            else -> VerticalPlaylist(state, layout, offline, query, controls, favorites, actions, cover)
        }
    }
}

@Composable
private fun VerticalPlaylist(
    state: PlaylistViewerState,
    layout: HomeLayout,
    offline: Boolean,
    query: String,
    controls: PlaylistViewerControls,
    favorites: Map<UUID, Boolean>,
    actions: PlaylistViewerActions,
    cover: @Composable (Modifier) -> Unit,
) {
    val content = checkNotNull(state.content)
    val portrait = layout == HomeLayout.Portrait
    val panelColor = playlistTrackSurface(layout)
    val panelRadius = 22.dp
    val panelShape = RoundedCornerShape(topStart = panelRadius, topEnd = panelRadius)
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().testTag("playlist-viewer-list").drawBehind {
        val panel = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "actions" }
        val top = when {
            panel != null -> (panel.offset + panelRadius.toPx()).coerceAtLeast(0f)
            list.firstVisibleItemIndex > VERTICAL_ACTIONS_INDEX -> 0f
            else -> size.height
        }.coerceAtMost(size.height)
        drawRect(panelColor, topLeft = Offset(0f, top), size = Size(size.width, size.height - top))
    }, state = list) {
        item("search") { PlaylistSearch(query, actions, showBack = portrait) }
        item("status") { PlaylistRefreshStatus(state, offline, actions.retry) }
        item("header") { PlaylistHeader(content, controls.owner, layout, cover) }
        item("actions") {
            Column(Modifier.fillMaxWidth().background(panelColor, panelShape).padding(horizontal = 16.dp)) {
                PlaylistToolbar(content, controls, actions, layout, Modifier.padding(top = 12.dp))
                if (portrait) Text(
                    stringResource(R.string.playlist_viewer_tracks),
                    Modifier.padding(top = 28.dp, bottom = 10.dp),
                    color = SoundScapeTheme.colors.text,
                    style = SoundScapeTypography.titleMedium,
                )
            }
        }
        playlistRows(content, query, controls, favorites, actions, layout, panelColor)
        item("bottom-space") { Box(Modifier.fillMaxWidth().height(16.dp).background(panelColor)) }
    }
}

@Composable
private fun LandscapePlaylist(
    state: PlaylistViewerState,
    offline: Boolean,
    query: String,
    controls: PlaylistViewerControls,
    favorites: Map<UUID, Boolean>,
    actions: PlaylistViewerActions,
    cover: @Composable (Modifier) -> Unit,
) {
    val content = checkNotNull(state.content)
    val panelColor = playlistTrackSurface(HomeLayout.Landscape)
    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(LANDSCAPE_DETAILS_WEIGHT).verticalScroll(rememberScrollState())) {
            PlaylistRefreshStatus(state, offline, actions.retry)
            PlaylistHeader(content, controls.owner, HomeLayout.Landscape, cover)
            PlaylistToolbar(content, controls, actions, HomeLayout.Landscape, Modifier.padding(top = 24.dp))
        }
        LazyColumn(Modifier.weight(LANDSCAPE_TRACKS_WEIGHT).padding(bottom = 8.dp).testTag("playlist-viewer-list")
            .background(panelColor, RoundedCornerShape(12.dp))) {
            item("search") { PlaylistSearch(query, actions, showBack = false, landscape = true) }
            item("list-spacing") { Box(Modifier.height(32.dp)) }
            playlistRows(content, query, controls, favorites, actions, HomeLayout.Landscape, Color.Transparent)
        }
    }
}

internal fun LazyListScope.playlistRows(
    content: PlaylistViewerContent,
    query: String,
    controls: PlaylistViewerControls,
    favorites: Map<UUID, Boolean>,
    actions: PlaylistViewerActions,
    layout: HomeLayout,
    color: Color,
) {
    val tracks = content.matches(query)
    if (tracks.isEmpty()) {
        item("no-tracks") {
            Box(Modifier.fillMaxWidth().background(color).padding(horizontal = 16.dp)) {
                PlaylistEmptyList(noResults = content.occurrences.isNotEmpty(), controls.owner, actions)
            }
        }
    } else {
        if (content.playable.isEmpty() && !content.sharedOnly) {
            item("external-notice") {
                Box(Modifier.fillMaxWidth().background(color).padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                    PlaylistExternalNotice()
                }
            }
        }
        items(tracks, key = { it.position }) { track ->
            Box(Modifier.fillMaxWidth().background(color).padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart) {
                PlaylistTrackRow(track, layout, controls, favorites[track.id], actions)
            }
        }
    }
}

@Composable
internal fun playlistTrackSurface(layout: HomeLayout): Color {
    val colors = SoundScapeTheme.colors
    return when (layout) {
        HomeLayout.Portrait -> if (colors == SoundScapePalettes.AtlasLight) atlasLightTrackPanel else colors.primarySoft
        HomeLayout.Tablet -> colors.surfaceAlt
        HomeLayout.Landscape -> colors.primarySoft
    }
}
