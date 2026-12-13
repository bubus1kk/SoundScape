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
