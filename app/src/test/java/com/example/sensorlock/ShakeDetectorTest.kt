package com.example.sensorlock

import com.example.sensorlock.hardware.ShakeDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShakeDetectorTest {
    @Test
    fun ignoresGravityInAnyOrientationAndOrdinaryMovement() {
        val detector = ShakeDetector()
        val g = ShakeDetector.STANDARD_GRAVITY
        assertEquals(0, detector.update(0, g, 0f, 0f))
        assertEquals(0, detector.update(100, 0f, -g, 0f))
        assertEquals(0, detector.update(200, 0f, 0f, g))
        assertEquals(0, detector.update(300, g, 0.8f * g, 0.2f * g))
    }

    @Test
    fun needsThreeDistinctPulsesWithCooldownAndQuietRearming() {
        val detector = ShakeDetector()
        assertEquals(1, pulse(detector, 100))
        assertEquals(1, pulse(detector, 170))
        quiet(detector, 200)
        assertEquals(1, pulse(detector, 390))
        quiet(detector, 440)
        assertEquals(2, pulse(detector, 600))
        quiet(detector, 680)
        assertEquals(3, pulse(detector, 1_100))
        assertNull(detector.deadlineMs)
    }

    @Test
    fun expiredWindowClearsProgressWithoutAnotherSensorEvent() {
        val detector = ShakeDetector()
        pulse(detector, 100)
        quiet(detector, 200)
        pulse(detector, 1_000)
        assertEquals(2, detector.expire(5_099))
        assertEquals(0, detector.expire(5_100))
        quiet(detector, 5_150)
        assertEquals(1, pulse(detector, 5_600))
    }

    private fun pulse(detector: ShakeDetector, now: Long): Int =
        detector.update(now, ShakeDetector.STANDARD_GRAVITY * 2.6f, 0f, 0f)

    private fun quiet(detector: ShakeDetector, now: Long) {
        detector.update(now, 0f, 0f, ShakeDetector.STANDARD_GRAVITY)
        detector.update(now + 90, 0f, 0f, ShakeDetector.STANDARD_GRAVITY)
    }
}
