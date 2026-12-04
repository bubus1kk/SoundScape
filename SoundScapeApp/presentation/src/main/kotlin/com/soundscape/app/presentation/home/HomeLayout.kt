package com.soundscape.app.presentation.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Approved layouts of the music start destination. */
enum class HomeLayout { Portrait, Landscape, Tablet }

internal fun homeContentPadding(layout: HomeLayout): PaddingValues = when (layout) {
    HomeLayout.Portrait -> PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)
    HomeLayout.Landscape -> PaddingValues(start = 14.dp, end = 14.dp, top = 9.dp, bottom = 12.dp)
    HomeLayout.Tablet -> PaddingValues(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 12.dp)
}

internal val homePlaylistWidth = 148.dp
internal val homeShelfSpacing = 12.dp

internal fun centeredPlaylistOffset(available: Dp): Dp =
    (homePlaylistWidth + homeShelfSpacing + (homePlaylistWidth + homeShelfSpacing - available) / 2)
        .coerceIn(0.dp, homePlaylistWidth)

private const val LARGE_TEXT_SCALE = 1.3f
private const val TABLET_HISTORY_COLUMNS = 3

internal fun isLargeHomeText(fontScale: Float): Boolean = fontScale > LARGE_TEXT_SCALE

internal fun homeHistoryColumns(layout: HomeLayout, fontScale: Float): Int = when (layout) {
    HomeLayout.Portrait -> if (isLargeHomeText(fontScale)) 1 else 2
    HomeLayout.Landscape -> 2
    HomeLayout.Tablet -> TABLET_HISTORY_COLUMNS
}
