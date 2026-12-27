package org.oxygen.gui.splash

import java.awt.Color
import java.awt.Font
import java.awt.FontMetrics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.ceil

internal class SplashGlyphFont(font: Font, sizeDesign: Float) {

    private class Glyph {
        var texture: Int = 0
        var advance: Float = 0F
        var width: Float = 0F
        var height: Float = 0F
        var top: Float = 0F
        var padLeft: Float = 0F
    }

    private val glyphs = HashMap<Char, Glyph>()
    private val ascent: Float

    init {
        val hi = font.deriveFont(sizeDesign * SS)
        val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
        val pg = probe.createGraphics()
        quality(pg)
        pg.font = hi
        val fm: FontMetrics = pg.fontMetrics
        ascent = (fm.ascent / SS).toFloat()
        pg.dispose()

        val pad = 2
        val imgH = fm.height + pad * 2
        for (i in CHARS.indices) {
            val ch = CHARS[i]
            val g = Glyph()
            g.advance = advanceOf(hi, ch) / SS
            if (ch == ' ') {
                glyphs[ch] = g
                continue
            }
            val imgW = maxOf(1, ceil(advanceOf(hi, ch).toDouble()).toInt()) + pad * 2
            val img = BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB)
            val g2 = img.createGraphics()
            quality(g2)
            g2.color = Color.WHITE
            g2.font = hi
            g2.drawString(ch.toString(), pad.toFloat(), (pad + fm.ascent).toFloat())
            g2.dispose()
            g.texture = SplashAnimation.uploadTexture(img, false)
            g.width = imgW / SS.toFloat()
            g.height = imgH / SS.toFloat()
            g.top = -(pad + fm.ascent) / SS.toFloat()
            g.padLeft = pad / SS.toFloat()
            glyphs[ch] = g
        }
    }

    fun width(text: String, tracking: Float): Float {
        var total = 0F
        for (i in text.indices) {
            val g = glyphs[text[i]]
            total += (g?.advance ?: 0F) + tracking
        }
        return maxOf(0F, total - tracking)
    }

    fun draw(text: String, x: Float, baselineY: Float, tracking: Float, alpha: Float, rgb: Int, alignRight: Boolean) {
        val total = width(text, tracking)
        var pen = if (alignRight) x - total else x
        val cr = ((rgb shr 16) and 0xFF) / 255F
        val cg = ((rgb shr 8) and 0xFF) / 255F
        val cb = (rgb and 0xFF) / 255F
        for (i in text.indices) {
            val g = glyphs[text[i]] ?: continue
            if (g.texture != 0) {
                SplashAnimation.drawTextureTinted(
                    g.texture,
                    pen - g.padLeft, baselineY + g.top, g.width, g.height, alpha, cr, cg, cb
                )
            }
            pen += g.advance + tracking
        }
    }

    fun drawCentered(text: String, cx: Float, baselineY: Float, tracking: Float, alpha: Float, rgb: Int) {
        val total = width(text, tracking)
        draw(text, cx - total / 2F, baselineY, tracking, alpha, rgb, false)
    }

    fun dispose() {
        for (g in glyphs.values) {
            if (g.texture != 0) {
                SplashAnimation.deleteTexture(g.texture)
                g.texture = 0
            }
        }
        glyphs.clear()
    }

    companion object {
        private const val SS = 3
        private const val CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789%·.- "

        private fun advanceOf(font: Font, ch: Char): Float {
            val tmp = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
            val g = tmp.createGraphics()
            g.font = font
            val adv = font.createGlyphVector(g.fontRenderContext, charArrayOf(ch)).getGlyphMetrics(0).advanceX
            g.dispose()
            return adv
        }

        private fun quality(g: Graphics2D) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        }
    }
}
