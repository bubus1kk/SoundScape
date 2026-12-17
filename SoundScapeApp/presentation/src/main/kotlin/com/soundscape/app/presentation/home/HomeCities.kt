package com.soundscape.app.presentation.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.presentation.R

@Composable
internal fun HomeCities(
    state: HomeUiState,
    retry: () -> Unit,
    onAction: (HomeAction) -> Unit,
    cityPhoto: @Composable (UUID, Modifier) -> Unit,
    layout: HomeLayout,
    showRefreshBanner: Boolean,
) {
    when (state) {
        HomeUiState.Loading -> HomeLoadingShelf(222.dp, 174.dp, Modifier.testTag("home-loading"))
        is HomeUiState.Content -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!showRefreshBanner && (state.fromCache || state.refreshError != null)) Text(
                stringResource(contentNoticeText(state.refreshError)),
                style = MaterialTheme.typography.bodySmall, color = SoundScapeTheme.colors.textMuted)
            LazyRow(
                modifier = Modifier.testTag("home-city-list"),
                state = rememberLazyListState(),
                horizontalArrangement = Arrangement.spacedBy(if (layout == HomeLayout.Tablet) 16.dp else 12.dp),
            ) {
                items(state.cities, key = { it.id.toString() }) { city ->
                    val open = { onAction(HomeAction.City(city.id, city.playlistId)) }
                    if (layout == HomeLayout.Portrait) HomeCityPhotoTile(city, open, cityPhoto)
                    else HomeCityWideTile(city, open, layout)
                }
            }
            if (state.refreshError != null && !showRefreshBanner) {
                SoundScapeButton(stringResource(R.string.settings_retry), retry, compact = true,
                    loading = state.refreshing)
            }
        }
        is HomeUiState.Empty -> CityNotice(R.string.home_empty,
            if (state.fromCache) R.string.home_cached_empty_description else R.string.home_empty_description,
            R.drawable.ic_map_pin, state.refreshError, state.refreshing, retry)
        is HomeUiState.Error -> CityNotice(R.string.home_error, R.string.home_error_description,
            if (state.error == DomainError.Network) R.drawable.ic_offline else R.drawable.ic_cloud_off,
            state.error, false, retry)
    }
}

@Composable
private fun HomeCityPhotoTile(city: MapPlace, open: () -> Unit, cityPhoto: @Composable (UUID, Modifier) -> Unit) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.width(222.dp).clickable(role = Role.Button, onClick = open),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Surface(color = colors.surfaceAlt, shape = MaterialTheme.shapes.small) {
            Box(Modifier.fillMaxWidth().height(174.dp).testTag("home-city-image-${city.id}"),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_map_pin), null, Modifier.size(24.dp), tint = colors.textMuted)
                if (!city.coverPath.isNullOrBlank()) key(city.coverPath) {
                    cityPhoto(city.id, Modifier.matchParentSize())
                }
            }
        }
        Text(city.title, style = MaterialTheme.typography.labelLarge, color = colors.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HomeCityWideTile(city: MapPlace, open: () -> Unit, layout: HomeLayout) {
    val colors = SoundScapeTheme.colors
    if (layout == HomeLayout.Landscape) {
        Surface(
            Modifier.width(244.dp), color = colors.surface, contentColor = colors.text,
            shape = MaterialTheme.shapes.medium,
        ) {
            Column(
                Modifier.clickable(role = Role.Button, onClick = open)
                    .heightIn(min = 82.dp).padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Row(Modifier.heightIn(min = 24.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(painterResource(R.drawable.ic_map_pin), null, Modifier.size(19.dp), tint = colors.primary)
                    Text(
                        city.title, style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    stringResource(R.string.home_city_music),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.textMuted,
                )
            }
        }
    } else {
        Surface(Modifier.width(224.dp), color = colors.surface, contentColor = colors.text,
            shape = MaterialTheme.shapes.medium) {
            Column(Modifier.heightIn(min = 134.dp).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(city.title, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                val style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp)
                Text(city.description.orEmpty(), style = style, color = colors.textMuted,
                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                SoundScapeButton(
                    stringResource(R.string.home_city_open), open,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp),
                    variant = SoundScapeButtonVariant.Secondary, compact = true,
                )
            }
        }
    }
}

@Composable
private fun CityNotice(title: Int, description: Int, icon: Int, error: DomainError?,
    refreshing: Boolean, retry: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Surface(color = colors.surfaceAlt, contentColor = colors.text, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().heightIn(min = 174.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(color = colors.primarySoft, shape = MaterialTheme.shapes.small) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = colors.primary)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(description), style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted)
                }
            }
            if (error != null) Text(stringResource(errorText(error)),
                style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            SoundScapeButton(stringResource(R.string.settings_retry), retry, compact = true, loading = refreshing)
        }
    }
}
