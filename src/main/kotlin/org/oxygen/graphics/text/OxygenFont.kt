package org.oxygen.graphics.text

import java.awt.Font
import java.awt.FontMetrics
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

/**
 * 字体度量与当前字体持有者。SLUG 管线只依赖 AWT 度量（ascent / lineHeight），
 * 不再维护 Legacy 位图图集（GlyphAtlas/Glyph 已移除）。
 */
open class OxygenFont(
    @JvmField var font: Font,
    val antiAlias: Boolean,
    val fractionalMetrics: Boolean
) {

    private var deviceScale: Float = 1f
    private var metricFont: Font = font.deriveFont(font.size2D * NOMINAL_RATIO * deviceScale)
    private var metrics: FontMetrics = probeMetrics(metricFont)

    internal val ascent: Float get() = metrics.ascent / deviceScale

    internal val lineHeight: Float get() = (metrics.height + 2) / deviceScale

    open fun getHeight(): Int = lineHeight.roundToInt()

    internal fun ensureDeviceScale(scale: Float) {
        val normalized = scale.coerceAtLeast(1f)
        if (normalized == deviceScale) {
            return
        }
        deviceScale = normalized
        rebuildMetrics()
    }

    open fun setFont(newFont: Font) {
        if (newFont === font) {
            return
        }
        font = newFont
        rebuildMetrics()
    }

    private fun rebuildMetrics() {
        metricFont = font.deriveFont(font.size2D * NOMINAL_RATIO * deviceScale)
        metrics = probeMetrics(metricFont)
    }

    companion object {
        private const val NOMINAL_RATIO = 0.5f

        private fun probeMetrics(font: Font): FontMetrics {
            val graphics = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics()
            try {
                graphics.font = font
                return graphics.fontMetrics
            } finally {
                graphics.dispose()
            }
        }
    }
}
