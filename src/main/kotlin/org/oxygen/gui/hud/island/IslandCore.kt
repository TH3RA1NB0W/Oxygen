package org.oxygen.gui.hud.island

import net.minecraft.client.gui.ScaledResolution
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.text.TextBridge
import org.oxygen.gui.hud.HudSpace
import kotlin.math.min
import kotlin.math.roundToInt

/** Epsilon-Edit Island palette, adapted to the Oxygen glass container. */
object IslandPalette {
    const val TEXT_PRIMARY = 0xFFF5F6FA.toInt()
    const val TEXT_SECONDARY = 0xFFD8DCE8.toInt()
    const val TEXT_MUTED = 0xFF9CA3B4.toInt()
    const val ACCENT = 0xFFD0BCFF.toInt()
    const val ACCENT_ALT = 0xFF94C6FF.toInt()
    const val SUCCESS = 0xFF8EE07E.toInt()
    const val WARNING = 0xFFF6CE6C.toInt()
    const val DANGER = 0xFFF57D8E.toInt()
    const val SCORE = 0xFFFFFF55.toInt()
    const val TRACK = 0x24FFFFFF
    const val SURFACE_SUBTLE = 0x14FFFFFF
    const val OUTLINE = 0x26FFFFFF
    const val TEXT_SHADOW = 0x96000000.toInt()
}

/**
 * Converts an Epsilon-Edit logical font size (1 unit = 1 em in GUI-scaled pixels, e.g. Epsilon's
 * `TEXT_SCALE = 9.2f`) to the nominal size expected by [HudSpace]/`TextBridge`. OxygenFont renders a
 * nominal size at half its em height (`NOMINAL_RATIO = 0.5`, `emLogical = font.size2D * 0.5`), so
 * Island text must pass `islandFont(emPx) = 2 * emPx` to match Epsilon's on-screen glyph size.
 */
fun islandFont(emPx: Float): Float = emPx * 2f

