package org.oxygen.graphics.core

import kotlin.math.max
import kotlin.math.min

/** Rectangle in UI units (normally virtual 1920x1080 canvas units), origin top-left. */
data class RectF(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right: Float get() = x + w
    val bottom: Float get() = y + h
    val centerX: Float get() = x + w * 0.5f
    val centerY: Float get() = y + h * 0.5f
    val isEmpty: Boolean get() = w <= 0f || h <= 0f

    fun inset(dx: Float, dy: Float = dx): RectF = RectF(x + dx, y + dy, w - dx * 2f, h - dy * 2f)

    fun translate(dx: Float, dy: Float): RectF = RectF(x + dx, y + dy, w, h)

    fun expanded(amount: Float): RectF =
        RectF(x - amount, y - amount, w + amount * 2f, h + amount * 2f)

    fun contains(px: Float, py: Float): Boolean = px >= x && py >= y && px < right && py < bottom

    fun intersect(other: RectF): RectF? {
        val x0 = max(x, other.x)
        val y0 = max(y, other.y)
        val x1 = min(right, other.right)
        val y1 = min(bottom, other.bottom)
        if (x1 <= x0 || y1 <= y0) return null
        return RectF(x0, y0, x1 - x0, y1 - y0)
    }

    companion object {
        val EMPTY = RectF(0f, 0f, 0f, 0f)

        fun ofEdges(left: Float, top: Float, right: Float, bottom: Float): RectF =
            RectF(left, top, right - left, bottom - top)

        fun bounds(x0: Float, y0: Float, x1: Float, y1: Float): RectF =
            RectF(min(x0, x1), min(y0, y1), kotlin.math.abs(x1 - x0), kotlin.math.abs(y1 - y0))
    }
}

/** Minimal transform for UI content (virtual-unit translation; scaling is owned by the canvas frame). */
data class Translate(val dx: Float = 0f, val dy: Float = 0f) {
    fun apply(rect: RectF): RectF = rect.translate(dx, dy)

    operator fun plus(other: Translate): Translate = Translate(dx + other.dx, dy + other.dy)
}
