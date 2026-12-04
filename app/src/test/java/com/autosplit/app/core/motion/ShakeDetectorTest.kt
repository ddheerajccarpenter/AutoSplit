package com.autosplit.app.core.motion

import android.hardware.SensorManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShakeDetectorTest {

    @Test
    fun shakeEvaluator_triggersOnTwoStrongPeaksWithinWindowAndEnforcesCooldown() {
        val evaluator = ShakeSignalEvaluator()
        val g = SensorManager.GRAVITY_EARTH

        // Normal resting gravity (~1G) does not trigger
        assertFalse(evaluator.onAcceleration(0f, g, 0f, 1_000L))

        // First sharp shake peak (~2.8G) starts window without triggering yet
        assertFalse(evaluator.onAcceleration(2.8f * g, 0f, 0f, 1_200L))

        // Second reversal peak within 550ms window triggers!
        assertTrue(evaluator.onAcceleration(-2.7f * g, 0.5f * g, 0f, 1_450L))

        // Immediate follow-up peaks within 1,500ms cooldown are ignored
        assertFalse(evaluator.onAcceleration(3.0f * g, 0f, 0f, 1_800L))
        assertFalse(evaluator.onAcceleration(-3.0f * g, 0f, 0f, 1_900L))

        // After cooldown expires, two new peaks trigger again
        assertFalse(evaluator.onAcceleration(2.6f * g, 0f, 0f, 3_100L))
        assertTrue(evaluator.onAcceleration(-2.6f * g, 0f, 0f, 3_350L))
    }

    @Test
    fun shakeEvaluator_doesNotTriggerWhenSinglePeakExpiresOutsideWindow() {
        val evaluator = ShakeSignalEvaluator()
        val g = SensorManager.GRAVITY_EARTH

        assertFalse(evaluator.onAcceleration(2.6f * g, 0f, 0f, 1_000L))
        // Next peak arrives 800ms later (past 550ms window) -> restarts peak count instead of triggering
        assertFalse(evaluator.onAcceleration(2.6f * g, 0f, 0f, 1_800L))
    }

    @Test
    fun shakeEvaluator_debouncesClusteredAccelerometerSamplesWithinMinimumSeparation() {
        val evaluator = ShakeSignalEvaluator()
        val g = SensorManager.GRAVITY_EARTH

        assertFalse(evaluator.onAcceleration(2.8f * g, 0f, 0f, 1_000L))
        // 30ms later belongs to the same single bump (< 100ms min separation) -> ignored
        assertFalse(evaluator.onAcceleration(2.7f * g, 0f, 0f, 1_030L))
        // Distinct second shake peak 220ms later triggers
        assertTrue(evaluator.onAcceleration(-2.7f * g, 0f, 0f, 1_220L))
    }
}