fun islandAlpha(color: Int, mul: Float): Int {
    val a = (((color ushr 24) and 0xFF) * mul.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
    return (color and 0xFFFFFF) or (a shl 24)
}

fun islandMix(from: Int, to: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    val r = ((from shr 16 and 0xFF) + ((to shr 16 and 0xFF) - (from shr 16 and 0xFF)) * k).roundToInt()
    val g = ((from shr 8 and 0xFF) + ((to shr 8 and 0xFF) - (from shr 8 and 0xFF)) * k).roundToInt()
    val b = ((from and 0xFF) + ((to and 0xFF) - (from and 0xFF)) * k).roundToInt()
    return (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}

/** Three-stop gradient used by the Epsilon scaffold ring: ACCENT -> ACCENT_ALT -> SUCCESS. */
fun islandGradient(t: Float): Int {
    val x = ((t % 1f) + 1f) % 1f
    return if (x < 0.5f) {
        islandMix(IslandPalette.ACCENT, IslandPalette.ACCENT_ALT, x * 2f)
    } else {
        islandMix(IslandPalette.ACCENT_ALT, IslandPalette.SUCCESS, (x - 0.5f) * 2f)
    }
}

class IslandAnim(initial: Float = 0f) {
    private var value = initial
    private var start = initial
    private var target = initial
    private var duration = 0f
    private var elapsed = 0f
    private var easing: (Float) -> Float = ::easeOutCubic

    fun set(v: Float) {
        value = v
        start = v
        target = v
        duration = 0f
        elapsed = 0f
    }

    fun to(newTarget: Float, durationMs: Float, easing: (Float) -> Float = ::easeOutCubic) {
        if (kotlin.math.abs(newTarget - target) < 1e-4f && duration > 0f) return
        if (newTarget == target && duration <= 0f) {
            duration = 0f
            elapsed = 0f
            value = newTarget
            return
        }
        start = value
        target = newTarget
        duration = durationMs.coerceAtLeast(1f)
        elapsed = 0f
        this.easing = easing
    }

    fun update(deltaMs: Float) {
        if (duration <= 0f) return
        elapsed = min(elapsed + deltaMs, duration)
        val t = (elapsed / duration).coerceIn(0f, 1f)
        value = start + (target - start) * easing(t)
        if (elapsed >= duration) duration = 0f
    }

    fun value(): Float = value
}

fun easeOutCubic(t: Float): Float {
    val inv = 1f - t.coerceIn(0f, 1f)
    return 1f - inv * inv * inv
}

fun easeOutBack(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val inv = x - 1f
    return 1f + c3 * inv * inv * inv + c1 * inv * inv
}

fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
}

/**
 * Drawing helper in container-relative logical pixels, mapped onto the shared 1920x1080 virtual
 * Canvas2D space through [HudSpace]. All card coordinates are relative to the island's top-left.
 */
class IslandDraw(
    val canvas: Canvas2D,
    val space: HudSpace,
    val originX: Float,
    val originY: Float
) {
    fun vx(x: Float): Float = space.vx(originX + x)
    fun vy(y: Float): Float = space.vy(originY + y)
    fun vs(v: Float): Float = v / space.scale

    fun roundRect(x: Float, y: Float, w: Float, h: Float, radius: Float, color: Int) {
        if (w <= 0f || h <= 0f || (color ushr 24) == 0) return
        val r = min(radius, min(w, h) * 0.5f).coerceAtLeast(0f)
        canvas.roundRect(vx(x), vy(y), vs(w), vs(h), vs(r), color)
    }

    fun outline(x: Float, y: Float, w: Float, h: Float, radius: Float, thickness: Float, color: Int) {
        if (w <= 0f || h <= 0f || thickness <= 0f || (color ushr 24) == 0) return
        val r = min(radius, min(w, h) * 0.5f).coerceAtLeast(0f)
        canvas.outline(vx(x), vy(y), vs(w), vs(h), vs(r), color, vs(thickness))
    }

    fun circle(cx: Float, cy: Float, radius: Float, color: Int) {
        if (radius <= 0f || (color ushr 24) == 0) return
        canvas.circle(vx(cx), vy(cy), vs(radius), color)
    }

    fun circleOutline(cx: Float, cy: Float, radius: Float, thickness: Float, color: Int) {
        if (radius <= 0f || thickness <= 0f || (color ushr 24) == 0) return
        canvas.circleOutline(vx(cx), vy(cy), vs(radius), color, vs(thickness))
    }

    fun horizontalGradient(x: Float, y: Float, w: Float, h: Float, radius: Float, start: Int, end: Int) {
        if (w <= 0f || h <= 0f) return
        val r = min(radius, min(w, h) * 0.5f).coerceAtLeast(0f)
        canvas.horizontalGradient(vx(x), vy(y), vs(w), vs(h), vs(r), start, end)
    }

    fun texture(
        textureId: Int, x: Float, y: Float, w: Float, h: Float, radius: Float,
        u0: Float, v0: Float, u1: Float, v1: Float, color: Int
    ) {
        if (textureId == 0 || w <= 0f || h <= 0f) return
        canvas.texture(vx(x), vy(y), vs(w), vs(h), vs(radius), u0, v0, u1, v1, textureId, color)
    }

    fun text(
        size: Float, text: String, x: Float, top: Float, color: Int,
        centered: Boolean = false, shadow: Boolean = false, font: String = "",
        glowRadius: Float = 0f, glowPasses: Int = 1
    ) {
        if (text.isEmpty() || (color ushr 24) == 0) return
        space.drawText(
            canvas, text, originX + x, originY + top, size, color, centered, shadow, font,
            glowRadius, glowPasses
        )
    }

    fun textWidth(size: Float, text: String): Float = space.textWidth(text, size)
    fun textHeight(size: Float): Float = space.textHeight(size)

    fun iconWidth(size: Float, glyph: String): Float =
        TextBridge.measureWidth(glyph, space.baseSize(size), 0f, space.scale) * space.scale

    fun iconHeight(size: Float): Float =
        TextBridge.measureHeight(space.baseSize(size), space.scale) * space.scale

    fun <T> withClip(x: Float, y: Float, w: Float, h: Float, block: () -> T): T {
        if (w <= 0f || h <= 0f) return block()
        canvas.pushScissor(vx(x), vy(y), vs(w), vs(h))
        return try {
            block()
        } finally {
            canvas.popScissor()
        }
    }
}

/** A morphing content page of the island; exactly one card (or the idle watermark) is shown. */
abstract class IslandCard(val priority: Int) {
    var targetWidth: Float = 0f
    var targetHeight: Float = 0f
    var targetRadius: Float = 0f

    open fun onActivated() {}
    open fun onDeactivated() {}

    abstract fun draw(draw: IslandDraw, width: Float, height: Float, alpha: Float)
}
