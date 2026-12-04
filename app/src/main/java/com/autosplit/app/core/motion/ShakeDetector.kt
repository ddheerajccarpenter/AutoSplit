package com.autosplit.app.core.motion

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.sqrt

/**
 * Pure shake-detection threshold & peak counter, unit-testable without Android sensor hardware.
 */
class ShakeSignalEvaluator(
    private val gForceThreshold: Float = 2.35f,
    private val windowMillis: Long = 550L,
    private val requiredPeaks: Int = 2,
    private val cooldownMillis: Long = 1_500L,
    private val minPeakSeparationMillis: Long = 100L
) {
    private var peakCount = 0
    private var windowStartMs = 0L
    private var lastAcceptedPeakMs = 0L
    private var lastTriggerMs = -cooldownMillis

    /**
     * Evaluates one accelerometer reading in m/s^2. Returns true only when [requiredPeaks]
     * distinct acceleration spikes exceeding [gForceThreshold] occur within [windowMillis]
     * and separated by at least [minPeakSeparationMillis] (filtering single-bump clusters).
     */
    fun onAcceleration(x: Float, y: Float, z: Float, nowMillis: Long): Boolean {
        if (lastTriggerMs >= 0L && nowMillis - lastTriggerMs < cooldownMillis) {
            return false
        }
        val gForce = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        if (gForce < gForceThreshold) {
            return false
        }
        if (windowStartMs == 0L || nowMillis - windowStartMs > windowMillis) {
            windowStartMs = nowMillis
            lastAcceptedPeakMs = nowMillis
            peakCount = 1
            return false
        }
        if (nowMillis - lastAcceptedPeakMs < minPeakSeparationMillis) {
            return false
        }
        lastAcceptedPeakMs = nowMillis
        peakCount += 1
        if (peakCount >= requiredPeaks) {
            peakCount = 0
            windowStartMs = 0L
            lastAcceptedPeakMs = 0L
            lastTriggerMs = nowMillis
            return true
        }
        return false
    }

    fun reset() {
        peakCount = 0
        windowStartMs = 0L
        lastAcceptedPeakMs = 0L
    }
}

/**
 * Registers an accelerometer listener ONLY while the composable's lifecycle is resumed
 * and [enabled] is true. Fires [onShake] on the main thread when a deliberate shake is detected.
 */
@Composable
fun RememberForegroundShakeDetector(
    enabled: Boolean,
    onShake: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnShake by rememberUpdatedState(onShake)
    val evaluator = remember { ShakeSignalEvaluator() }

    DisposableEffect(context, lifecycleOwner, enabled) {
        if (!enabled) {
            return@DisposableEffect onDispose {}
        }
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensorManager == null || accelerometer == null) {
            return@DisposableEffect onDispose {}
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val vals = event.values
                if (vals.size < 3) return
                if (evaluator.onAcceleration(vals[0], vals[1], vals[2], System.currentTimeMillis())) {
                    latestOnShake()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        var registered = false
        fun registerIfNeeded() {
            if (!registered) {
                evaluator.reset()
                registered = sensorManager.registerListener(
                    listener,
                    accelerometer,
                    SensorManager.SENSOR_DELAY_UI
                )
            }
        }
        fun unregisterIfNeeded() {
            if (registered) {
                sensorManager.unregisterListener(listener)
                registered = false
                evaluator.reset()
            }
        }

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            registerIfNeeded()
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> registerIfNeeded()
                Lifecycle.Event.ON_PAUSE -> unregisterIfNeeded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregisterIfNeeded()
        }
    }
}
