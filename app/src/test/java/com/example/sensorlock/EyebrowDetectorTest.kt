package com.example.sensorlock

import com.example.sensorlock.hardware.BrowScores
import com.example.sensorlock.hardware.EyebrowConfig
import com.example.sensorlock.hardware.EyebrowDetector
import com.example.sensorlock.hardware.EyebrowPhase
import org.junit.Assert.assertEquals
import org.junit.Test

class EyebrowDetectorTest {
    private val neutral = BrowScores(0.15f, 0.12f, 0.11f)
    private val raised = BrowScores(0.34f, 0.30f, 0.29f)

    @Test
    fun verifiesOnlyWhenBothOuterAndInnerBrowScoresHoldForOneSecond() {
        val detector = EyebrowDetector()
        calibrate(detector)
        assertEquals(EyebrowPhase.PARTIAL_RAISE, detector.update(800, 1, raised.copy(right = neutral.right)).phase)
        assertEquals(EyebrowPhase.PARTIAL_RAISE, detector.update(900, 1, raised.copy(inner = neutral.inner)).phase)
        for (time in 1_000L..1_900L step 100L) {
            assertEquals(EyebrowPhase.HOLDING, detector.update(time, 1, raised).phase)
        }
        assertEquals(EyebrowPhase.VERIFIED, detector.update(2_000, 1, raised).phase)
    }

    @Test
    fun rejectsNoFaceMultipleFacesAndFrameGaps() {
        val detector = EyebrowDetector()
        calibrate(detector)
        detector.update(800, 1, raised)
        assertEquals(EyebrowPhase.NO_FACE, detector.update(900, 0, null).phase)
        assertEquals(EyebrowPhase.MULTIPLE_FACES, detector.update(1_000, 2, raised).phase)
        assertEquals(EyebrowPhase.CALIBRATING, detector.update(1_100, 1, neutral).phase)
        for (time in 1_200L..1_800L step 100L) detector.update(time, 1, neutral)
        detector.update(1_900, 1, raised)
        assertEquals(0f, detector.update(3_000, 1, raised).progress, 0.001f)
    }

    @Test
    fun configurableThresholdsAndMinimumFrameCountApply() {
        val strict = EyebrowDetector(EyebrowConfig(minOuterIncrease = 0.25f))
        calibrate(strict)
        assertEquals(EyebrowPhase.READY, strict.update(800, 1, raised).phase)
        val moreFrames = EyebrowDetector(EyebrowConfig(holdFrames = 8))
        calibrate(moreFrames)
        for (time in 800L..1_800L step 200L) {
            assertEquals(EyebrowPhase.HOLDING, moreFrames.update(time, 1, raised).phase)
        }
        moreFrames.update(2_000, 1, raised)
        assertEquals(EyebrowPhase.VERIFIED, moreFrames.update(2_200, 1, raised).phase)
    }

    private fun calibrate(detector: EyebrowDetector) {
        for (time in 0L..600L step 100L) detector.update(time, 1, neutral)
        assertEquals(EyebrowPhase.READY, detector.update(700, 1, neutral).phase)
    }
}
