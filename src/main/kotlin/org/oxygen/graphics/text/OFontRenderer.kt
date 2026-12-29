package org.oxygen.graphics.text

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import org.lwjgl.opengl.GL11
import org.oxygen.graphics.text.core.GlyphStore
import org.oxygen.graphics.text.shaping.ShapingProvider
import org.oxygen.graphics.text.shaping.ShapingRuntime
import org.oxygen.graphics.text.slug.SlugRenderer
import org.oxygen.graphics.text.slug.SlugTextPainter
import java.awt.Font
import kotlin.math.roundToInt

/**
 * SLUG 单管线字体渲染器：AWT 整形 + SLUG 解析/小字缓存图集。
 * Legacy 位图路径及其回退已移除；后端不可用时文本直接不渲染（仅日志告警一次）。
 */
class OFontRenderer(
    font: Font,
    antiAlias: Boolean = true,
    fractionalMetrics: Boolean = true,
    private val keepPrivateUse: Boolean = false
) : OxygenFont(font, antiAlias, fractionalMetrics) {

    private class Decoration(
        val x0: Float,
        val x1: Float,
        val y: Float,
        val thickness: Float,
        val color: Int
    )

    companion object {
        private const val COLOR_CODE_CHARS = "0123456789abcdefklmnor"
        private const val MAX_WIDTH_CACHE = 4096
        private const val MAX_LAYOUT_CACHE = 512

        private val SYMBOL_REPLACEMENTS: Map<Char, Char> = mapOf(
            '▬' to '=', '❤' to '♥', '⋆' to '☆', '☠' to '☆', '✰' to '☆', '✫' to '☆',
            '✙' to '+', '⬅' to '←', '⬆' to '↑', '⬇' to '↓', '➡' to '→',
            '⬈' to '↗', '⬋' to '↙', '⬉' to '↖', '⬊' to '↘', '✦' to '♦'
        )
    }

    private val colorCode = IntArray(32)
    private val widthCache = HashMap<String, Int>()
    // Per-draw scratch reused to avoid allocating a list / builder for every string (render thread only).
    private val decorationScratch = ArrayList<Decoration>(4)
    private val runScratch = StringBuilder(64)

    private class LayoutGlyph(
        val header: Int,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val scaleX: Float,
        val scaleY: Float,
        /** -1 = use the caller's argb; 0..15 = § palette index (+16 at draw time when shadow). */
        val colorIndex: Int
    )

    private class GlyphLayout(
        val glyphs: Array<LayoutGlyph>,
        /** Pen advance relative to startX. */
        val advance: Float,
        val storeRevision: Long,
        val faceId: Int
    )

    /**
     * § 解析 + 整形 + 逐字定位的结果缓存（LRU）。GlyphStore.revision 变化（异步字形补齐）或字体
     * face 变化时失效；含下划线/删除线或回退字形的字符串不进缓存。
     */
    private val layoutCache = object : LinkedHashMap<String, GlyphLayout>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GlyphLayout>): Boolean =
            size > MAX_LAYOUT_CACHE
    }

    private val noDecoration: (Float, Float, Float, Float, Int) -> Unit = { _, _, _, _, _ -> }

    private var cachedDisplayWidth = -1
    private var cachedDisplayHeight = -1
    private var cachedGuiScale = -1
    private var cachedDeviceScale = 1f

    private var shapedProvider: ShapingProvider? = null
    private var shapedFaceId = -1
    private var shapedFaceFont: Font? = null
    private var glyphStore: GlyphStore? = null
    private var glyphStoreFaceId = -1
    private var glyphStoreProvider: ShapingProvider? = null
    private val slugHeaderCache = HashMap<Int, Int>()

    init {
        setupMinecraftColorCodes()
    }

    fun drawStringWithShadow(text: String, x: Float, y: Float, color: Int): Float =
        drawStringWithShadow(text, x.toDouble(), y.toDouble(), color)

    fun drawStringWithShadow(text: String, x: Double, y: Double, color: Int): Float {
        val shadowEnd = drawString(text, x + 0.5, y + 0.5, color, true)
        val textEnd = drawString(text, x, y, color, false)
        return maxOf(shadowEnd, textEnd)
    }

    fun drawString(text: String, x: Float, y: Float, color: Int): Float =
        drawString(text, x.toDouble(), y.toDouble(), color, false)

    fun drawCenteredString(text: String, x: Float, y: Float, color: Int): Float =
        drawString(text, x - getStringWidth(text) / 2, y, color)

    fun drawString(text: String, x: Double, y: Double, color: Int, shadow: Boolean): Float {
        val prepared = sanitize(text)
        if (prepared.isEmpty()) {
            return 0f
        }
        val argb = adjustColor(color, shadow)
        return renderSlug(prepared, x - 1.0, y, argb, shadow)
    }

    /**
     * 带字距绘制：按整形结果落位并逐字形追加 tracking。供 FlatUi / MainMenu tracking 循环使用。
     */
    fun drawStringTracked(text: String, x: Float, y: Float, color: Int, tracking: Float, shadow: Boolean = false): Float {
        if (text.isEmpty()) {
            return x
        }
        if (tracking == 0f) {
            return if (shadow) drawStringWithShadow(text, x, y, color) else drawString(text, x, y, color)
        }
        val prepared = sanitize(text)
        if (prepared.isEmpty()) {
            return x
        }
        if (shadow) {
            val shadowEnd = renderSlugTracked(prepared, x + 0.5 - 1.0, y + 0.5, adjustColor(color, true), tracking)
            val mainEnd = renderSlugTracked(prepared, x - 1.0, y.toDouble(), adjustColor(color, false), tracking)
            return maxOf(shadowEnd, mainEnd)
        }
        return renderSlugTracked(prepared, x - 1.0, y.toDouble(), adjustColor(color, false), tracking)
    }

    /**
     * 绘制 [text] 的外发光层（字形覆盖度的高斯模糊），位置与 [drawString] 完全重合；应先画它再画实体字。
     * [glowRadius] 为 GUI 逻辑像素半径；[passes] 重复提交以叠加亮度（对应 Epsilon-Edit BlurText 的 intensity）。
     */
    fun drawStringGlow(text: String, x: Float, y: Float, color: Int, glowRadius: Float, passes: Int = 1): Float {
        if (glowRadius <= 0f || text.isEmpty()) return x
        val prepared = sanitize(text)
        if (prepared.isEmpty()) return x
        val argb = adjustColor(color, false)
        var end = x
        val count = passes.coerceIn(1, 5)
        repeat(count) {
            end = renderSlugGlow(prepared, x - 1.0, y.toDouble(), argb, glowRadius)
        }
        return end
    }

    /** 外发光绘制：与 [renderSlug] 同布局，但字形以 mode 2（模糊覆盖度）提交，不处理 § 码与装饰线。 */
    private fun renderSlugGlow(text: String, startX: Double, startY: Double, argb: Int, glowRadius: Float): Float {
        ensureDeviceScale(currentDeviceScale())
        SlugRenderer.pumpUploads()
        val baseline = startY.toFloat() + ascent
        val emLogical = font.size2D * 0.5f
        val provider = ShapingRuntime.provider
        val faceId = shapedFace()
        val store = ensureGlyphStore(provider, faceId)
        val painter = SlugTextPainter(
            provider, faceId, store, slugHeaderCache, emLogical, baseline,
            currentView(),
            { _, _, _, _, _ -> },
            glowRadiusLogical = glowRadius
        )
        val end = painter.drawRun(text, argb, false, false, startX.toFloat())
        painter.flush()
        return end
    }

    fun getStringWidth(text: String?): Int {
        if (text.isNullOrEmpty()) {
            return 0
        }
        widthCache[text]?.let { return it }

        val prepared = sanitize(text)
        val result = measureShaped(prepared).width.roundToInt().coerceAtLeast(0)

        if (widthCache.size >= MAX_WIDTH_CACHE) {
            widthCache.clear()
        }
        widthCache[text] = result
        return result
    }

    /** 带字距的浮点宽度：按 ShapedRun 的 float advance 累加，最后只加一次 tracking。 */
    fun getStringWidthTracked(text: String?, tracking: Float): Float {
        if (text.isNullOrEmpty()) {
            return 0f
        }
        val prepared = sanitize(text)
        val measure = measureShaped(prepared)
        return measure.width + tracking * (measure.glyphCount - 1).coerceAtLeast(0)
    }

    override fun setFont(newFont: Font) {
        super.setFont(newFont)
        releaseShapedFace()
        widthCache.clear()
    }

    private class ShapedMeasure(val width: Float, val glyphCount: Int)

    private fun shapedFace(): Int {
        val provider = ShapingRuntime.provider
        val currentFont = font
        if (provider !== shapedProvider || currentFont !== shapedFaceFont || shapedFaceId <= 0) {
            releaseShapedFace()
            shapedProvider = provider
            shapedFaceFont = currentFont
            shapedFaceId = provider.registerFace(currentFont)
        }
        return shapedFaceId
    }

    private fun releaseShapedFace() {
        val provider = shapedProvider
        if (provider != null && shapedFaceId > 0) {
            try {
                provider.unregisterFace(shapedFaceId)
            } catch (_: Throwable) {
            }
        }
        shapedProvider = null
        shapedFaceId = -1
        shapedFaceFont = null
        glyphStore?.clear()
        glyphStore = null
        glyphStoreFaceId = -1
        glyphStoreProvider = null
        slugHeaderCache.clear()
        layoutCache.clear()
    }

    /** 按 § 颜色/格式码切段整形，宽度以逻辑 em 换算回 GUI 单位。 */
    private fun measureShaped(prepared: String): ShapedMeasure {
        if (prepared.isEmpty()) {
            return ShapedMeasure(0f, 0)
        }
        val faceId = shapedFace()
        val provider = ShapingRuntime.provider
        val emLogical = font.size2D * 0.5f
        var total = 0f
        var count = 0
        val run = runScratch
        run.setLength(0)
        var index = 0
        while (index <= prepared.length) {
            if (index == prepared.length || (prepared[index] == '\u00a7' && index + 1 < prepared.length)) {
                if (run.isNotEmpty()) {
                    val shaped = provider.shape(faceId, run.toString(), 0)
                    total += shaped.advance * emLogical
                    count += shaped.glyphs.size
                    run.setLength(0)
                }
                index += if (index < prepared.length) 2 else 1
                continue
            }
            run.append(prepared[index])
            index++
        }
        return ShapedMeasure(total, count)
    }

    private fun ensureGlyphStore(provider: ShapingProvider, faceId: Int): GlyphStore {
        if (glyphStore == null || glyphStoreFaceId != faceId || glyphStoreProvider !== provider) {
            glyphStore = GlyphStore(provider, faceId)
            glyphStoreFaceId = faceId
            glyphStoreProvider = provider
            layoutCache.clear()
        }
        return glyphStore!!
    }

    /** Per-string view query only when not inside a Renderer2D text run (which captures it once). */
    private fun currentView(): SlugRenderer.SlugView? =
        if (SlugRenderer.isBatching()) null else SlugRenderer.captureView()

    /** 带字距文本绘制（不解析 § 码，无下划线/删除线）。 */
    private fun renderSlugTracked(prepared: String, startX: Double, startY: Double, argb: Int, tracking: Float): Float {
        ensureDeviceScale(currentDeviceScale())
        SlugRenderer.pumpUploads()
        val baseline = startY.toFloat() + ascent
        val emLogical = font.size2D * 0.5f
        val provider = ShapingRuntime.provider
        val faceId = shapedFace()
        val store = ensureGlyphStore(provider, faceId)
        val decorations = decorationScratch
        decorations.clear()
        val painter = SlugTextPainter(
            provider, faceId, store, slugHeaderCache, emLogical, baseline,
            currentView(),
            { x0, x1, y, thickness, color -> decorations.add(Decoration(x0, x1, y, thickness, color)) },
            tracking
        )
        val end = painter.drawRun(prepared, argb, false, false, startX.toFloat())
        painter.flush()
        if (decorations.isNotEmpty()) {
            SlugRenderer.flushTextBatch()
            drawDecorations(decorations)
        }
        return end
    }

    private fun renderSlug(text: String, startX: Double, startY: Double, argb: Int, shadow: Boolean): Float {
        ensureDeviceScale(currentDeviceScale())
        SlugRenderer.pumpUploads()
        val provider = ShapingRuntime.provider
        val faceId = shapedFace()
        val store = ensureGlyphStore(provider, faceId)

        // Layout cache: skip § parsing / shaping / positioning on hit; invalidated by GlyphStore.revision.
        val cached = layoutCache[text]
        if (cached != null && cached.faceId == faceId && cached.storeRevision == store.revision) {
            return drawCachedLayout(cached, provider, faceId, store, startX, startY, argb, shadow)
        }
        val built = buildLayout(text, provider, faceId, store)
        if (built != null) {
            layoutCache[text] = built
            return drawCachedLayout(built, provider, faceId, store, startX, startY, argb, shadow)
        }

        // 通用路径：含下划线/删除线装饰或回退字形（SLUG 数据不可用）时不走缓存。
        val baseline = startY.toFloat() + ascent
        var penX = startX.toFloat()
        val emLogical = font.size2D * 0.5f
        val decorations = decorationScratch
        decorations.clear()
        val painter = SlugTextPainter(
            provider, faceId, store, slugHeaderCache, emLogical, baseline,
            currentView(),
            { x0, x1, y, thickness, color -> decorations.add(Decoration(x0, x1, y, thickness, color)) }
        )
        painter.strikeOffset = ascent * 0.4f

        var currentColor = argb
        var underline = false
        var strikeThrough = false
        val run = runScratch
        run.setLength(0)
        var index = 0
        while (true) {
            if (index >= text.length) {
                penX = painter.drawRun(run.toString(), currentColor, underline, strikeThrough, penX)
                break
            }
            val character = text[index]
            if (character == '\u00a7' && index + 1 < text.length) {
                penX = painter.drawRun(run.toString(), currentColor, underline, strikeThrough, penX)
                run.setLength(0)
                var colorIndex = COLOR_CODE_CHARS.indexOf(text[index + 1].lowercaseChar())
                if (colorIndex < 16) {
                    underline = false
                    strikeThrough = false
                    if (colorIndex < 0) {
                        colorIndex = 15
                    }
                    var tableIndex = colorIndex
                    if (shadow) {
                        tableIndex += 16
                    }
                    currentColor = (argb and -0x1000000) or colorCode[tableIndex]
                } else if (colorIndex == 18) {
                    strikeThrough = true
                } else if (colorIndex == 19) {
                    underline = true
                } else if (colorIndex == 21) {
                    underline = false
                    strikeThrough = false
                    currentColor = argb
                }
                index += 2
                continue
            }
            run.append(character)
            index++
        }
        painter.flush()
        if (decorations.isNotEmpty()) {
            SlugRenderer.flushTextBatch()
            drawDecorations(decorations)
        }
        return penX
    }

    /** 解析 § 码并预计算每个字形的 quad；遇到装饰线或回退字形返回 null（走通用路径）。 */
    private fun buildLayout(text: String, provider: ShapingProvider, faceId: Int, store: GlyphStore): GlyphLayout? {
        val emLogical = font.size2D * 0.5f
        val ascent0 = ascent
        val glyphs = ArrayList<LayoutGlyph>(text.length)
        var penX = 0f
        var colorIndex = -1
        val run = runScratch
        run.setLength(0)
        var index = 0

        fun flushRun(): Boolean {
            if (run.isEmpty()) return true
            val runText = run.toString()
            run.setLength(0)
            val shaped = provider.shape(faceId, runText, 0).glyphs
            for (glyph in shaped) {
                val cluster = glyph.cluster.coerceIn(0, runText.length - 1)
                val codePoint = runText.codePointAt(cluster)
                val data = store.get(codePoint)
                val gx = penX + glyph.xOffset * emLogical
                if (data != null) {
                    val packed = data.packed
                    if (packed == null) return false
                    var header = slugHeaderCache[data.glyphKey]
                    if (header == null) {
                        header = SlugRenderer.registerGlyph(faceId, data.glyphKey, packed)
                        slugHeaderCache[data.glyphKey] = header
                    }
                    if (header < 0) return false
                    val local = data.local
                    val left = gx + local.originX * emLogical
                    val top = ascent0 - (local.originY + local.sizeY) * emLogical
                    val right = left + local.sizeX * emLogical
                    val bottom = top + local.sizeY * emLogical
                    glyphs.add(
                        LayoutGlyph(
                            header, left, top, right, bottom,
                            local.sizeX * emLogical, local.sizeY * emLogical, colorIndex
                        )
                    )
                }
                penX = gx + glyph.xAdvance * emLogical
            }
            return true
        }

        while (true) {
            if (index >= text.length) {
                if (!flushRun()) return null
                break
            }
            val character = text[index]
            if (character == '\u00a7' && index + 1 < text.length) {
                if (!flushRun()) return null
                val code = COLOR_CODE_CHARS.indexOf(text[index + 1].lowercaseChar())
                if (code < 16) {
                    colorIndex = if (code < 0) 15 else code
                } else if (code == 18 || code == 19) {
                    return null
                } else if (code == 21) {
                    colorIndex = -1
                }
                index += 2
                continue
            }
            run.append(character)
            index++
        }
        return GlyphLayout(glyphs.toTypedArray(), penX, store.revision, faceId)
    }

    private fun drawCachedLayout(
        layout: GlyphLayout,
        provider: ShapingProvider,
        faceId: Int,
        store: GlyphStore,
        startX: Double,
        startY: Double,
        argb: Int,
        shadow: Boolean
    ): Float {
        val emLogical = font.size2D * 0.5f
        val painter = SlugTextPainter(
            provider, faceId, store, slugHeaderCache, emLogical, startY.toFloat() + ascent,
            currentView(), noDecoration
        )
        val sx = startX.toFloat()
        val sy = startY.toFloat()
        val glyphs = layout.glyphs
        for (i in glyphs.indices) {
            val g = glyphs[i]
            if (!SlugRenderer.isGlyphReady(g.header)) continue
            val color = if (g.colorIndex < 0) argb
            else (argb and -0x1000000) or colorCode[if (shadow) g.colorIndex + 16 else g.colorIndex]
            painter.emitSlugQuad(
                sx + g.left, sy + g.top, sx + g.right, sy + g.bottom,
                g.header, g.scaleX, g.scaleY, color
            )
        }
        painter.flush()
        return sx + layout.advance
    }

    private fun drawDecorations(decorations: List<Decoration>) {
        if (decorations.isEmpty()) {
            return
        }
        GlStateManager.disableTexture2D()
        try {
            for (decoration in decorations) {
                applyColor(decoration.color)
                GL11.glBegin(GL11.GL_QUADS)
                GL11.glVertex2f(decoration.x0, decoration.y)
                GL11.glVertex2f(decoration.x1, decoration.y)
                GL11.glVertex2f(decoration.x1, decoration.y + decoration.thickness)
                GL11.glVertex2f(decoration.x0, decoration.y + decoration.thickness)
                GL11.glEnd()
            }
        } finally {
            GlStateManager.enableTexture2D()
        }
    }

    private fun currentDeviceScale(): Float {
        val mc = Minecraft.getMinecraft()
        val displayWidth = mc.displayWidth
        val displayHeight = mc.displayHeight
        val guiScale = mc.gameSettings.guiScale
        if (displayWidth != cachedDisplayWidth
            || displayHeight != cachedDisplayHeight
            || guiScale != cachedGuiScale
        ) {
            cachedDisplayWidth = displayWidth
            cachedDisplayHeight = displayHeight
            cachedGuiScale = guiScale
            cachedDeviceScale = ScaledResolution(mc).scaleFactor.toFloat()
        }
        return cachedDeviceScale
    }

    private fun applyColor(argb: Int) {
        GlStateManager.color(
            (argb shr 16 and 0xFF) / 255f,
            (argb shr 8 and 0xFF) / 255f,
            (argb and 0xFF) / 255f,
            (argb ushr 24 and 0xFF) / 255f
        )
    }

    private fun adjustColor(color: Int, shadow: Boolean): Int {
        var value = if (color == 553648127) 16777215 else color
        if ((value ushr 24) == 0) {
            value = value or -0x1000000
        }
        if (shadow) {
            value = ((value and 16579836) shr 2) or (value and -0x1000000)
        }
        return value
    }

    private fun sanitize(text: String): String {
        if (keepPrivateUse) {
            return text
        }
        var needsWork = false
        for (character in text) {
            val code = character.code
            if (code in 50000..60000 || code == 9917 || SYMBOL_REPLACEMENTS.containsKey(character)) {
                needsWork = true
                break
            }
        }
        if (!needsWork) {
            return text
        }
        val builder = StringBuilder(text.length)
        for (character in text) {
            val code = character.code
            if (code in 50000..60000 || code == 9917) {
                continue
            }
            builder.append(SYMBOL_REPLACEMENTS[character] ?: character)
        }
        return builder.toString()
    }

    private fun setupMinecraftColorCodes() {
        for (index in 0 until 32) {
            val noClue = (index shr 3 and 1) * 85
            var red = (index shr 2 and 1) * 170 + noClue
            var green = (index shr 1 and 1) * 170 + noClue
            var blue = (index shr 0 and 1) * 170 + noClue
            if (index == 6) {
                red += 85
            }
            if (index >= 16) {
                red /= 4
                green /= 4
                blue /= 4
            }
            colorCode[index] = (red and 0xFF) shl 16 or ((green and 0xFF) shl 8) or (blue and 0xFF)
        }
    }
}
