package com.example.sensorlock.hardware

import kotlin.math.abs

data class BrowScores(val inner: Float, val left: Float, val right: Float) {
    internal fun maxDelta(other: BrowScores): Float =
        maxOf(abs(inner - other.inner), abs(left - other.left), abs(right - other.right))

    internal fun averageWith(sample: BrowScores, count: Int): BrowScores = BrowScores(
        inner + (sample.inner - inner) / count,
        left + (sample.left - left) / count,
        right + (sample.right - right) / count
    )

    internal fun isNeutral(maxScore: Float): Boolean =
        inner in 0f..maxScore && left in 0f..maxScore && right in 0f..maxScore
}

data class EyebrowConfig(
    val neutralMs: Long = 700,
    val neutralFrames: Int = 6,
    val maxNeutralScore: Float = 0.55f,
    val neutralVariation: Float = 0.13f,
    val minInnerIncrease: Float = 0.10f,
    val minOuterIncrease: Float = 0.12f,
    val holdMs: Long = 1_000,
    val holdFrames: Int = 6,
    val maxFrameGapMs: Long = 350
)

enum class EyebrowPhase {
    NO_FACE, MULTIPLE_FACES, ALIGN_FACE, CALIBRATING, READY, PARTIAL_RAISE, HOLDING, VERIFIED
}

data class EyebrowReading(val phase: EyebrowPhase, val progress: Float = 0f)

class EyebrowDetector(private val config: EyebrowConfig = EyebrowConfig()) {
    private val neutralRun = FrameRun(config.maxFrameGapMs)
    private val raisedRun = FrameRun(config.maxFrameGapMs)
    private var neutralAverage: BrowScores? = null
    private var baseline: BrowScores? = null

    fun update(timestampMs: Long, faceCount: Int, scores: BrowScores?): EyebrowReading {
        if (faceCount != 1 || scores == null) {
            neutralRun.reset()
            raisedRun.reset()
            neutralAverage = null
            baseline = null
            val phase = when {
                faceCount == 0 -> EyebrowPhase.NO_FACE
                faceCount > 1 -> EyebrowPhase.MULTIPLE_FACES
                else -> EyebrowPhase.ALIGN_FACE
            }
            return EyebrowReading(phase)
        }

        val reference = baseline ?: return calibrate(timestampMs, scores)
        val innerRaised = scores.inner - reference.inner >= config.minInnerIncrease
        val leftRaised = scores.left - reference.left >= config.minOuterIncrease
        val rightRaised = scores.right - reference.right >= config.minOuterIncrease
        if (!innerRaised || !leftRaised || !rightRaised) {
            raisedRun.reset()
            val phase = if (leftRaised || rightRaised) EyebrowPhase.PARTIAL_RAISE else EyebrowPhase.READY
            return EyebrowReading(phase)
        }

        raisedRun.add(timestampMs)
        val progress = raisedRun.progress(config.holdMs, config.holdFrames)
        return EyebrowReading(
            if (progress == 1f) EyebrowPhase.VERIFIED else EyebrowPhase.HOLDING, progress
        )
    }

    private fun calibrate(timestampMs: Long, scores: BrowScores): EyebrowReading {
        if (!scores.isNeutral(config.maxNeutralScore)) {
            neutralRun.reset()
            neutralAverage = null
            return EyebrowReading(EyebrowPhase.CALIBRATING)
        }
        val average = neutralAverage ?: scores
        if (scores.maxDelta(average) > config.neutralVariation) neutralRun.reset()
        neutralRun.add(timestampMs)
        neutralAverage = average.averageWith(scores, neutralRun.count)
        val progress = neutralRun.progress(config.neutralMs, config.neutralFrames)
        if (progress == 1f) {
            baseline = neutralAverage
            return EyebrowReading(EyebrowPhase.READY)
        }
        return EyebrowReading(EyebrowPhase.CALIBRATING, progress)
    }
}
