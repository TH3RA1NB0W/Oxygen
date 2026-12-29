package org.oxygen.graphics.text.slug

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL13
import org.oxygen.graphics.text.core.GlyphLocalTransform
import org.oxygen.graphics.text.core.RasterGlyph
import org.oxygen.graphics.text.shaping.EmQuad
import org.oxygen.graphics.text.shaping.ShapingProvider
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * SLUG 字形回退：CPU 栅格化轮廓为 R8（GL_LUMINANCE）覆盖度位图并打包进单张图集。
 * 仅当 SLUG 打包失败（复杂字形/超限）或 [SlugTextures] 曲线/band 容量耗尽时使用；
 * 渲染线程经 slug_text 的 atlas 分支（mode 1，采样 `uAtlas` 的 `.r`）绘制。
 *
 * 位图生成纯 CPU，可在 GlyphStore 工作线程调用；图集上传与 [sprite] 只在渲染线程调用。
 */
object GlyphRasterAtlas {

    const val SIZE = 512
    private const val EM_PX = 48f
    private const val PAD_PX = 1
    private const val PAD_EM = PAD_PX / EM_PX
    private const val SUB_Y = 4
    private const val STEPS = 8
    private const val MAX_CELL = 128

    class Sprite(val u0: Float, val vBottom: Float, val u1: Float, val vTop: Float)

    private var pixels: ByteArray? = null
    private var uploadBuf: java.nio.ByteBuffer? = null
    private var texture = 0
    private var dirty = false
    private var cursorX = 0
    private var cursorY = 0
    private var rowHeight = 0
    private val sprites = HashMap<Long, Sprite>()
    private val lazyCache = HashMap<Long, RasterGlyph?>()

    val textureId: Int get() = texture
    val atlasSize: Int get() = SIZE

