package com.soundscape.app.presentation.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.util.UUID

internal data class MapOwnState(
    val places: MapPlacesState,
    val select: (UUID?) -> Unit,
    val retry: () -> Unit,
)

@Composable
internal fun rememberOwnMap(
    account: MapAccount?, model: MapAccountViewModel?, enabled: Boolean, refresh: Int,
): MapOwnState {
    var state by remember(account, enabled) { mutableStateOf(MapPlacesState()) }
    var selectedId by remember(account, enabled) { mutableStateOf<UUID?>(null) }
    var attempt by remember(account, enabled) { mutableIntStateOf(0) }
    LaunchedEffect(account, model, enabled, attempt, refresh) {
        if (enabled && account != null && model != null) {
            state = state.copy(load = MapPlacesLoad.Initial, error = null)
            state = model.load(account)
        }
    }
    val selected = state.places.firstOrNull { it.id == selectedId }
    return MapOwnState(state.copy(selected = selected), { selectedId = it }, { attempt++ })
}
