package com.soundscape.app.presentation.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout

@Composable
internal fun LibraryPortraitHeader(profile: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(colors.primarySoft)
            .clickable(role = Role.Button, onClick = profile), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_user), stringResource(R.string.home_profile),
                Modifier.size(20.dp), tint = colors.primary)
        }
    }
}

@Composable
internal fun LibraryWideHeader(layout: HomeLayout, actions: LibraryActions) {
    val colors = SoundScapeTheme.colors
    val tablet = layout == HomeLayout.Tablet
    val height = if (tablet) 56.dp else 42.dp
    val start = if (tablet) 24.dp else 14.dp
    Row(Modifier.fillMaxWidth().heightIn(min = height).background(colors.surface, SoundScapeTopBarShape)
        .padding(start = start, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.library_title), Modifier.weight(1f), color = colors.text,
            style = MaterialTheme.typography.labelLarge)
        LibraryIconButton(R.drawable.ic_search, stringResource(R.string.home_search), actions.search,
            Modifier.size(44.dp, height))
        LibraryIconButton(R.drawable.ic_user, stringResource(R.string.home_profile), actions.profile,
            Modifier.size(44.dp, height))
    }
}

@Composable
internal fun LibraryPortraitControls(
    selection: LibraryFilter,
    grid: Boolean,
    select: (LibraryFilter) -> Unit,
    changeView: (Boolean) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryFilter.entries.forEach { filter -> LibraryChip(filter, selection, select) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(colors.surfaceAlt)
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.library_group_order), style = MaterialTheme.typography.labelMedium,
                    color = colors.text)
                Icon(painterResource(R.drawable.ic_chevron_down), null, Modifier.size(16.dp), tint = colors.textMuted)
            }
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(colors.surfaceAlt).padding(3.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                LibraryViewOption(false, grid, changeView)
                LibraryViewOption(true, grid, changeView)
            }
        }
    }
}

@Composable
private fun LibraryViewOption(grid: Boolean, current: Boolean, choose: (Boolean) -> Unit) {
    val selected = grid == current
    val colors = SoundScapeTheme.colors
    val icon = if (grid) R.drawable.ic_ss02_layout_grid else R.drawable.ic_ss02_list
    val label = if (grid) R.string.library_grid else R.string.library_list
    Box(Modifier.size(51.dp, 42.dp).clip(RoundedCornerShape(10.dp))
        .background(if (selected) colors.surface else colors.surfaceAlt)
        .selectable(selected, role = Role.Tab) { choose(grid) }, contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(22.dp),
            tint = if (selected) colors.primary else colors.textMuted)
    }
}

@Composable
internal fun LibraryChip(filter: LibraryFilter, selected: LibraryFilter, choose: (LibraryFilter) -> Unit,
    modifier: Modifier = Modifier, wide: Boolean = false, minHeight: Dp = 36.dp) {
    val active = filter == selected
    val colors = SoundScapeTheme.colors
    val fill = when {
        active && wide -> colors.primarySoft
        active -> colors.primary
        wide -> colors.surface
        else -> colors.surfaceAlt
    }
    val minWidth = if (wide) 0.dp else filter.portraitChipWidth()
    val outline = if (wide && !active) Modifier.border(1.dp, colors.outline.copy(alpha = 0.55f), CircleShape)
    else Modifier
    val tint = when {
        active && wide -> colors.primary
        active -> colors.onPrimary
        else -> colors.textMuted
    }
    Box(modifier.widthIn(min = minWidth).clip(CircleShape).background(fill).then(outline)
        .selectable(active, role = Role.Tab) { choose(filter) }
        .heightIn(min = minHeight).padding(horizontal = 14.dp, vertical = if (minHeight < 36.dp) 4.dp else 6.dp),
        contentAlignment = Alignment.Center) {
        Text(stringResource(filter.label()), style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

private fun LibraryFilter.portraitChipWidth() = when (this) {
    LibraryFilter.All -> 52.dp
    LibraryFilter.Playlists, LibraryFilter.Favorites -> 106.dp
    LibraryFilter.Journeys -> 120.dp
}

@Composable
internal fun LibraryCreateButton(create: () -> Unit, modifier: Modifier) {
    val colors = SoundScapeTheme.colors
    Box(
        modifier.size(52.dp).clip(CircleShape).background(colors.primary)
            .clickable(role = Role.Button, onClick = create),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_plus), stringResource(R.string.library_create),
            Modifier.size(22.dp), tint = colors.onPrimary)
    }
}

@Composable
internal fun LibraryIconButton(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, size: Int = 20) {
    val colors = SoundScapeTheme.colors
    Box(modifier.size(48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), label, Modifier.size(size.dp), tint = colors.textMuted)
    }
}

internal fun LibraryFilter.label(): Int = when (this) {
    LibraryFilter.All -> R.string.library_all
    LibraryFilter.Playlists -> R.string.library_playlists
    LibraryFilter.Favorites -> R.string.library_favorites
    LibraryFilter.Journeys -> R.string.library_journeys
}
