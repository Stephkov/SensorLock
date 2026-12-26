package com.example.sensorlock.hardware

/** Counts a continuous sequence of observations using camera timestamps in milliseconds. */
internal class FrameRun(private val maxGapMs: Long) {
    var count = 0
        private set
    private var firstMs = 0L
    private var lastMs = 0L

    fun add(timestampMs: Long) {
        if (count == 0 || timestampMs <= lastMs || timestampMs - lastMs > maxGapMs) {
            firstMs = timestampMs
            count = 0
        }
        lastMs = timestampMs
        count++
    }

    fun progress(durationMs: Long, minFrames: Int): Float = if (count == 0) {
        0f
    } else {
        minOf((lastMs - firstMs).toFloat() / durationMs, count.toFloat() / minFrames, 1f)
    }

    fun reset() {
        count = 0
    }
}
