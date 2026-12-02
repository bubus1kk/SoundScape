package com.soundscape.app.device

import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.GeofenceRadius
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeofenceDeliveryTest {
    @Test fun theDefaultIsOptOutWithOnlySupportedRadii() {
        assertFalse(DiscoveryPreferences().geofencingEnabled)
        assertEquals(listOf(100, 250, 500), GeofenceRadius.entries.map { it.meters })
        assertTrue(MAX_ACTIVE_ZONES in 1..100)
    }

    @Test fun previousRegistrationCannotMatchTheReplacement() {
        val place = UUID.randomUUID()
        assertNotEquals(requestId(place, "original"), requestId(place, "replacement"))
        assertEquals(requestId(place, "current"), requestId(place, "current"))
    }

    @Test fun globalCooldownCoversOverlappingZonesAndClockRollback() {
        val first = 60_000L
        assertTrue(cooldownElapsed(0, first))
        assertFalse(cooldownElapsed(first, first))
        assertFalse(cooldownElapsed(first, first - 1))
        assertFalse(cooldownElapsed(first, first + NOTIFICATION_COOLDOWN_MS - 1))
        assertTrue(cooldownElapsed(first, first + NOTIFICATION_COOLDOWN_MS))
    }
}
