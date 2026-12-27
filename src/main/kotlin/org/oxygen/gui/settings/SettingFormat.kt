package org.oxygen.gui.settings

import org.oxygen.graphics.text.TextBridge
import org.oxygen.module.setting.settings.NumberSetting
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.max

/** Formatting/snapping helpers shared by the bound setting rows (same rules as the legacy cards). */
object SettingFormat {

    fun percentOf(set: NumberSetting): Float {
        val range = set.maxValue - set.minValue
        if (range <= 0.0) return 0f
        return ((set.value - set.minValue) / range).coerceIn(0.0, 1.0).toFloat()
    }

    fun snap(set: NumberSetting, value: Double): Double {
        val min = set.minValue
        val max = set.maxValue
        val step = set.step
        val clamped = value.coerceIn(min, max)
        if (step <= 0.0) return clamped
        val k = BigDecimal.valueOf(clamped)
            .divide(BigDecimal.valueOf(step), 0, RoundingMode.HALF_UP)
            .toLong()
        val snapped = BigDecimal.valueOf(step).multiply(BigDecimal.valueOf(k)).toDouble()
        return snapped.coerceIn(min, max)
    }

    fun format(set: NumberSetting, value: Double): String {
        val stepScale = max(0, BigDecimal.valueOf(set.step).stripTrailingZeros().scale())
        val valueScale = max(0, BigDecimal.valueOf(value).stripTrailingZeros().scale())
        val scale = max(stepScale, valueScale)
        return String.format(Locale.ROOT, "%." + scale + "f", value)
    }

    fun hexColor(rgb: Int): String = String.format(Locale.ROOT, "#%06X", rgb and 0xFFFFFF)

    /** Truncates [text] with an ellipsis so it fits into [maxWidth] virtual units at [baseSize]. */
    fun fit(text: String, baseSize: Int, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth <= 0f) return text
        if (TextBridge.measureWidth(text, baseSize, 0f, 1f) <= maxWidth) return text
        val ellipsis = "…"
        val ellipsisW = TextBridge.measureWidth(ellipsis, baseSize, 0f, 1f)
        if (ellipsisW >= maxWidth) return ellipsis
        val builder = StringBuilder()
        var width = 0f
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            val glyph = String(Character.toChars(cp))
            val glyphW = TextBridge.measureWidth(glyph, baseSize, 0f, 1f)
            if (width + glyphW + ellipsisW > maxWidth) break
            builder.append(glyph)
            width += glyphW
            index += Character.charCount(cp)
        }
        return builder.append(ellipsis).toString()
    }
}
