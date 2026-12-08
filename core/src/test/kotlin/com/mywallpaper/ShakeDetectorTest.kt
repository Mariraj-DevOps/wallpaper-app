package com.mywallpaper

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShakeDetectorTest {
    private val g = 9.80665f

    /** One sample along z at [gForce] g. */
    private fun ShakeDetector.peak(gForce: Float, t: Long) = onSample(0f, 0f, gForce * g, t)

    @Test fun stillPhoneNeverShakes() {
        val d = ShakeDetector(Sensitivity.MEDIUM)
        for (i in 0 until 100) assertFalse(d.onSample(0f, 0f, 9.8f, i * 20L))
    }

    @Test fun twoPeaksWithin600msIsShake() {
        val d = ShakeDetector(Sensitivity.MEDIUM)
        assertFalse(d.peak(3f, 0))
        assertTrue(d.peak(3f, 300))
    }

    @Test fun peaksTooFarApartIsNotShake() {
        val d = ShakeDetector(Sensitivity.MEDIUM)
        assertFalse(d.peak(3f, 0))
        assertFalse(d.peak(3f, 900))
    }

    @Test fun cooldownSuppressesSecondShake() {
        val d = ShakeDetector(Sensitivity.MEDIUM)
        d.peak(3f, 0)
        assertTrue(d.peak(3f, 300))
        assertFalse(d.peak(3f, 500))
        assertFalse(d.peak(3f, 800))
        assertFalse(d.peak(3f, 2000))
        assertTrue(d.peak(3f, 2300))
    }

    @Test fun highSensitivityTriggersOnSmallerShake() {
        val high = ShakeDetector(Sensitivity.HIGH)
        high.peak(2.2f, 0)
        assertTrue(high.peak(2.2f, 300))

        val medium = ShakeDetector(Sensitivity.MEDIUM)
        medium.peak(2.2f, 0)
        assertFalse(medium.peak(2.2f, 300))
    }

    @Test fun peaksCloserThan100msCountOnce() {
        val d = ShakeDetector(Sensitivity.MEDIUM)
        assertFalse(d.peak(3f, 0))
        assertFalse(d.peak(3f, 40)) // same jolt, not a second peak
        assertTrue(d.peak(3f, 300))
    }
}
