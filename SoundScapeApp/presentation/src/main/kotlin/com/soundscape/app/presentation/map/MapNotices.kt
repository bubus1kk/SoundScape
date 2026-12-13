package com.soundscape.app.presentation.map

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

@Composable
internal fun BoxScope.MapPlacesStatus(
    state: MapPlacesState, noMarkers: Boolean, offline: Boolean, compact: Boolean, retry: () -> Unit,
) {
    val spacing = SoundScapeTheme.spacing
    val bannerModifier = Modifier.align(Alignment.TopStart).padding(
        start = spacing.space12, end = spacing.space48 + spacing.space24, top = 75.dp,
    )
    if (offline) {
        MapNotice(
            R.string.map_offline_title, R.drawable.ic_offline, bannerModifier,
            if (noMarkers) R.string.map_offline_no_places else R.string.map_offline_places,
        )
        return
    }
    when {
        state.loading && !noMarkers -> MapNotice(
            R.string.map_places_refresh_title, R.drawable.ic_refresh_cw, bannerModifier,
            R.string.map_places_refresh_description,
        )
        state.load == MapPlacesLoad.Initial -> MapNotice(
            R.string.map_places_loading, R.drawable.ic_refresh_cw, bannerModifier,
            R.string.map_places_loading_description,
        )
        state.error != null -> if (noMarkers) {
            val errorModifier = if (compact) Modifier.padding(top = 64.dp, end = 48.dp) else Modifier
            MapPlacesError(retry, errorModifier)
        } else {
            MapNotice(
                R.string.map_places_stale, R.drawable.ic_alert, bannerModifier, R.string.map_places_stale_description,
            )
        }
        state.isEmptyViewport(noMarkers) -> MapNotice(
            R.string.map_places_empty, R.drawable.ic_map_pin,
            Modifier.align(Alignment.TopStart).padding(start = 12.dp, end = 72.dp, top = 130.dp),
            R.string.map_places_empty_description,
        )
        else -> {
            val message = placesNotice(state) ?: return
            MapNotice(message, if (state.loading) R.drawable.ic_refresh_cw else R.drawable.ic_map_pin, bannerModifier)
        }
    }
}

private fun MapPlacesState.isEmptyViewport(noMarkers: Boolean): Boolean = loaded && !loading && !needsZoom && noMarkers

private fun placesNotice(state: MapPlacesState): Int? = when {
    state.needsZoom -> R.string.map_zoom_in
    state.load == MapPlacesLoad.Retry -> R.string.map_places_retrying
    state.loading -> null
    state.partial -> R.string.map_results_limited
    else -> null
}

@Composable
internal fun OfflineMapPlaceholder() {
    val colors = SoundScapeTheme.colors
    Box(Modifier.fillMaxSize().background(colors.surfaceAlt)) {
        Column(
            Modifier.align(Alignment.TopCenter).padding(start = 24.dp, end = 24.dp, top = 186.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.map_tiles_offline),
                modifier = Modifier.padding(horizontal = 42.dp),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                color = colors.text,
            )
            Text(
                stringResource(R.string.map_tiles_offline_description),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = colors.textMuted,
            )
        }
    }
}

@Composable
internal fun MapNotice(
    message: Int, @DrawableRes icon: Int, modifier: Modifier, description: Int? = null,
    compact: Boolean = false,
) {
    val spacing = SoundScapeTheme.spacing
    val colors = SoundScapeTheme.colors
    Surface(
        if (description == null) modifier else modifier.fillMaxWidth(),
        color = colors.surface, shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            Modifier.heightIn(min = if (description == null || compact) 0.dp else 75.dp).padding(spacing.space12),
            horizontalArrangement = Arrangement.spacedBy(spacing.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, Modifier.size(spacing.space20), tint = colors.primary)
            Column(
                modifier = if (description == null) Modifier else Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (compact) spacing.space4 else 0.dp),
            ) {
                Text(
                    stringResource(message), style = MaterialTheme.typography.labelMedium, color = colors.text,
                    fontWeight = if (description == null) FontWeight.Normal else FontWeight.SemiBold,
                )
                if (description != null) {
                    Text(
                        stringResource(description), style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                    )
                }
            }
        }
    }
}
