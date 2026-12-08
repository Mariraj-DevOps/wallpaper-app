package com.mywallpaper

import kotlin.math.sqrt

enum class Sensitivity(val thresholdG: Float) { LOW(3.0f), MEDIUM(2.5f), HIGH(2.0f) }

/**
 * Detects a deliberate shake from raw accelerometer samples: two peaks above the
 * threshold within 600 ms (peaks at least 100 ms apart), then a 1500 ms cooldown.
 */
class ShakeDetector(var sensitivity: Sensitivity) {
    private var lastPeakMs = NONE
    private var cooldownUntilMs = NONE

    /** x, y, z in m/s². Returns true once per detected shake. */
    fun onSample(x: Float, y: Float, z: Float, timeMs: Long): Boolean {
        if (cooldownUntilMs != NONE && timeMs < cooldownUntilMs) return false
        val gForce = sqrt(x * x + y * y + z * z) / GRAVITY
        if (gForce <= sensitivity.thresholdG) return false

        val last = lastPeakMs
        if (last != NONE && timeMs - last < MIN_PEAK_GAP_MS) return false // same jolt
        if (last != NONE && timeMs - last <= SHAKE_WINDOW_MS) {
            lastPeakMs = NONE
            cooldownUntilMs = timeMs + COOLDOWN_MS
            return true
        }
        lastPeakMs = timeMs
        return false
    }

    private companion object {
        const val GRAVITY = 9.80665f
        const val NONE = Long.MIN_VALUE
        const val MIN_PEAK_GAP_MS = 100L
        const val SHAKE_WINDOW_MS = 600L
        const val COOLDOWN_MS = 1500L
    }
}
