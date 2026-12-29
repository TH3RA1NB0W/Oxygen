package org.oxygen.gui.hud

import net.minecraft.client.gui.ScaledResolution
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.text.TextBridge
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Bridge between HUD logical coordinates (ScaledResolution pixels, still used by HudElement layout)
 * and the 1920x1080 virtual canvas units used by [Canvas2D]. Text helpers accept the legacy
 * `OFontRenderer` logical font size so existing HUD sizing stays unchanged while drawing goes
 * through `Canvas2D.text` (SLUG).
 */
class HudSpace(sr: ScaledResolution) {

    val transform = VirtualCanvas.transform(sr)
    val scale: Float = transform.scale.coerceAtLeast(0.0001f)

    fun vx(logicalX: Float): Float = (logicalX - transform.originX) / scale
    fun vy(logicalY: Float): Float = (logicalY - transform.originY) / scale
    fun vs(logicalSize: Float): Float = logicalSize / scale

    /** Legacy logical font size -> Canvas2D virtual base size (glyph em height ~= baseSize virtual units). */
    fun baseSize(logicalFontPx: Float): Int = max(1, (logicalFontPx * 0.5f / scale).roundToInt())

    /** Text width in logical pixels, matching the legacy `font.getStringWidth` layout math. */
    fun textWidth(text: String, logicalFontPx: Float): Float =
        TextBridge.measureWidth(text, baseSize(logicalFontPx), 0f, scale) * scale

    /** Line height in logical pixels, matching the legacy `font.getHeight()`. */
    fun textHeight(logicalFontPx: Float): Float =
        TextBridge.measureHeight(baseSize(logicalFontPx), scale) * scale

    /** Vertical center in virtual units for a legacy top-aligned drawString at [topLogical]. */
    fun textCenterY(topLogical: Float, logicalFontPx: Float): Float =
        vy(topLogical) + TextBridge.measureHeight(baseSize(logicalFontPx), scale) * 0.51f

    fun drawText(
        canvas: Canvas2D,
        text: String,
        xLogical: Float,
        topLogical: Float,
        logicalFontPx: Float,
        color: Int,
        centered: Boolean = false,
        shadow: Boolean = false,
        font: String = "",
        glowRadius: Float = 0f,
        glowPasses: Int = 1
    ) {
        if (text.isEmpty()) return
        canvas.text(
            vx(xLogical), textCenterY(topLogical, logicalFontPx), text,
            baseSize(logicalFontPx), color, centered = centered, font = font, shadow = shadow,
            glowRadius = if (glowRadius > 0f) glowRadius / scale else 0f, glowPasses = glowPasses
        )
    }
}
