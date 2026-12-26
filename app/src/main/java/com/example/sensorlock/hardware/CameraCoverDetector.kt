package com.example.sensorlock.hardware

import java.nio.ByteBuffer
import kotlin.math.abs

object CameraLuminance {
    fun average(
        yPlane: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        step: Int = 4
    ): Float {
        require(rowStride > 0 && pixelStride > 0 && left >= 0 && top >= 0)
        require(width > 0 && height > 0 && step > 0)
        val origin = yPlane.position()
        var sum = 0L
        var count = 0
        for (row in top until top + height step step) {
            val offset = origin + row * rowStride
            for (column in left until left + width step step) {
                sum += yPlane.get(offset + column * pixelStride).toInt() and 0xff
                count++
            }
        }
        return sum.toFloat() / count
    }
}

data class CameraCoverConfig(
    val minimumBaseline: Float = 65f,
    val baselineVariation: Float = 18f,
    val baselineMs: Long = 700,
    val baselineFrames: Int = 8,
    val maximumDarkLuminance: Float = 50f,
    val maximumDarkRatio: Float = 0.35f,
    val darkMs: Long = 2_000,
    val darkFrames: Int = 12,
    val maxFrameGapMs: Long = 350
)

enum class CameraCoverPhase { TOO_DARK, CALIBRATING, READY, HOLDING, VERIFIED }

data class CameraCoverReading(
    val phase: CameraCoverPhase,
    val luminance: Float,
    val progress: Float = 0f
)

class CameraCoverDetector(private val config: CameraCoverConfig = CameraCoverConfig()) {
    private val brightRun = FrameRun(config.maxFrameGapMs)
    private val darkRun = FrameRun(config.maxFrameGapMs)
    private var brightAverage = 0f
    private var baseline: Float? = null

    fun update(timestampMs: Long, luminance: Float): CameraCoverReading {
        require(luminance in 0f..255f)
        val reference = baseline ?: return calibrate(timestampMs, luminance)
        if (luminance > minOf(config.maximumDarkLuminance, reference * config.maximumDarkRatio)) {
            darkRun.reset()
            return CameraCoverReading(CameraCoverPhase.READY, luminance)
        }
        darkRun.add(timestampMs)
        val progress = darkRun.progress(config.darkMs, config.darkFrames)
        val phase = if (progress == 1f) CameraCoverPhase.VERIFIED else CameraCoverPhase.HOLDING
        return CameraCoverReading(phase, luminance, progress)
    }

    private fun calibrate(timestampMs: Long, luminance: Float): CameraCoverReading {
        if (luminance < config.minimumBaseline) {
            brightRun.reset()
            return CameraCoverReading(CameraCoverPhase.TOO_DARK, luminance)
        }
        if (abs(luminance - brightAverage) > config.baselineVariation) brightRun.reset()
        brightRun.add(timestampMs)
        brightAverage += (luminance - brightAverage) / brightRun.count
        val progress = brightRun.progress(config.baselineMs, config.baselineFrames)
        if (progress == 1f) {
            baseline = brightAverage
            return CameraCoverReading(CameraCoverPhase.READY, luminance)
        }
        return CameraCoverReading(CameraCoverPhase.CALIBRATING, luminance, progress)
    }
}
