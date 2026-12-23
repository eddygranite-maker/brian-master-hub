package com.example.aibutlerbrian.v2

import kotlin.math.abs

/**
 * Pure, unit-testable gesture quantization for Concept B's Gesture Trackpad &
 * dedicated right-edge vertical volume drag rail.
 */
internal object TrackpadGestureMath {
    data class DpadStepResult(
        val direction: DpadDirection?,
        val remainingX: Float,
        val remainingY: Float,
    )

    data class VolumeStepResult(
        /** Positive = volume up steps (dragging up), negative = volume down steps (dragging down). */
        val steps: Int,
        val remainingDy: Float,
    )

    /**
     * Evaluates accumulated drag displacement on the trackpad surface against [stepThresholdPx].
     * When crossed on the dominant axis, emits a [DpadDirection] and resets both accumulators
     * cleanly so continuous dragging steps smoothly without diagonal double-triggers.
     */
    fun consumeDpadStep(
        accumulatedX: Float,
        accumulatedY: Float,
        stepThresholdPx: Float,
    ): DpadStepResult {
        val threshold = stepThresholdPx.coerceAtLeast(1f)
        val absX = abs(accumulatedX)
        val absY = abs(accumulatedY)
        if (absX < threshold && absY < threshold) {
            return DpadStepResult(null, accumulatedX, accumulatedY)
        }
        val direction = if (absX >= absY) {
            if (accumulatedX > 0f) DpadDirection.RIGHT else DpadDirection.LEFT
        } else {
            if (accumulatedY > 0f) DpadDirection.DOWN else DpadDirection.UP
        }
        return DpadStepResult(direction = direction, remainingX = 0f, remainingY = 0f)
    }

    /**
     * Quantizes vertical drag travel on the right-edge volume rail into discrete volume steps.
     * Dragging UP (`dy < 0`) increases volume (`+steps`); dragging DOWN (`dy > 0`) decreases volume (`-steps`).
     */
    fun consumeVolumeSteps(
        accumulatedDy: Float,
        stepThresholdPx: Float,
    ): VolumeStepResult {
        val threshold = stepThresholdPx.coerceAtLeast(1f)
        val rawSteps = (-accumulatedDy / threshold).toInt()
        if (rawSteps == 0) {
            return VolumeStepResult(steps = 0, remainingDy = accumulatedDy)
        }
        val consumedDy = -rawSteps * threshold
        return VolumeStepResult(
            steps = rawSteps,
            remainingDy = accumulatedDy - consumedDy,
        )
    }
}
