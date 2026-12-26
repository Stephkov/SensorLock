package com.example.sensorlock.hardware

import kotlin.math.abs
import kotlin.math.sqrt

data class ShakeConfig(
    val thresholdG: Float = 1.25f,
    val quietThresholdG: Float = 0.35f,
    val cooldownMs: Long = 420,
    val quietMs: Long = 80,
    val windowMs: Long = 5_000
)

class ShakeDetector(private val config: ShakeConfig = ShakeConfig()) {
    var count: Int = 0
        private set
    var deadlineMs: Long? = null
        private set
    private var lastShakeMs: Long? = null
    private var quietSinceMs: Long? = null
    private var armed = true

    fun update(timestampMs: Long, x: Float, y: Float, z: Float): Int {
        expire(timestampMs)
        if (count == TARGET) return count
        val netG = abs(sqrt(x * x + y * y + z * z) / STANDARD_GRAVITY - 1f)

        if (netG <= config.quietThresholdG) {
            val quietStart = quietSinceMs ?: timestampMs.also { quietSinceMs = it }
            if (timestampMs - quietStart >= config.quietMs) armed = true
            return count
        }
        quietSinceMs = null
        if (netG < config.thresholdG || !armed) return count
        armed = false
        if (lastShakeMs?.let { timestampMs - it < config.cooldownMs } == true) return count

        lastShakeMs = timestampMs
        if (count == 0) deadlineMs = timestampMs + config.windowMs
        count++
        if (count == TARGET) deadlineMs = null
        return count
    }

    fun expire(nowMs: Long): Int {
        if (deadlineMs?.let { nowMs >= it } == true) {
            count = 0
            deadlineMs = null
        }
        return count
    }

    companion object {
        const val TARGET = 3
        const val STANDARD_GRAVITY = 9.80665f
    }
}
