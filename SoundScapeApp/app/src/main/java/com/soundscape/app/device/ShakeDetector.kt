package com.soundscape.app.device

import kotlin.math.sqrt

/** Recognizes a cluster of strong acceleration samples using monotonic sensor time. */
internal class ShakeDetector(
    private val threshold: Float = 12f,
    private val windowMs: Long = 450,
    private val cooldownMs: Long = 4_000,
    private val sampleCount: Int = 3,
    private val minSampleGapMs: Long = 45,
) {
    private val impulses = ArrayDeque<Long>()
    private var lastShake: Long? = null

    /** Clears the partial gesture when the foreground collection stops. */
    fun resetSamples() = impulses.clear()

    /** Returns true exactly when a gesture is accepted. */
    fun sample(timeMs: Long, x: Float, y: Float, z: Float): Boolean {
        val strongEnough = sqrt(x * x + y * y + z * z) >= threshold
        val inCooldown = lastShake?.let { timeMs - it < cooldownMs } == true
        val tooSoon = impulses.lastOrNull()?.let { timeMs - it < minSampleGapMs } == true
        if (!strongEnough || inCooldown || tooSoon) return false

        while (impulses.firstOrNull()?.let { timeMs - it > windowMs } == true) impulses.removeFirst()
        impulses.addLast(timeMs)
        val accepted = impulses.size >= sampleCount
        if (accepted) {
            resetSamples()
            lastShake = timeMs
        }
        return accepted
    }
}
