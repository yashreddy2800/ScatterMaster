package com.scattermaster.app.capture

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * State and accelerometer detector for snoozing the floating capture bubble for 5 minutes
 * and waking it on a phone shake. The sensor listener is active ONLY while snoozed.
 */
object BubbleSnooze {
    const val DURATION_MS = 5 * 60_000L

    class ShakeDetector(
        private val onTrigger: () -> Unit,
    ) {
        private var lastPeakMs = 0L
        private var windowStartMs = 0L
        private var peakCount = 0
        private var lastTriggerMs = 0L

        fun reset() {
            lastPeakMs = 0L
            windowStartMs = 0L
            peakCount = 0
        }

        fun onSensorEvent(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            onAccelerationSample(
                x = event.values[0],
                y = event.values[1],
                z = event.values[2],
                nowMs = System.currentTimeMillis(),
            )
        }

        fun onAccelerationSample(x: Float, y: Float, z: Float, nowMs: Long): Boolean {
            val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
            if (g < SHAKE_THRESHOLD_G) return false
            if (nowMs - lastTriggerMs < COOLDOWN_MS) return false
            if (nowMs - lastPeakMs < PEAK_DEBOUNCE_MS) return false
            lastPeakMs = nowMs

            if (nowMs - windowStartMs > SHAKE_WINDOW_MS) {
                windowStartMs = nowMs
                peakCount = 1
            } else {
                peakCount++
            }
            if (peakCount >= REQUIRED_PEAKS) {
                peakCount = 0
                lastTriggerMs = nowMs
                onTrigger()
                return true
            }
            return false
        }

        private companion object {
            const val SHAKE_THRESHOLD_G = 2.2f
            const val PEAK_DEBOUNCE_MS = 120L
            const val SHAKE_WINDOW_MS = 800L
            const val REQUIRED_PEAKS = 2
            const val COOLDOWN_MS = 1000L
        }
    }
}
