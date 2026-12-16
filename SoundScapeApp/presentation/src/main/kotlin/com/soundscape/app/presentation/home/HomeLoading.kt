package com.soundscape.app.presentation.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme

internal val homeLoadingCaption = Color(0xFFD8E1ED)
internal val homeLoadingTitle = Color(0xFFD3DDEB)
internal val homeLoadingHistoryArt = Color(0xFFDBE3EF)
private val homeLoadingShelfArt = Color(0xFFDEE6F0)

@Composable
internal fun HomeLoadingShelf(
    width: Dp,
    artworkHeight: Dp = width,
    modifier: Modifier = Modifier,
    centerPlaylist: Boolean = false,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val offset = if (centerPlaylist) centeredPlaylistOffset(maxWidth) else 0.dp
        val state = rememberLazyListState(initialFirstVisibleItemScrollOffset = with(LocalDensity.current) {
            offset.roundToPx()
        })
        LazyRow(
            state = state, horizontalArrangement = Arrangement.spacedBy(homeShelfSpacing), userScrollEnabled = false,
        ) {
            items(LOADING_TILE_COUNT) { index ->
                Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.fillMaxWidth().height(artworkHeight), contentAlignment = Alignment.Center) {
                        val art = if (centerPlaylist && index != 1) Modifier.size(140.dp)
                        else Modifier.matchParentSize()
                        HomeSkeleton(art, radius = 12.dp)
                    }
                    HomeSkeleton(
                        Modifier.widthIn(max = 120.dp).fillMaxWidth().height(11.dp),
                        light = homeLoadingCaption, radius = 4.dp,
                    )
                }
            }
        }
    }
}

@Composable
internal fun HomeSkeleton(modifier: Modifier, light: Color = homeLoadingShelfArt, radius: Dp = 8.dp) {
    val colors = SoundScapeTheme.colors
    val fill = if (colors.background.luminance() > LIGHT_BACKGROUND_THRESHOLD) light else colors.primarySoft
    Box(modifier.background(fill, RoundedCornerShape(radius)))
}

private const val LIGHT_BACKGROUND_THRESHOLD = 0.5f
private const val LOADING_TILE_COUNT = 3
