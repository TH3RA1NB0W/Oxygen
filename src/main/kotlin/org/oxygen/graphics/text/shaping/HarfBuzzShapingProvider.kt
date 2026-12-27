package org.oxygen.graphics.text.shaping

/**
 * 未来高版本 MC（LWJGL 3 + Java 22+ FFM）接入 HarfBuzz 的预留空壳。
 * 当前 JDK 8 环境不可用，仅用于保证接口边界与上层零改动；切勿在任何路径实例化调用。
 */
class HarfBuzzShapingProvider : ShapingProvider {

    override val id: String = "harfbuzz"

    private fun unsupported(): Nothing =
        throw UnsupportedOperationException("HarfBuzzShapingProvider 在 JDK 8 环境不可用，请使用 AwtShapingProvider")

    override fun registerFace(font: Any): Int = unsupported()

    override fun unregisterFace(faceId: Int) = unsupported()

    override fun hasGlyph(faceId: Int, codePoint: Int): Boolean = unsupported()

    override fun glyphKey(faceId: Int, codePoint: Int): Int = unsupported()

    override fun shape(faceId: Int, text: String, styleFlags: Int): ShapedRun = unsupported()

    override fun outline(faceId: Int, glyphKey: Int): GlyphOutline = unsupported()

    override fun lineMetrics(faceId: Int): LineMetrics = unsupported()
}
