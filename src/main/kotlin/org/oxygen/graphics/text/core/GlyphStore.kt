package org.oxygen.graphics.text.core

import org.oxygen.graphics.text.shaping.ShapingProvider
import org.oxygen.graphics.text.slug.GlyphRasterAtlas
import org.oxygen.graphics.text.slug.SlugPacker
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 单 face 的字形数据缓存（线程安全）：码点 / glyphKey -> GlyphData（轮廓 + SLUG 打包结果）。
 *
 * 渲染线程首次遇到未缓存字形时只提交后台任务并立即返回“口”占位字形（[FALLBACK]），
 * 由 2 个 daemon 工作线程完成 AWT 轮廓提取 + 打包；后续帧命中缓存后替换为真实字形。
 * GL 资源仍由渲染线程在首次注册时上传。
 */
class GlyphStore(
    private val provider: ShapingProvider,
    val faceId: Int
) {

    private val byCodePoint = ConcurrentHashMap<Int, GlyphData>()
    private val byGlyphKey = ConcurrentHashMap<Int, GlyphData>()
    /** codePoint -> 提交任务时的 epoch，用于 clear 后丢弃过期结果并避免误删新任务标记。 */
    private val pending = ConcurrentHashMap<Int, Int>()
    private val missing = ConcurrentHashMap.newKeySet<Int>()

    @Volatile
    private var epoch = 0

    /** 每次填充/替换字形数据自增；上层布局缓存据此失效。 */
    @Volatile
    var revision: Long = 0L
        private set

    /** 取字形数据；未命中时异步入队并返回占位字形，空白/控制字符返回 null。 */
    fun get(codePoint: Int): GlyphData? {
        byCodePoint[codePoint]?.let { return it }
        if (isImmediateBlank(codePoint)) {
            return null
        }
        if (missing.contains(codePoint)) {
            return FALLBACK
        }
        val jobEpoch = epoch
        if (pending.putIfAbsent(codePoint, jobEpoch) == null) {
            WORKER.execute { buildAsync(codePoint, jobEpoch) }
        }
        return FALLBACK
    }

    private fun buildAsync(codePoint: Int, jobEpoch: Int) {
        try {
            if (epoch != jobEpoch) {
                return
            }
            val glyphKey = provider.glyphKey(faceId, codePoint)
            if (epoch != jobEpoch) {
                return
            }
            if (glyphKey == 0) {
                missing.add(codePoint)
                return
            }
            byGlyphKey[glyphKey]?.let { existing ->
                byCodePoint[codePoint] = existing
                return
            }
            val text = String(Character.toChars(codePoint))
            val shaped = provider.shape(faceId, text, 0)
            val advance = if (shaped.glyphs.isNotEmpty()) shaped.glyphs[0].xAdvance else shaped.advance
            val outline = provider.outline(faceId, glyphKey)
            var data = SlugPacker.pack(glyphKey, advance, outline.curves)
            if (data.packed == null && !data.isBlank) {
                // SLUG 打包失败（曲线数超限/过于复杂）：栅格化为 R8 覆盖度位图作为回退
                val raster = GlyphRasterAtlas.rasterize(outline.curves)
                if (raster != null) {
                    data = GlyphData(glyphKey, advance, raster.local, null, data.unsupportedReason, raster)
                }
            }
            if (epoch != jobEpoch) {
                return
            }
            if (data.packed == null && data.raster == null) {
                if (data.isBlank) {
                    byCodePoint[codePoint] = data
                } else {
                    // 回退栅格化也失败：显示占位“口”
                    missing.add(codePoint)
                    System.err.println("[OxygenFont] 字形打包失败 U+" + Integer.toHexString(codePoint) + ": " + data.unsupportedReason)
                }
                return
            }
            byCodePoint[codePoint] = data
            byGlyphKey[glyphKey] = data
            revision++
        } catch (t: Throwable) {
            missing.add(codePoint)
            System.err.println("[OxygenFont] 字形构建失败 U+" + Integer.toHexString(codePoint) + ": " + t.message)
        } finally {
            pending.remove(codePoint, jobEpoch)
        }
    }

    /** 常见空白/控制/零宽字符直接跳过，避免占位框短暂出现。 */
    private fun isImmediateBlank(codePoint: Int): Boolean {
        if (codePoint <= 0x20) {
            return true
        }
        return Character.isWhitespace(codePoint) ||
            Character.isISOControl(codePoint) ||
            codePoint == 0x00A0 ||
            codePoint == 0x200B ||
            codePoint == 0x200C ||
            codePoint == 0x200D ||
            codePoint == 0x200E ||
            codePoint == 0x200F ||
            codePoint == 0xFEFF
    }

    fun getByGlyphKey(glyphKey: Int): GlyphData? = byGlyphKey[glyphKey]

    fun clear() {
        epoch++
        revision++
        byCodePoint.clear()
        byGlyphKey.clear()
        pending.clear()
        missing.clear()
    }

    val size: Int
        get() = byGlyphKey.size

    companion object {
        private val WORKER_ID = AtomicInteger()
        private val WORKER = Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "OxygenFont Glyph Worker " + WORKER_ID.incrementAndGet()).apply {
                isDaemon = true
            }
        }
        private val FALLBACK: GlyphData by lazy { SlugPacker.buildFallback() }
    }
}
