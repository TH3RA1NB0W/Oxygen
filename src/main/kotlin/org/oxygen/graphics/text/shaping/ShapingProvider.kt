package org.oxygen.graphics.text.shaping

/** 整形样式位（与 AWT 解耦，供未来 HarfBuzz provider 复用）。 */
object TextStyle {
    const val BOLD = 1
    const val ITALIC = 2
    const val UNDERLINE = 4
    const val STRIKE = 8
}

/**
 * 单个整形后字形。所有距离单位为 em 分数（与字号无关），由调用方乘逻辑 em。
 * 字段语义对齐 HarfBuzz：glyphKey 为 provider 内部不透明字形 id，cluster 为源文本字符下标。
 */
data class ShapedGlyph(
    val glyphKey: Int,
    val xAdvance: Float,
    val xOffset: Float = 0f,
    val yOffset: Float = 0f,
    val cluster: Int = 0
)

data class ShapedRun(
    val glyphs: List<ShapedGlyph>,
    val advance: Float = glyphs.fold(0f) { acc, glyph -> acc + glyph.xAdvance }
)

/** em 空间二次贝塞尔（(x0,y0) -> 控制点 (cx,cy) -> (x1,y1)），y 轴向上，单位为 em 分数。 */
data class EmQuad(
    val x0: Float,
    val y0: Float,
    val cx: Float,
    val cy: Float,
    val x1: Float,
    val y1: Float
)

data class GlyphOutline(val curves: List<EmQuad>)

/** 以 em 分数表达的字体度量（ascent/descent 为正数，lineGap 可为负）。 */
data class LineMetrics(
    val ascent: Float,
    val descent: Float,
    val lineGap: Float = 0f,
    val xHeight: Float = 0f,
    val underlineOffset: Float = 0f,
    val underlineThickness: Float = 0f
)

/**
 * 文本整形与字形轮廓来源。实现不得依赖 java.awt 类型，以便未来替换为 HarfBuzz provider。
 * faceId 由 provider 分配并持有，调用方只保存整数句柄。
 */
interface ShapingProvider {
    val id: String

    fun registerFace(font: Any): Int

    fun unregisterFace(faceId: Int)

    fun hasGlyph(faceId: Int, codePoint: Int): Boolean

    /** 码点 -> provider 内部字形 id；无对应字形时返回 0。 */
    fun glyphKey(faceId: Int, codePoint: Int): Int

    /** 对同一 face、同一方向的单段文本整形，结果单位为 em 分数。 */
    fun shape(faceId: Int, text: String, styleFlags: Int = 0): ShapedRun

    /** 取字形轮廓（em 空间，y 向上）；无法解析时返回空轮廓。 */
    fun outline(faceId: Int, glyphKey: Int): GlyphOutline

    fun lineMetrics(faceId: Int): LineMetrics
}
