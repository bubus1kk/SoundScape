package com.soundscape.app.presentation.map

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

@Composable
internal fun MapSessionPanels(
    panel: MapPanel?, layer: MapLayer, guest: Boolean, close: () -> Unit, signIn: () -> Unit,
    chooseLayer: (MapLayer) -> Unit, random: () -> Unit,
) {
    when (panel) {
        MapPanel.Layers -> MapLayersSheet(layer, guest, close, signIn, chooseLayer)
        MapPanel.Filters -> MapActionSheet(
            R.string.map_filters, R.string.map_filters_unavailable, R.string.map_panel_done, close, close,
            R.drawable.ic_sliders_horizontal,
        )
        MapPanel.AddPin -> if (guest) {
            MapActionSheet(
                R.string.map_add_pin, R.string.map_add_guest, R.string.map_sign_in, close, signIn,
                R.drawable.ic_lock, R.string.map_add_guest_detail,
            )
        } else {
            MapActionSheet(
                R.string.map_add_pin, R.string.map_add_unavailable, R.string.map_panel_done, close, close,
                R.drawable.ic_lock,
            )
        }
        MapPanel.Random -> MapActionSheet(
            R.string.map_random, R.string.map_random_description, R.string.map_random_action, close, random,
            R.drawable.ic_dice_5, R.string.map_random_detail,
        )
        null -> Unit
    }
}

@Composable
private fun MapActionSheet(
    @StringRes title: Int, @StringRes message: Int, @StringRes action: Int,
    close: () -> Unit, proceed: () -> Unit, @DrawableRes icon: Int, @StringRes detail: Int? = null,
) {
    val colors = SoundScapeTheme.colors
    MapSheet(title, close) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SoundScapeTheme.spacing.space12),
        ) {
            Icon(painterResource(icon), null, Modifier.size(28.dp), tint = colors.primary)
            Text(stringResource(message), style = MaterialTheme.typography.bodyMedium, color = colors.text)
        }
        if (detail != null) {
            Spacer(Modifier.weight(1f))
            Text(stringResource(detail), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
        }
        Spacer(Modifier.weight(1f))
        SoundScapeButton(
            stringResource(action), proceed, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
        )
    }
}

internal fun openAccountMapPanel(
    requested: MapPanel, model: MapViewModel, random: RandomPlace,
    picker: (() -> Unit)?, account: MapAccount?, open: (MapPanel) -> Unit,
) {
    if (requested == MapPanel.AddPin && account != null && picker != null) picker()
    else openMapPanel(requested, model, random, open)
}

internal fun openMapPanel(panel: MapPanel, model: MapViewModel, random: RandomPlace, open: (MapPanel) -> Unit) {
    if (panel == MapPanel.Random && random.busy) return
    model.discovery.cancelRandom()
    open(panel)
}

internal fun MapViewModel.clearMapLayerSelection() {
    select(null)
    discovery.dismissNearby()
    discovery.cancelRandom()
}

@Composable
internal fun SessionPanels(
    model: MapViewModel, actions: MapDeviceActions, account: MapAccount?,
    panel: MapPanel?, layer: MapLayer, dismiss: () -> Unit, change: (MapLayer) -> Unit,
) {
    MapSessionPanels(
        panel, layer, guest = account == null, close = { dismiss() },
        signIn = { dismiss(); actions.onSignIn() },
        chooseLayer = {
            model.clearMapLayerSelection()
            change(it)
            dismiss()
        },
        random = {
            dismiss()
            if (layer == MapLayer.Own) change(MapLayer.Public)
            model.discovery.chooseRandomPlace()
        },
    )
}
