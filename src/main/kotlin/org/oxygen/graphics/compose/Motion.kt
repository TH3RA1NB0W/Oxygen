package org.oxygen.graphics.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Render-thread spring ticker for Compose UI motion. Springs only schedule themselves while moving
 * and remove themselves once settled, so inactive controls are never retained.
 */
object MotionClock {
    private val active = LinkedHashSet<SpringValue>()
    private var lastNanos: Long = 0L

    /**
     * Frame delta of the last [advance] call (seconds, clamped to 50ms). Consumers outside the
     * spring system (for example the node hover blend in `NodeLayout`) read this to advance
     * frame-rate independent transitions.
     */
    var lastDelta: Float = 1f / 60f
        private set

    internal fun schedule(s: SpringValue) {
        active.add(s)
    }

    internal fun unschedule(s: SpringValue) {
        active.remove(s)
    }

    fun advance(nowNanos: Long) {
        val dt = if (lastNanos == 0L) {
            1f / 60f
        } else {
            ((nowNanos - lastNanos) / 1_000_000_000.0).coerceIn(0.0, 0.05).toFloat()
        }
        lastNanos = nowNanos
        lastDelta = dt
        if (dt <= 0f || active.isEmpty()) return
        val snapshot = ArrayList(active)
        for (s in snapshot) {
            s.step(dt)
            if (!s.isRunning) active.remove(s)
        }
    }

    /** Clears stale frame delta after a screen close/reopen. */
    fun resetDelta() {
        lastNanos = 0L
    }
}

/**
 * Physics spring driven by [MotionClock]. Parameterized by damping ratio (zeta) and undamped period
 * (response T in seconds), matching Miuix `folmeSpring(damping, response)` (`k = (2*pi/T)^2`).
 *
 * Canvas painters should read [raw] (plain field, no snapshot subscription / recomposition), while
 * composables reading [value] subscribe to snapshot state and recompose only while the spring moves.
 */
class SpringValue(
    initial: Float,
    damping: Float = 0.9f,
    response: Float = 0.3f,
    private val threshold: Float = 0.0015f
) {
    private var backing by mutableStateOf(initial)
    var raw: Float = initial
        private set
    var target: Float = initial
        private set
    var velocity: Float = 0f
        private set
    var damping: Float = damping
        private set
    var response: Float = response
        private set

    val value: Float get() = backing
    val isRunning: Boolean get() = active
    private var active: Boolean = false

    fun to(targetValue: Float, damping: Float = this.damping, response: Float = this.response) {
        this.damping = damping
        this.response = response
        this.target = targetValue
        if (!active && (abs(raw - targetValue) > threshold || abs(velocity) > threshold * 10f)) {
            active = true
            MotionClock.schedule(this)
        } else if (active) {
            MotionClock.schedule(this)
        }
    }

    fun snapTo(value: Float) {
        active = false
        velocity = 0f
        target = value
        raw = value
        backing = value
        MotionClock.unschedule(this)
    }

    internal fun step(dt: Float) {
        if (!active) return
        val omega = (2.0 * Math.PI / response.coerceAtLeast(0.03f).toDouble()).toFloat()
        val k = omega * omega
        val c = 2f * damping * omega
        val steps = ceil((dt / (1f / 240f)).toDouble()).toInt().coerceIn(1, 32)
        val h = dt / steps
        repeat(steps) {
            val a = -k * (raw - target) - c * velocity
            velocity += a * h
            raw += velocity * h
        }
        if (abs(raw - target) < threshold && abs(velocity) < threshold * 20f) {
            raw = target
            velocity = 0f
            active = false
        }
        backing = raw
    }
}

@Composable
fun rememberSpring(
    initial: Float,
    damping: Float = 0.9f,
    response: Float = 0.3f,
    threshold: Float = 0.0015f
): SpringValue = remember { SpringValue(initial, damping, response, threshold) }
