package org.oxygen.graphics.text.shaping

import java.awt.Font
import java.awt.Shape
import java.awt.font.FontRenderContext
import java.awt.font.GlyphVector
import java.awt.font.TextAttribute
import java.awt.geom.AffineTransform
import java.awt.geom.PathIterator
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * JDK 8 实现：整形与轮廓均走 AWT（layoutGlyphVector 由 ICU Layout Engine 驱动）。
 * 所有输出距离按 EM_UNITS 归一化为 em 分数，因此同一 face 可在任意逻辑字号间共享。
 */
class AwtShapingProvider : ShapingProvider {

    override val id: String = "awt"

    private val frc = FontRenderContext(AffineTransform(), true, true)
    private val faces = ConcurrentHashMap<Int, Face>()
    private val nextFaceId = AtomicInteger(1)
    private val shapeCache = ConcurrentHashMap<ShapeKey, ShapedRun>()
    // 同一字体按 em 归一化后 Font.equals 相等：跨字号共享 face（轮廓/整形缓存与 SLUG 数据只存一份）
    private val faceLock = Any()
    private val faceIdByFont = HashMap<Font, Int>()
    private val faceRefs = HashMap<Int, Int>()

    private class Face(val font: Font) {
        val codepointToGlyph = ConcurrentHashMap<Int, Int>()
        val glyphToCodepoint = ConcurrentHashMap<Int, Int>()
        val outlines = ConcurrentHashMap<Int, GlyphOutline>()

        @Volatile
        var metrics: LineMetrics? = null
    }

    private data class ShapeKey(val faceId: Int, val text: String, val styleFlags: Int)

    override fun registerFace(font: Any): Int {
        val awtFont = font as? Font ?: throw IllegalArgumentException("AwtShapingProvider 只接受 java.awt.Font")
        // JDK 8 实测：默认 layoutGlyphVector 不启用 GPOS kern；必须带 KERNING_ON 属性派生字体才会生效（A4）。
        val attributes = HashMap<TextAttribute, Any>()
        attributes[TextAttribute.KERNING] = TextAttribute.KERNING_ON
        attributes[TextAttribute.LIGATURES] = TextAttribute.LIGATURES_ON
        val emFont = awtFont.deriveFont(attributes).deriveFont(EM_UNITS)
        synchronized(faceLock) {
            val existing = faceIdByFont[emFont]
            if (existing != null && faces.containsKey(existing)) {
                faceRefs[existing] = (faceRefs[existing] ?: 1) + 1
                return existing
            }
            val faceId = nextFaceId.getAndIncrement()
            faces[faceId] = Face(emFont)
            faceIdByFont[emFont] = faceId
            faceRefs[faceId] = 1
            return faceId
        }
    }

    override fun unregisterFace(faceId: Int) {
        var removed: Face? = null
        synchronized(faceLock) {
            val refs = faceRefs[faceId] ?: return
            if (refs > 1) {
                faceRefs[faceId] = refs - 1
                return
            }
            faceRefs.remove(faceId)
            removed = faces.remove(faceId)
            val font = removed?.font
            if (font != null && faceIdByFont[font] == faceId) {
                faceIdByFont.remove(font)
            }
        }
        if (removed != null) {
            shapeCache.keys.removeIf { it.faceId == faceId }
        }
    }

    private fun face(faceId: Int): Face =
        faces[faceId] ?: throw IllegalArgumentException("未注册的字体 face: $faceId")

    override fun hasGlyph(faceId: Int, codePoint: Int): Boolean =
        face(faceId).font.canDisplay(codePoint)

    override fun glyphKey(faceId: Int, codePoint: Int): Int {
        val face = face(faceId)
        face.codepointToGlyph[codePoint]?.let { return it }
        val text = String(Character.toChars(codePoint))
        val gv = synchronized(face) { face.font.createGlyphVector(frc, text) }
        val key = if (gv.numGlyphs > 0 && synchronized(face) { face.font.canDisplay(codePoint) }) gv.getGlyphCode(0) else 0
        face.codepointToGlyph[codePoint] = key
        if (key != 0) {
            face.glyphToCodepoint.putIfAbsent(key, codePoint)
        }
        return key
    }

    override fun shape(faceId: Int, text: String, styleFlags: Int): ShapedRun {
        if (text.isEmpty()) {
            return ShapedRun(emptyList())
        }
        val key = ShapeKey(faceId, text, styleFlags)
        shapeCache[key]?.let { return it }

        val face = face(faceId)
        val chars = text.toCharArray()
        val gv = synchronized(face) {
            face.font.layoutGlyphVector(frc, chars, 0, chars.size, Font.LAYOUT_LEFT_TO_RIGHT)
        }
        val count = gv.numGlyphs
        val glyphs = ArrayList<ShapedGlyph>(count)
        val inv = 1f / EM_UNITS
        for (index in 0 until count) {
            val position = gv.getGlyphPosition(index)
            val next = gv.getGlyphPosition(index + 1)
            val glyphKey = gv.getGlyphCode(index)
            val cluster = gv.getGlyphCharIndex(index).coerceAtLeast(0)
            glyphs.add(
                ShapedGlyph(
                    glyphKey = glyphKey,
                    xAdvance = (next.x - position.x).toFloat() * inv,
                    xOffset = 0f,
                    yOffset = position.y.toFloat() * inv,
                    cluster = cluster
                )
            )
            if (glyphKey != 0 && cluster < chars.size) {
                val codePoint = text.codePointAt(cluster)
                face.glyphToCodepoint.putIfAbsent(glyphKey, codePoint)
            }
        }
        val run = ShapedRun(glyphs)
        if (shapeCache.size >= MAX_SHAPE_CACHE) {
            shapeCache.clear()
        }
        shapeCache[key] = run
        return run
    }

