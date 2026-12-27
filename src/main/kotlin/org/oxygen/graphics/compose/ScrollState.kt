package org.oxygen.graphics.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Scroll offset state in virtual units. [value] is the logical target offset (kept compatible with
 * callers and tests that read it right after wheel input); [displayValue] follows it with a spring
 * for smooth motion and small boundary overshoot.
 */
class ScrollState(initial: Float = 0f, var step: Float = 64f) {
    var value: Float by mutableStateOf(initial)
    private val position = SpringValue(initial, damping = 0.95f, response = 0.26f, threshold = 0.03f)

    /** Display offset subscribed to snapshot state; reads spring position. */
    val displayValue: Float get() = position.value

    /** Unsubscribed spring position for Canvas painters (no recomposition). */
    val displayRaw: Float get() = position.raw

    var lastScrollMs: Long = 0L
        private set

    /** [deltaNotches]: wheel notches from Minecraft; positive scrolls up (decreases offset). */
    fun scrollBy(deltaNotches: Float, maxValue: Float) {
        val limit = maxValue.coerceAtLeast(0f)
        value = (value - deltaNotches * step).coerceIn(0f, limit)
        lastScrollMs = System.currentTimeMillis()
        position.to(value, 0.95f, 0.26f)
    }

    /** Clamps target against measured limit and updates the spring target (called in composition). */
    fun tick(limit: Float) {
        val clampedTarget = value.coerceIn(0f, limit.coerceAtLeast(0f))
        position.to(clampedTarget, 0.95f, 0.26f)
    }

    /** Direct positioning (scrollbar thumb drag); uses a fast spring for pointer-following smoothness. */
    fun jumpTo(newValue: Float, maxValue: Float) {
        val clamped = newValue.coerceIn(0f, maxValue.coerceAtLeast(0f))
        value = clamped
        lastScrollMs = System.currentTimeMillis()
        position.to(clamped, 1.0f, 0.15f)
    }

    fun resetImmediate(newValue: Float = 0f) {
        value = newValue
        position.snapTo(newValue)
    }
}
