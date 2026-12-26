package com.example.sensorlock.hardware

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

class ShakeSensor(context: Context) {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var listener: SensorEventListener? = null
    private var timeout: Runnable? = null

    fun start(onCount: (Int) -> Unit): Boolean {
        stop()
        val sensorManager = manager ?: return false
        val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false
        val detector = ShakeDetector()
        val callback = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (listener !== this) return
                val previousCount = detector.count
                val previousDeadline = detector.deadlineMs
                val count = detector.update(
                    event.timestamp / 1_000_000, event.values[0], event.values[1], event.values[2]
                )
                if (previousDeadline != detector.deadlineMs) {
                    timeout?.let(handler::removeCallbacks)
                    timeout = null
                    detector.deadlineMs?.let { deadline ->
                        val task = Runnable {
                            if (listener === this) onCount(detector.expire(SystemClock.elapsedRealtime()))
                        }
                        timeout = task
                        val delay = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
                        handler.postDelayed(task, delay)
                    }
                }
                if (count == ShakeDetector.TARGET) stop()
                if (count != previousCount) onCount(count)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (!sensorManager.registerListener(callback, accelerometer, SensorManager.SENSOR_DELAY_GAME)) return false
        listener = callback
        onCount(0)
        return true
    }

    fun stop() {
        timeout?.let(handler::removeCallbacks)
        timeout = null
        listener?.let { manager?.unregisterListener(it) }
        listener = null
    }
}
