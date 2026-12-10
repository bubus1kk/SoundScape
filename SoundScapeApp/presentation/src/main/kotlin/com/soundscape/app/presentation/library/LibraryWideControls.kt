package com.soundscape.app.presentation.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

private val wideFilters = listOf(LibraryFilter.All, LibraryFilter.Playlists, LibraryFilter.Journeys)

@Composable
internal fun LibraryLandscapeSidebar(filter: LibraryFilter, choose: (LibraryFilter) -> Unit, create: () -> Unit) {
    Column(Modifier.width(214.dp).padding(start = 14.dp, top = 10.dp).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LibraryWideIntro(compact = true)
        wideFilters.forEach { LibraryChip(it, filter, choose, Modifier.fillMaxWidth(), wide = true, minHeight = 28.dp) }
        LibraryWideCreate(create, Modifier.padding(top = 16.dp), landscape = true)
    }
}

@Composable
internal fun LibraryTabletControls(filter: LibraryFilter, choose: (LibraryFilter) -> Unit) {
    Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LibraryWideIntro()
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            wideFilters.forEach { LibraryChip(it, filter, choose, Modifier.width(132.dp), wide = true) }
        }
    }
}

@Composable
private fun LibraryWideIntro(compact: Boolean = false) {
    val colors = SoundScapeTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val title = MaterialTheme.typography.titleMedium
        Text(stringResource(R.string.library_title), color = colors.text,
            style = if (compact) title.copy(fontSize = 16.sp, lineHeight = 22.sp) else title)
        Text(stringResource(R.string.library_description), style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted)
    }
}

@Composable
internal fun LibraryWideSectionTitle(filter: LibraryFilter) {
    val title = if (filter == LibraryFilter.All || filter == LibraryFilter.Playlists) R.string.library_my_playlists
    else filter.label()
    Text(stringResource(title), Modifier.padding(top = 10.dp),
        color = SoundScapeTheme.colors.text, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
}

@Composable
internal fun LibraryWideCreate(create: () -> Unit, modifier: Modifier = Modifier, landscape: Boolean = false) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        SoundScapeButton(
            stringResource(R.string.library_create), create, Modifier.fillMaxWidth().heightIn(min = 37.dp),
            compact = landscape, shape = RoundedCornerShape(12.dp),
        )
        if (landscape) Icon(
            painterResource(R.drawable.ic_plus), null, Modifier.padding(start = 11.dp).size(16.dp),
            tint = SoundScapeTheme.colors.onPrimary,
        )
    }
}