    override fun outline(faceId: Int, glyphKey: Int): GlyphOutline {
        val face = face(faceId)
        face.outlines[glyphKey]?.let { return it }
        val codePoint = face.glyphToCodepoint[glyphKey] ?: return EMPTY_OUTLINE
        val text = String(Character.toChars(codePoint))
        val result = synchronized(face) {
            val gv = face.font.createGlyphVector(frc, text)
            if (gv.numGlyphs > 0 && gv.getGlyphCode(0) == glyphKey) {
                GlyphOutline(extractQuads(gv, 0))
            } else {
                EMPTY_OUTLINE
            }
        }
        face.outlines[glyphKey] = result
        return result
    }

    override fun lineMetrics(faceId: Int): LineMetrics {
        val face = face(faceId)
        face.metrics?.let { return it }
        val lm = face.font.getLineMetrics("Ag", frc)
        val inv = 1f / EM_UNITS
        val result = LineMetrics(
            ascent = lm.ascent * inv,
            descent = lm.descent * inv,
            lineGap = lm.leading * inv,
            underlineOffset = lm.underlineOffset * inv,
            underlineThickness = lm.underlineThickness * inv
        )
        face.metrics = result
        return result
    }

    private fun extractQuads(gv: GlyphVector, index: Int): List<EmQuad> {
        val shape: Shape = gv.getGlyphOutline(index)
        val iterator = shape.getPathIterator(null)
        val quads = ArrayList<EmQuad>()

        val inv = 1f / EM_UNITS
        val coords = DoubleArray(6)
        var startX = 0f
        var startY = 0f
        var curX = 0f
        var curY = 0f
        var hasPoint = false

        fun closeCurrentSubpath() {
            if (hasPoint && (abs(curX - startX) > EPS || abs(curY - startY) > EPS)) {
                quads.add(EmQuad(curX, curY, startX, startY, startX, startY))
                curX = startX
                curY = startY
            }
        }

        while (!iterator.isDone) {
            when (iterator.currentSegment(coords)) {
                PathIterator.SEG_MOVETO -> {
                    closeCurrentSubpath()
                    startX = coords[0].toFloat() * inv
                    startY = -coords[1].toFloat() * inv
                    curX = startX
                    curY = startY
                    hasPoint = true
                }

                PathIterator.SEG_LINETO -> {
                    val nx = coords[0].toFloat() * inv
                    val ny = -coords[1].toFloat() * inv
                    quads.add(EmQuad(curX, curY, nx, ny, nx, ny))
                    curX = nx
                    curY = ny
                }

                PathIterator.SEG_QUADTO -> {
                    val cx = coords[0].toFloat() * inv
                    val cy = -coords[1].toFloat() * inv
                    val nx = coords[2].toFloat() * inv
                    val ny = -coords[3].toFloat() * inv
                    quads.add(EmQuad(curX, curY, cx, cy, nx, ny))
                    curX = nx
                    curY = ny
                }

                PathIterator.SEG_CUBICTO -> {
                    val p0x = curX
                    val p0y = curY
                    val p1x = coords[0].toFloat() * inv
                    val p1y = -coords[1].toFloat() * inv
                    val p2x = coords[2].toFloat() * inv
                    val p2y = -coords[3].toFloat() * inv
                    val p3x = coords[4].toFloat() * inv
                    val p3y = -coords[5].toFloat() * inv
                    addCubicAsQuads(quads, p0x, p0y, p1x, p1y, p2x, p2y, p3x, p3y)
                    curX = p3x
                    curY = p3y
                }

                PathIterator.SEG_CLOSE -> {
                    closeCurrentSubpath()
                }
            }
            iterator.next()
        }
        closeCurrentSubpath()
        return quads
    }

    /** 三次曲线按中点 de Casteljau 拆两段，每段用最佳二次逼近（控制点 (3P1+3P2-P0-P3)/4）。 */
    private fun addCubicAsQuads(
        out: MutableList<EmQuad>,
        p0x: Float, p0y: Float,
        p1x: Float, p1y: Float,
        p2x: Float, p2y: Float,
        p3x: Float, p3y: Float
    ) {
        val m01x = (p0x + p1x) * 0.5f
        val m01y = (p0y + p1y) * 0.5f
        val m12x = (p1x + p2x) * 0.5f
        val m12y = (p1y + p2y) * 0.5f
        val m23x = (p2x + p3x) * 0.5f
        val m23y = (p2y + p3y) * 0.5f
        val m012x = (m01x + m12x) * 0.5f
        val m012y = (m01y + m12y) * 0.5f
        val m123x = (m12x + m23x) * 0.5f
        val m123y = (m12y + m23y) * 0.5f
        val midX = (m012x + m123x) * 0.5f
        val midY = (m012y + m123y) * 0.5f

        // 左半段：P0, m01, m012, mid
        val lcx = (3f * m01x + 3f * m012x - p0x - midX) * 0.25f
        val lcy = (3f * m01y + 3f * m012y - p0y - midY) * 0.25f
        out.add(EmQuad(p0x, p0y, lcx, lcy, midX, midY))

        // 右半段：mid, m123, m23, P3
        val rcx = (3f * m123x + 3f * m23x - midX - p3x) * 0.25f
        val rcy = (3f * m123y + 3f * m23y - midY - p3y) * 0.25f
        out.add(EmQuad(midX, midY, rcx, rcy, p3x, p3y))
    }

    companion object {
        /** 归一化单位：1 em = 4096 单位（与 slug 索引位宽 12 对齐）。 */
        const val EM_UNITS = 4096f
        private const val MAX_SHAPE_CACHE = 4096
        private const val EPS = 1e-5f
        private val EMPTY_OUTLINE = GlyphOutline(emptyList())
    }
}
