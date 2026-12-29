package org.oxygen.graphics.text.slug

import org.oxygen.graphics.text.core.GlyphStore
import org.oxygen.graphics.text.core.RasterGlyph
import org.oxygen.graphics.text.shaping.ShapedGlyph
import org.oxygen.graphics.text.shaping.ShapingProvider

/**
 * 单次 drawString 调用内的字形提交器：
 * 负责整形/逐字布局 -> 顶点组装 -> SlugRenderer.drawBatch。
 * 只在渲染线程使用；生命周期为一次 drawString。
 * 缺字/未就绪字形由 GlyphStore 返回“口”占位或本帧跳过（不再有 Legacy 位图回退）。
 *
 * 纯解析模式：所有字形按亚像素精度提交（pen/baseline 不做整数取整），
 * 与 SLUG 的分辨率无关渲染理念对齐。旧的小字缓存图集（SlugCacheAtlas）已停用——
 * 其正确性依赖“pen 取整固定亚像素相位”，若要恢复须先给缓存 key 加相位维。
 */
class SlugTextPainter(
    private val provider: ShapingProvider,
    private val faceId: Int,
    private val store: GlyphStore,
    private val headerCache: HashMap<Int, Int>,
    private val emLogical: Float,
    private val baseline: Float,
    /** Null while [SlugRenderer.isBatching] (the run captured its own view). */
    private val view: SlugRenderer.SlugView?,
    private val onDecoration: (x0: Float, x1: Float, y: Float, thickness: Float, color: Int) -> Unit,
    /** 字形间追加字距（GUI 单位），仅用于 tracking 文本。 */
    private val tracking: Float = 0f,
    /** 外发光模糊半径（GUI 逻辑像素）；> 0 时字形以模糊覆盖度模式（mode 2）提交。 */
    private val glowRadiusLogical: Float = 0f
) {

    private class VertexSink(initialVertices: Int) {
        var data = FloatArray(initialVertices * 14)
        var vertexCount = 0
            private set

        fun addVertex(
            x: Float, y: Float, lx: Float, ly: Float, header: Float,
            r: Float, g: Float, b: Float, a: Float,
            mode: Float = 0f, uvx: Float = 0f, uvy: Float = 0f,
            scaleX: Float = 0f, scaleY: Float = 0f
        ) {
            if ((vertexCount + 1) * 14 > data.size) {
                data = data.copyOf(data.size * 2)
            }
            val base = vertexCount * 14
            data[base] = x
            data[base + 1] = y
            data[base + 2] = lx
            data[base + 3] = ly
            data[base + 4] = header
            data[base + 5] = mode
            data[base + 6] = scaleX
            data[base + 7] = scaleY
            data[base + 8] = r
            data[base + 9] = g
            data[base + 10] = b
            data[base + 11] = a
            data[base + 12] = uvx
            data[base + 13] = uvy
            vertexCount++
        }

        fun reset() {
            vertexCount = 0
        }
    }

    // One painter is alive at a time on the render thread, so the vertex scratch is shared across
    // draws instead of allocating a fresh ~14 KB FloatArray per string. Reset on construction so a
    // dropped painter can never leak vertices into the next one.
    private val sink: VertexSink get() = sharedSink

    init {
        sharedSink.reset()
    }

    /**
     * 绘制一段不含 § 码的文本，返回本段结束后的 penX。
     * color 已包含 shadow 处理；underline / strikeThrough 由调用方按当前状态传入。
     */
    fun drawRun(
        runText: String,
        color: Int,
        underline: Boolean,
        strikeThrough: Boolean,
        penStart: Float
    ): Float {
        if (runText.isEmpty()) {
            return penStart
        }
        val glyphs: List<ShapedGlyph> = provider.shape(faceId, runText, 0).glyphs

        var penX = penStart
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val a = ((color ushr 24) and 0xFF) / 255f
        val mode = if (glowRadiusLogical > 0f) MODE_GLOW else MODE_ANALYTIC
        val lastIndex = glyphs.size - 1
        for (glyphIndex in 0 until glyphs.size) {
            val glyph = glyphs[glyphIndex]
            val cluster = glyph.cluster.coerceIn(0, runText.length - 1)
            val codePoint = runText.codePointAt(cluster)
            val data = store.get(codePoint)
            val startPen = penX
            val gx = penX + glyph.xOffset * emLogical
            if (data != null) {
                val packed = data.packed
                if (packed != null) {
                    var header = headerCache[data.glyphKey]
                    if (header == null) {
                        header = SlugRenderer.registerGlyph(faceId, data.glyphKey, packed)
                        headerCache[data.glyphKey] = header
                    }
                    if (header >= 0 && SlugRenderer.isGlyphReady(header)) {
                        val local = data.local
                        val headerValue = header.toFloat()
                        val left = gx + local.originX * emLogical
                        val top = baseline - (local.originY + local.sizeY) * emLogical
                        val right = left + local.sizeX * emLogical
                        val bottom = top + local.sizeY * emLogical
                        val scaleX = local.sizeX * emLogical
                        val scaleY = local.sizeY * emLogical
                        sink.addVertex(left, top, 0f, 1f, headerValue, r, g, b, a, mode, 0f, 0f, scaleX, scaleY)
                        sink.addVertex(left, bottom, 0f, 0f, headerValue, r, g, b, a, mode, 0f, 0f, scaleX, scaleY)
                        sink.addVertex(right, bottom, 1f, 0f, headerValue, r, g, b, a, mode, 0f, 0f, scaleX, scaleY)
                        sink.addVertex(right, top, 1f, 1f, headerValue, r, g, b, a, mode, 0f, 0f, scaleX, scaleY)
                    } else if (header < 0 && glowRadiusLogical <= 0f) {
                        // SLUG 数据纹理容量耗尽：按轮廓现栅格化到 R8 回退图集
                        val raster = data.raster ?: GlyphRasterAtlas.lazyRaster(provider, faceId, data.glyphKey)
                        if (raster != null) emitRasterQuad(data.glyphKey, raster, gx, r, g, b, a)
                    }
                } else if (data.raster != null && glowRadiusLogical <= 0f) {
                    emitRasterQuad(data.glyphKey, data.raster, gx, r, g, b, a)
                }
            }
            val penAfter = gx + glyph.xAdvance * emLogical
            if (strikeThrough) {
                onDecoration(startPen, penAfter, baseline - strikeOffset, 0.67f, color)
            }
            if (underline) {
                onDecoration(startPen, penAfter, baseline + 1.5f, 0.67f, color)
            }
            penX = penAfter + (if (glyphIndex < lastIndex) tracking else 0f)
        }
        return penX
    }

    var strikeOffset: Float = 0f

    /** R8 覆盖度回退字形：mode 1 采样 uAtlas 的覆盖度（UV 由 GlyphRasterAtlas 图集给出）。 */
    private fun emitRasterQuad(
        glyphKey: Int, raster: RasterGlyph, gx: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        val sprite = GlyphRasterAtlas.sprite(faceId, glyphKey, raster) ?: return
        val local = raster.local
        val left = gx + local.originX * emLogical
        val top = baseline - (local.originY + local.sizeY) * emLogical
        val right = left + local.sizeX * emLogical
        val bottom = top + local.sizeY * emLogical
        sink.addVertex(left, top, 0f, 1f, 0f, r, g, b, a, MODE_ATLAS, sprite.u0, sprite.vTop, 0f, 0f)
        sink.addVertex(left, bottom, 0f, 0f, 0f, r, g, b, a, MODE_ATLAS, sprite.u0, sprite.vBottom, 0f, 0f)
        sink.addVertex(right, bottom, 1f, 0f, 0f, r, g, b, a, MODE_ATLAS, sprite.u1, sprite.vBottom, 0f, 0f)
        sink.addVertex(right, top, 1f, 1f, 0f, r, g, b, a, MODE_ATLAS, sprite.u1, sprite.vTop, 0f, 0f)
    }

    /** 提交一个已定位的 SLUG 字形 quad（布局缓存命中路径，mode 0）。 */
    fun emitSlugQuad(
        left: Float, top: Float, right: Float, bottom: Float,
        header: Int, scaleX: Float, scaleY: Float, color: Int
    ) {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val a = ((color ushr 24) and 0xFF) / 255f
        val headerValue = header.toFloat()
        sink.addVertex(left, top, 0f, 1f, headerValue, r, g, b, a, MODE_ANALYTIC, 0f, 0f, scaleX, scaleY)
        sink.addVertex(left, bottom, 0f, 0f, headerValue, r, g, b, a, MODE_ANALYTIC, 0f, 0f, scaleX, scaleY)
        sink.addVertex(right, bottom, 1f, 0f, headerValue, r, g, b, a, MODE_ANALYTIC, 0f, 0f, scaleX, scaleY)
        sink.addVertex(right, top, 1f, 1f, headerValue, r, g, b, a, MODE_ANALYTIC, 0f, 0f, scaleX, scaleY)
    }

    /** 提交当前累积的一批字形（文本段结束时调用）。 */
    fun flush() {
        if (sink.vertexCount > 0) {
            SlugRenderer.submit(sink.data, sink.vertexCount, view, glowRadiusLogical)
            sink.reset()
        }
    }

    private companion object {
        const val MODE_ANALYTIC = 0f
        const val MODE_ATLAS = 1f
        const val MODE_GLOW = 2f
        val sharedSink = VertexSink(256)
    }
}
