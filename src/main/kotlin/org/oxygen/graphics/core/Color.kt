package org.oxygen.graphics.core

import kotlin.math.roundToInt

/** ARGB color helpers (0xAARRGGBB), independent from the legacy FlatUi utilities. */
object ColorUtil {
    fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        ((alpha and 0xFF) shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)

    fun alphaOf(color: Int): Int = (color ushr 24) and 0xFF
    fun redOf(color: Int): Int = (color ushr 16) and 0xFF
    fun greenOf(color: Int): Int = (color ushr 8) and 0xFF
    fun blueOf(color: Int): Int = color and 0xFF

    /** Packs 0..1 floats into ARGB. */
    fun of(r: Float, g: Float, b: Float, a: Float): Int =
        argb((a * 255f).roundToInt(), (r * 255f).roundToInt(), (g * 255f).roundToInt(), (b * 255f).roundToInt())

    fun withAlpha(color: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (color and 0xFFFFFF) or (a shl 24)
    }

    fun withAlpha(color: Int, alpha: Int): Int {
        val a = alpha.coerceIn(0, 255)
        return (color and 0xFFFFFF) or (a shl 24)
    }

    fun scaleAlpha(color: Int, factor: Float): Int {
        val a = (((color ushr 24) and 0xFF) * factor.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return (color and 0xFFFFFF) or (a shl 24)
    }

    fun lerp(from: Int, to: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        return argb(
            lerpChannel(alphaOf(from), alphaOf(to), k),
            lerpChannel(redOf(from), redOf(to), k),
            lerpChannel(greenOf(from), greenOf(to), k),
            lerpChannel(blueOf(from), blueOf(to), k)
        )
    }

    private fun lerpChannel(from: Int, to: Int, t: Float): Int =
        (from + (to - from) * t).roundToInt().coerceIn(0, 255)
}