    /**
     * 将 em 空间二次曲线轮廓栅格化为覆盖度位图。返回 null 表示轮廓无效。
     * 纯 CPU 无 GL 调用，线程安全（不读写图集状态）。
     */
    fun rasterize(quads: List<EmQuad>): RasterGlyph? {
        if (quads.isEmpty()) return null
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (q in quads) {
            minX = min(minX, min(q.x0, min(q.cx, q.x1)))
            maxX = max(maxX, max(q.x0, max(q.cx, q.x1)))
            minY = min(minY, min(q.y0, min(q.cy, q.y1)))
            maxY = max(maxY, max(q.y0, max(q.cy, q.y1)))
        }
        if (!minX.isFinite() || !minY.isFinite() || !maxX.isFinite() || !maxY.isFinite()) return null
        val originX = minX - PAD_EM
        val originY = minY - PAD_EM
        val sizeX = max(maxX + PAD_EM - originX, 1e-4f)
        val sizeY = max(maxY + PAD_EM - originY, 1e-4f)
        val w = ceil(sizeX * EM_PX).toInt().coerceIn(1, MAX_CELL)
        val h = ceil(sizeY * EM_PX).toInt().coerceIn(1, MAX_CELL)

        // 展开为像素空间线段（y 向下）：px = (x - originX) * EM_PX, py = (originY + sizeY - y) * EM_PX
        val segCount = quads.size * STEPS
        val segs = FloatArray(segCount * 4)
        var si = 0
        val topY = originY + sizeY
        for (q in quads) {
            var prevX = (q.x0 - originX) * EM_PX
            var prevY = (topY - q.y0) * EM_PX
            for (step in 1..STEPS) {
                val t = step.toFloat() / STEPS
                val u = 1f - t
                val ex = u * u * q.x0 + 2f * u * t * q.cx + t * t * q.x1
                val ey = u * u * q.y0 + 2f * u * t * q.cy + t * t * q.y1
                val px = (ex - originX) * EM_PX
                val py = (topY - ey) * EM_PX
                segs[si] = prevX
                segs[si + 1] = prevY
                segs[si + 2] = px
                segs[si + 3] = py
                si += 4
                prevX = px
                prevY = py
            }
        }

        val coverage = ByteArray(w * h)
        val acc = FloatArray(w + 1)
        val crossX = FloatArray(segCount + 1)
        val crossDir = IntArray(segCount + 1)

        for (row in 0 until h) {
            java.util.Arrays.fill(acc, 0f)
            for (sub in 0 until SUB_Y) {
                val y = row + (sub + 0.5f) / SUB_Y
                var count = 0
                var p = 0
                while (p < si) {
                    val ay = segs[p + 1]
                    val by = segs[p + 3]
                    if ((ay <= y && y < by) || (by <= y && y < ay)) {
                        val ax = segs[p]
                        val bx = segs[p + 2]
                        val t = (y - ay) / (by - ay)
                        val x = ax + (bx - ax) * t
                        val dir = if (by > ay) 1 else -1
                        var k = count
                        while (k > 0 && crossX[k - 1] > x) {
                            crossX[k] = crossX[k - 1]
                            crossDir[k] = crossDir[k - 1]
                            k--
                        }
                        crossX[k] = x
                        crossDir[k] = dir
                        count++
                    }
                    p += 4
                }
                if (count == 0) continue
                var winding = 0
                var prevX = 0f
                for (i in 0 until count) {
                    val x = crossX[i]
                    if (winding != 0 && x > prevX) {
                        addSpan(acc, w, prevX, x)
                    }
                    winding += crossDir[i]
                    prevX = x
                }
            }
            val rowBase = row * w
            for (i in 0 until w) {
                val c = acc[i]
                if (c > 0f) {
                    coverage[rowBase + i] = (c * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
                }
            }
        }
        return RasterGlyph(w, h, coverage, GlyphLocalTransform(originX, originY, sizeX, sizeY))
    }

    private fun addSpan(acc: FloatArray, width: Int, xa0: Float, xb0: Float) {
        val xa = xa0.coerceIn(0f, width.toFloat())
        val xb = xb0.coerceIn(0f, width.toFloat())
        if (xb <= xa) return
        val iStart = xa.toInt().coerceIn(0, width - 1)
        val iEnd = (xb - 1e-5f).toInt().coerceIn(0, width - 1)
        val inv = 1f / SUB_Y
        for (i in iStart..iEnd) {
            val left = if (i < xa) xa else i.toFloat()
            val right = if (i + 1 > xb) xb else (i + 1).toFloat()
            val overlap = right - left
            if (overlap > 0f) acc[i] += overlap * inv
        }
    }

    /** 渲染线程：把这个字形放进 R8 图集并返回 UV；图集满返回 null（调用方退回占位）。 */
    fun sprite(faceId: Int, glyphKey: Int, raster: RasterGlyph): Sprite? {
        val key = (faceId.toLong() shl 32) or (glyphKey.toLong() and 0xffffffffL)
        sprites[key]?.let { return it }
        val pix = pixels ?: ByteArray(SIZE * SIZE).also { pixels = it }
        val cw = min(raster.width + PAD_PX * 2, SIZE)
        val ch = min(raster.height + PAD_PX * 2, SIZE)
        if (cursorX + cw > SIZE) {
            cursorX = 0
            cursorY += rowHeight
            rowHeight = 0
        }
        if (cursorY + ch > SIZE) return null
        val ox = cursorX + PAD_PX
        val oy = cursorY + PAD_PX
        val rw = min(raster.width, SIZE - ox)
        val rh = min(raster.height, SIZE - oy)
        for (row in 0 until rh) {
            // 位图行 0 是字形顶部；图集缓冲行 0 是 GL 纹理底部，因此上下翻转写入。
            val dstRow = oy + (rh - 1 - row)
            System.arraycopy(raster.coverage, row * raster.width, pix, dstRow * SIZE + ox, rw)
        }
        cursorX += cw
        rowHeight = max(rowHeight, ch)
        dirty = true
        val f = SIZE.toFloat()
        val sprite = Sprite(ox / f, oy / f, (ox + rw) / f, (oy + rh) / f)
        sprites[key] = sprite
        return sprite
    }

    /** 渲染线程：新增字形后把整个图集重新上传（只在有新回退字形时发生）。 */
    fun flushIfDirty() {
        val pix = pixels ?: return
        if (texture != 0 && !dirty) return
        val prevUnit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        GL13.glActiveTexture(GL13.GL_TEXTURE0)
        try {
            if (texture == 0) {
                texture = GL11.glGenTextures()
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
            } else {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
            }
            val buf = uploadBuf ?: BufferUtils.createByteBuffer(SIZE * SIZE).also { uploadBuf = it }
            buf.clear()
            buf.put(pix)
            buf.flip()
            GL11.glTexImage2D(
                GL11.GL_TEXTURE_2D, 0, GL11.GL_LUMINANCE, SIZE, SIZE, 0,
                GL11.GL_LUMINANCE, GL11.GL_UNSIGNED_BYTE, buf
            )
            dirty = false
        } finally {
            GL13.glActiveTexture(prevUnit)
        }
    }

    /** 渲染线程：SLUG 数据纹理容量满时按轮廓现栅格化（按 face/glyphKey 缓存）。 */
    fun lazyRaster(provider: ShapingProvider, faceId: Int, glyphKey: Int): RasterGlyph? {
        val key = (faceId.toLong() shl 32) or (glyphKey.toLong() and 0xffffffffL)
        if (lazyCache.containsKey(key)) return lazyCache[key]
        val outline = try {
            provider.outline(faceId, glyphKey)
        } catch (_: Throwable) {
            null
        }
        val raster = if (outline != null) rasterize(outline.curves) else null
        lazyCache[key] = raster
        return raster
    }

    /** 字体重置时释放图集纹理与缓存（由 SlugRenderer 的重置流程调用）。 */
    fun dispose() {
        if (texture != 0) {
            runCatching { GL11.glDeleteTextures(texture) }
            texture = 0
        }
        pixels = null
        uploadBuf = null
        dirty = false
        cursorX = 0
        cursorY = 0
        rowHeight = 0
        sprites.clear()
        lazyCache.clear()
    }
}
