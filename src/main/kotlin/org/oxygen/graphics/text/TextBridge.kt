package org.oxygen.graphics.text

import net.minecraft.client.renderer.GlStateManager
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Bridge between OxygenGraphics (virtual 1920x1080 canvas units) and the existing SLUG font pipeline
 * ([OFontRenderer]). Rendering math intentionally mirrors the legacy FlatUi conventions so that text
 * keeps identical size/offset while the rest of the UI moves to Canvas2D.
 *
 * The host wires [fontProvider] / [revisionProvider] (see Oxygen.start) so graphics.text does not
 * depend on managers directly.
 */
object TextBridge {

    @Volatile
    var fontProvider: ((Int) -> OFontRenderer)? = null

    @Volatile
    var revisionProvider: (() -> Int)? = null

    /**
     * Named-font lookup (e.g. `icons.ttf` icon glyphs) wired by the host to
     * `FontManager.getFont(name, size)`; returns null when unavailable so callers can skip drawing.
     */
    @Volatile
    var customFontProvider: ((String, Int) -> OFontRenderer?)? = null

    private var revision = -1
    private val fonts = HashMap<Int, OFontRenderer>()
    private val namedFonts = HashMap<String, OFontRenderer>()

    private fun fontForSize(actualSize: Int, fontName: String = ""): OFontRenderer? {
        val provider = fontProvider ?: return null
        val rev = revisionProvider?.invoke() ?: 0
        if (rev != revision) {
            revision = rev
            fonts.clear()
            namedFonts.clear()
        }
        if (fontName.isEmpty()) return fonts.getOrPut(actualSize) { provider(actualSize) }
        val key = "$fontName|$actualSize"
        namedFonts[key]?.let { return it }
        val custom = customFontProvider ?: return null
        val loaded = custom(fontName, actualSize) ?: return null
        namedFonts[key] = loaded
        return loaded
    }

    private fun actualSize(baseSize: Int, canvasScale: Float): Int =
        max(1, (baseSize * canvasScale * 2f).roundToInt())

    /**
     * Draws [text] at virtual coordinates ([vx],[vy]); [vy] is the vertical center of the line,
     * [vx] is the left edge, or the horizontal center when [centered] is true.
     */
    fun drawText(
        text: String,
        vx: Float,
        vy: Float,
        baseSize: Int,
        color: Int,
        centered: Boolean,
        tracking: Float,
        canvasScale: Float,
        originX: Float,
        originY: Float,
        fontName: String = "",
        shadow: Boolean = false,
        /** 外发光半径，单位与 Canvas2D 一致（虚拟画布单位）；0 为关闭。 */
        glowRadius: Float = 0f,
        /** 外发光叠画次数 1..5。 */
        glowPasses: Int = 1
    ) {
        if (text.isEmpty() || canvasScale <= 0f) return
        val font = fontForSize(actualSize(baseSize, canvasScale), fontName) ?: return
        val nativeTracking = tracking * canvasScale
        val nx = originX + vx * canvasScale
        val ny = originY + vy * canvasScale
        val width = if (centered) {
            if (nativeTracking == 0f) font.getStringWidth(text).toFloat()
            else font.getStringWidthTracked(text, nativeTracking)
        } else 0f
        val drawX = if (centered) nx - width / 2f + 1f else nx + 1f
        val drawY = ny - font.getHeight() * 0.51f

        GlStateManager.pushMatrix()
        GlStateManager.scale(1f / canvasScale, 1f / canvasScale, 1f)
        GlStateManager.translate(-originX, -originY, 0f)
        try {
            if (glowRadius > 0f && nativeTracking == 0f) {
                font.drawStringGlow(text, drawX, drawY, color, glowRadius * canvasScale, glowPasses)
            }
            if (nativeTracking == 0f) {
                if (shadow) font.drawStringWithShadow(text, drawX, drawY, color)
                else font.drawString(text, drawX, drawY, color)
            } else {
                font.drawStringTracked(text, drawX, drawY, color, nativeTracking, shadow)
            }
        } finally {
            GlStateManager.popMatrix()
        }
    }

    /** Measures text width in virtual units using the same font size selection as [drawText]. */
    fun measureWidth(
        text: String,
        baseSize: Int,
        tracking: Float,
        canvasScale: Float,
        fontName: String = ""
    ): Float {
        if (text.isEmpty() || canvasScale <= 0f) return 0f
        val font = fontForSize(actualSize(baseSize, canvasScale), fontName) ?: return 0f
        val nativeTracking = tracking * canvasScale
        val w = if (nativeTracking == 0f) font.getStringWidth(text).toFloat()
        else font.getStringWidthTracked(text, nativeTracking)
        return w / canvasScale
    }

    /** Line height in virtual units for the same font selection and canvas scale as [drawText]. */
    fun measureHeight(baseSize: Int, canvasScale: Float, fontName: String = ""): Float {
        if (canvasScale <= 0f) return 0f
        val font = fontForSize(actualSize(baseSize, canvasScale), fontName) ?: return 0f
        return font.getHeight() / canvasScale
    }

    /** Drops cached renderers (call from host when fonts are reloaded). */
    fun clearCache() {
        fonts.clear()
        namedFonts.clear()
        revision = -1
    }
}
