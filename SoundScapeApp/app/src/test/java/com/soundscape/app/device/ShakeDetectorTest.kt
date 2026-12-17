package com.soundscape.app.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShakeDetectorTest {
    @Test fun singleImpulseAndOrdinaryMotionNeverTrigger() {
        val detector = ShakeDetector()
        assertFalse(detector.sample(0, 30f))
        assertFalse(detector.sample(20, 20f))
        assertEquals(ShakeSample.Spacing, detector.decision)
        for (time in 40L..600L step 20L) assertFalse(detector.sample(time, 6f))
        assertEquals(0, detector.impulseCount)
    }

    @Test fun requiresSeparatedStrongSamplesWithinTheWindow() {
        val detector = ShakeDetector()
        assertFalse(detector.sample(0, 0f, 9.8f, 0f))
        assertFalse(detector.sample(20, 13f, 0f, 0f))
        assertFalse(detector.sample(30, 13f, 0f, 0f))
        assertFalse(detector.sample(600, 13f, 0f, 0f))
        assertFalse(detector.sample(670, 0f, -13f, 0f))
        assertTrue(detector.sample(740, 0f, 0f, 13f))
    }

    @Test fun cooldownSurvivesListenerRestartAndAllowsLaterGestures() {
        val detector = ShakeDetector()
        assertFalse(detector.sample(0, 13f, 0f, 0f))
        assertFalse(detector.sample(60, 13f, 0f, 0f))
        assertTrue(detector.sample(120, 13f, 0f, 0f))
        detector.resetSamples()
        assertFalse(detector.sample(1000, 13f, 0f, 0f))
        assertFalse(detector.sample(4120, 13f, 0f, 0f))
        assertFalse(detector.sample(4180, 13f, 0f, 0f))
        assertTrue(detector.sample(4240, 13f, 0f, 0f))
    }

    @Test fun restartingCollectionDiscardsSamplesFromPreviousForeground() {
        val detector = ShakeDetector()
        assertFalse(detector.sample(0, 13f, 0f, 0f))
        assertFalse(detector.sample(60, 13f, 0f, 0f))
        detector.resetSamples()
        assertFalse(detector.sample(120, 13f, 0f, 0f))
    }
}
