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
    internal var decision = ShakeSample.BelowThreshold
        private set
    internal val impulseCount get() = impulses.size
    internal var acceptedImpulseCount = 0
        private set

    /** Clears the partial gesture when the foreground collection stops. */
    fun resetSamples() = impulses.clear()

    /** Returns true exactly when a gesture is accepted. */
    fun sample(timeMs: Long, x: Float, y: Float, z: Float): Boolean =
        sample(timeMs, sqrt(x * x + y * y + z * z))

    fun sample(timeMs: Long, acceleration: Float): Boolean {
        while (impulses.firstOrNull()?.let { timeMs - it > windowMs } == true) impulses.removeFirst()
        val inCooldown = lastShake?.let { timeMs - it < cooldownMs } == true
        val tooSoon = impulses.lastOrNull()?.let { timeMs - it < minSampleGapMs } == true
        decision = when {
            !acceleration.isFinite() || acceleration < threshold -> ShakeSample.BelowThreshold
            inCooldown -> ShakeSample.Cooldown
            tooSoon -> ShakeSample.Spacing
            else -> {
                impulses.addLast(timeMs)
                if (impulses.size >= sampleCount) ShakeSample.Accepted else ShakeSample.Collecting
            }
        }
        if (decision == ShakeSample.Accepted) {
            acceptedImpulseCount = impulses.size
            resetSamples()
            lastShake = timeMs
        }
        return decision == ShakeSample.Accepted
    }
}

internal enum class ShakeSample { BelowThreshold, Cooldown, Spacing, Collecting, Accepted }
