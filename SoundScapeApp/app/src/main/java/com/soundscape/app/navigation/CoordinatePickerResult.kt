package com.soundscape.app.navigation

import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavBackStackEntry
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint

private const val PICKER_RESULT = "coordinatePickerResult"

internal fun NavBackStackEntry.coordinatePickerResults() =
    savedStateHandle.getStateFlow<DoubleArray?>(PICKER_RESULT, null)

internal fun NavBackStackEntry.takeCoordinatePickerResult(): GeoPoint? = savedStateHandle.takePickerResult()

internal fun SavedStateHandle.publishPickerResult(point: GeoPoint) {
    set(PICKER_RESULT, doubleArrayOf(point.latitude, point.longitude))
}

internal fun SavedStateHandle.takePickerResult(): GeoPoint? {
    val payload = get<DoubleArray>(PICKER_RESULT) ?: return null
    set<DoubleArray?>(PICKER_RESULT, null)
    return decodePickerResult(payload)
}

internal fun decodePickerResult(payload: DoubleArray): GeoPoint? =
    if (payload.size == 2) validatedPickerPoint(payload[0], payload[1]) else null

internal fun validatedPickerPoint(latitude: Double, longitude: Double): GeoPoint? =
    (GeoPoint.create(latitude, longitude) as? DomainResult.Success)?.value
