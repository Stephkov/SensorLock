package com.example.sensorlock

import com.example.sensorlock.hardware.CameraCoverDetector
import com.example.sensorlock.hardware.CameraCoverPhase
import com.example.sensorlock.hardware.CameraLuminance
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraCoverDetectorTest {
    @Test
    fun readsUnsignedLuminanceWithCropAndPlaneStrides() {
        val bytes = ByteArray(28) { 7 }.apply {
            this[11] = 200.toByte()
            this[13] = 40
            this[19] = 80
            this[21] = 240.toByte()
        }
        val plane = ByteBuffer.wrap(bytes).apply { position(1) }
        val luminance = CameraLuminance.average(plane, 8, 2, 1, 1, 2, 2, step = 1)
        assertEquals(140f, luminance, 0.001f)
        assertEquals(1, plane.position())
    }

    @Test
    fun darkStartCannotVerifyAndCoverMustBeContinuousForTwoSeconds() {
        val detector = CameraCoverDetector()
        for (time in 0L..3_000L step 100L) {
            assertEquals(CameraCoverPhase.TOO_DARK, detector.update(time, 15f).phase)
        }
        for (time in 3_100L..3_800L step 100L) detector.update(time, 120f)
        assertEquals(CameraCoverPhase.READY, detector.update(3_900, 51f).phase)
        for (time in 4_000L..5_900L step 100L) {
            assertEquals(CameraCoverPhase.HOLDING, detector.update(time, 26f).phase)
        }
        assertEquals(CameraCoverPhase.VERIFIED, detector.update(6_000, 26f).phase)
    }

    @Test
    fun brightFrameOrLongFrameGapRestartsHold() {
        val detector = CameraCoverDetector()
        for (time in 0L..700L step 100L) detector.update(time, 100f)
        for (time in 800L..1_600L step 100L) detector.update(time, 25f)
        assertEquals(CameraCoverPhase.READY, detector.update(1_700, 36f).phase)
        assertEquals(0f, detector.update(1_800, 25f).progress, 0.001f)
        assertEquals(0f, detector.update(4_000, 25f).progress, 0.001f)
    }
}
