package com.soundscape.app.presentation.map

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

internal enum class MapPanel { Layers, Filters, AddPin, Random }

internal enum class MapLayer(@param:androidx.annotation.StringRes val label: Int, @param:DrawableRes val icon: Int) {
    Public(R.string.map_layer_public, R.drawable.ic_music),
    Cities(R.string.map_layer_cities, R.drawable.ic_map_pin),
    Own(R.string.map_layer_own, R.drawable.ic_ss09_user),
}

internal fun MapLayer.withNearbyResults(nearby: NearbyPlaces): MapLayer =
    if (this == MapLayer.Own && nearby.resultMarkers() != null) MapLayer.Public else this

@Composable
internal fun MapLayersSheet(
    selected: MapLayer, guest: Boolean, close: () -> Unit, signIn: () -> Unit, select: (MapLayer) -> Unit,
) {
    var draft by rememberSaveable(selected) { mutableStateOf(selected) }
    val signInNeeded = guest && draft == MapLayer.Own
    val colors = SoundScapeTheme.colors
    MapSheet(R.string.map_layers, close) {
        Text(stringResource(R.string.map_layers_description), color = colors.textMuted,
            style = MaterialTheme.typography.bodyMedium)
        MapLayer.entries.forEach { layer ->
            LayerOption(layer, layer == draft && !signInNeeded) { draft = layer }
        }
        Spacer(Modifier.weight(1f))
        if (signInNeeded) {
            Text(stringResource(R.string.map_layer_requires_sign_in), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
        SoundScapeButton(
            stringResource(if (signInNeeded) R.string.map_sign_in else R.string.map_panel_done),
            if (signInNeeded) signIn else { { select(draft) } }, Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
        )
    }
}

@Composable
private fun LayerOption(layer: MapLayer, selected: Boolean, onSelect: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val spacing = SoundScapeTheme.spacing
    Row(
        Modifier.fillMaxWidth().heightIn(min = spacing.space48)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = spacing.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.space16),
    ) {
        Icon(painterResource(layer.icon), null, tint = if (selected) colors.primary else colors.textMuted)
        Text(stringResource(layer.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Box(
            Modifier.size(22.dp).background(if (selected) colors.primary else colors.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(spacing.space8).background(colors.onPrimary, CircleShape))
        }
    }
}
