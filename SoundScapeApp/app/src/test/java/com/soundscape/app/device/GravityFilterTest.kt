package com.soundscape.app.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GravityFilterTest {
    @Test fun rawAccelerometerRemovesStaticGravityAndPreservesAnImpulse() {
        val filter = GravityFilter()
        repeat(5) { assertEquals(0f, filter.magnitude(floatArrayOf(0f, 0f, 9.81f)), 0.001f) }
        assertEquals(16f, filter.magnitude(floatArrayOf(20f, 0f, 9.81f)), 0.001f)
        repeat(20) { filter.magnitude(floatArrayOf(0f, 0f, 9.81f)) }
        assertTrue(filter.magnitude(floatArrayOf(0f, 0f, 9.81f)) < 0.1f)
    }
}
