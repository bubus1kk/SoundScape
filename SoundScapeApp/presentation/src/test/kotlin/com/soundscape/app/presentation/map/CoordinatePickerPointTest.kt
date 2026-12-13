package com.soundscape.app.presentation.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CoordinatePickerPointTest {
    @Test
    fun keepsExactCoordinatesWithinTheDomainRange() {
        val latitude = 48.860642178
        val longitude = 2.337642961
        val point = requireNotNull(coordinatePickerPoint(latitude, longitude))

        assertEquals(latitude, point.latitude, 0.0)
        assertEquals(longitude, point.longitude, 0.0)
        assertNotNull(coordinatePickerPoint(90.0, 180.0))
        assertNotNull(coordinatePickerPoint(-90.0, -180.0))
    }

    @Test
    fun wrapsBothDirectionsAcrossTheAntimeridian() {
        assertEquals(-179.75, requireNotNull(coordinatePickerPoint(0.0, 180.25)).longitude, 0.0)
        assertEquals(179.75, requireNotNull(coordinatePickerPoint(0.0, -540.25)).longitude, 0.0)
    }

    @Test
    fun rejectsInvalidPointsWithoutUsingAnOriginFallback() {
        assertNull(coordinatePickerPoint(90.01, 0.0))
        assertNull(coordinatePickerPoint(Double.NaN, 0.0))
        assertNull(coordinatePickerPoint(0.0, Double.POSITIVE_INFINITY))
    }
}
