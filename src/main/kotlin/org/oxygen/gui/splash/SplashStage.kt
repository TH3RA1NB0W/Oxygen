package org.oxygen.gui.splash

import kotlin.math.exp
import kotlin.math.max

internal class SplashStage {

    fun complete() {
        shown = 1.0F
        greatest = 1.0F
    }

    fun sample(localProgress: Float, now: Long, dt: Float): Float {
        val next = requested
        if (phase != next) {
            phase = next
            phaseStarted = now
        }
        val elapsed = max(0L, now - phaseStarted) / 1.0e9F
        val local = localProgress.coerceIn(0F, 1F)
        val activity = max(local * 0.70F, 0.97F * (1.0F - exp((-elapsed / 14.0F).toDouble()).toFloat()))
        var target = BOUNDS[phase] + (BOUNDS[phase + 1] - BOUNDS[phase]) * activity
        if (requested == 0) {
            target = max(target, local * 0.90F)
        }
        greatest = max(greatest, target)

        val k = 1.0F - exp((-dt * 7.0F).toDouble()).toFloat()
        shown += (greatest - shown) * k
        if (shown > greatest) shown = greatest
        return shown.coerceIn(0F, 1F)
    }

    private var phase = -1
    private var phaseStarted = 0L
    private var greatest = 0F
    private var shown = 0F

    companion object {
        private val BOUNDS = floatArrayOf(0.0F, 0.12F, 0.32F, 0.68F, 0.84F, 0.94F, 0.995F)

        @Volatile
        private var requested = 0

        @JvmStatic
        fun advance(state: String) {
            val next = when (state) {
                "CONSTRUCTING" -> 1
                "PREINITIALIZATION" -> 2
                "INITIALIZATION" -> 3
                "POSTINITIALIZATION" -> 4
                "AVAILABLE" -> 5
                else -> return
            }
            if (next > requested) requested = next
        }
    }
}
