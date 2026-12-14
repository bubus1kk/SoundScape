package com.soundscape.app.presentation.map

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint

private const val HALF_TURN = 180.0
private const val FULL_TURN = 360.0

/** Converts a center position from a wrapped map camera into a validated selection. */
internal fun coordinatePickerPoint(latitude: Double, longitude: Double): GeoPoint? {
    val wrapped = longitude % FULL_TURN
    val normalized = when {
        wrapped > HALF_TURN -> wrapped - FULL_TURN
        wrapped < -HALF_TURN -> wrapped + FULL_TURN
        else -> wrapped
    }
    return (GeoPoint.create(latitude, normalized) as? DomainResult.Success)?.value
}

// MapLibre can shift the last bits of a coordinate when projecting a restored camera.
private const val PROJECTION_EPSILON_DEGREES = 1e-12

internal fun restoredPickerCenter(center: GeoPoint?, saved: DoubleArray?): GeoPoint? {
    if (center == null || saved == null) return center
    val (latitude, longitude) = saved
    return if (kotlin.math.abs(center.latitude - latitude) <= PROJECTION_EPSILON_DEGREES &&
        kotlin.math.abs(center.longitude - longitude) <= PROJECTION_EPSILON_DEGREES
    ) coordinatePickerPoint(latitude, longitude) else center
}
