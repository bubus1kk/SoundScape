package com.soundscape.app.presentation.map

import com.soundscape.app.core.domain.model.GeoPoint

sealed interface CoordinatePickerLocation {
    data class Fixed(val point: GeoPoint) : CoordinatePickerLocation
    data object Denied : CoordinatePickerLocation
    data object Unavailable : CoordinatePickerLocation
    data class SettingsRequired(val open: () -> Unit) : CoordinatePickerLocation
}
