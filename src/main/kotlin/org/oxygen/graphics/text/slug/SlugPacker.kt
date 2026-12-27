package org.oxygen.graphics.text.slug

import org.oxygen.graphics.text.core.GlyphData
import org.oxygen.graphics.text.core.GlyphLocalTransform
import org.oxygen.graphics.text.core.PackedGlyph
import org.oxygen.graphics.text.shaping.EmQuad
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 纯 CPU 的 SLUG 字形打包器（曲线只存一份 + 双轴 band 列表存相对曲线 texel 偏移）。
 *
 * - 曲线按轮廓连续存储并共享端点（n 条连续曲线占 n+1 个 texel），不再按 band 复制整条曲线；
 * - 水平 band（按 y 划分）列表按曲线 maxX 降序，供水平射线 `break`；
 *   垂直 band（按 x 划分）列表按曲线 maxY 降序，供垂直射线 `break`；
 * - 两条 axis 各自在 1..MAX_BANDS 间取最大列表最小的分段；不设字形总曲线数硬上限，
 *   仅当单 band 列表超过着色器常量循环上限 `MAX_ITEMS` 时回退占位字形（正常字体远低于该值）；
 * - 不再有 fallback 列表：射线所在 band 必然包含与该射线相交的曲线。
 * 坐标归一化到局部 [0,1]（y 向上），四边各外扩 KH = 0.06em。
 */
object SlugPacker {

    const val MAX_BANDS = 32
    /** 与 slug_text.fsh / slug_raster.fsh 的 MAX_ITEMS 保持一致。 */
    const val MAX_ITEMS = 256
    const val KH_EM = 0.06f

    private const val BAND_EPS = 1f / 1024f
    private const val MIN_EXTENT = 1e-4f
    private const val MIN_CURVE_EXTENT = 1e-6f
    private const val CONTINUITY_EPS = 1e-5f

    private class NormCurve(
        val x0: Float, val y0: Float,
        val cx: Float, val cy: Float,
        val x1: Float, val y1: Float
    ) {
        val minX: Float = min(x0, min(cx, x1))
        val maxX: Float = max(x0, max(cx, x1))
        val minY: Float = min(y0, min(cy, y1))
        val maxY: Float = max(y0, max(cy, y1))
    }

    private class EntryList(val startTexel: Int, val count: Int)

    private class AxisBands(val count: Int, val lists: Array<IntArray>, val maxList: Int)

    /** 按给定 band 数划分一条轴的 band 列表；列表按射线方向的 max 坐标降序。 */
    private fun buildAxisBands(curves: List<NormCurve>, bandCount: Int, horizontal: Boolean): Array<IntArray> =
        Array(bandCount) { band ->
            val low = band.toFloat() / bandCount - BAND_EPS
            val high = (band + 1).toFloat() / bandCount + BAND_EPS
            val selected = ArrayList<Int>()
            for (i in curves.indices) {
                val curve = curves[i]
                val lo = if (horizontal) curve.minY else curve.minX
                val hi = if (horizontal) curve.maxY else curve.maxX
                // 与射线轴平行的退化直线不参与该方向射线求交
                if (hi - lo <= MIN_CURVE_EXTENT) {
                    continue
                }
                if (hi >= low && lo <= high) {
                    selected.add(i)
                }
            }
            if (horizontal) {
                selected.sortWith(
                    compareByDescending<Int> { curves[it].maxX }.thenBy { curves[it].minX }
                )
            } else {
                selected.sortWith(
                    compareByDescending<Int> { curves[it].maxY }.thenBy { curves[it].minY }
                )
            }
            selected.toIntArray()
        }

    private fun chooseBands(curves: List<NormCurve>, horizontal: Boolean): AxisBands {
        var bestCount = 1
        var best = buildAxisBands(curves, 1, horizontal)
        var bestMax = best.maxOfOrNull { it.size } ?: 0
        for (n in 2..MAX_BANDS) {
            val lists = buildAxisBands(curves, n, horizontal)
            val maxN = lists.maxOfOrNull { it.size } ?: 0
            if (maxN < bestMax) {
                bestMax = maxN
                bestCount = n
                best = lists
                if (bestMax == 0) {
                    break
                }
            }
        }
        return AxisBands(bestCount, best, bestMax)
    }

    fun pack(glyphKey: Int, advanceEm: Float, quads: List<EmQuad>): GlyphData {
        if (quads.isEmpty()) {
            return GlyphData(glyphKey, advanceEm, GlyphLocalTransform(0f, 0f, 0f, 0f), null)
        }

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
        if (!minX.isFinite() || !minY.isFinite() || !maxX.isFinite() || !maxY.isFinite()) {
            return GlyphData(glyphKey, advanceEm, GlyphLocalTransform(0f, 0f, 0f, 0f), null)
        }

        val originX = minX - KH_EM
        val originY = minY - KH_EM
        val sizeX = max(maxX + KH_EM - originX, MIN_EXTENT)
        val sizeY = max(maxY + KH_EM - originY, MIN_EXTENT)
        val invX = 1f / sizeX
        val invY = 1f / sizeY

        val normalized = ArrayList<NormCurve>(quads.size)
        for (q in quads) {
            normalized.add(
                NormCurve(
                    (q.x0 - originX) * invX,
                    (q.y0 - originY) * invY,
                    (q.cx - originX) * invX,
                    (q.cy - originY) * invY,
                    (q.x1 - originX) * invX,
                    (q.y1 - originY) * invY
                )
            )
        }
        if (normalized.isEmpty()) {
            return GlyphData(glyphKey, advanceEm, GlyphLocalTransform(originX, originY, sizeX, sizeY), null)
        }

        val count = normalized.size
        val offsets = IntArray(count)
        val curveTexels = ArrayList<Float>(count * 8)
        fun ensureTexel(index: Int) {
            while (curveTexels.size <= index * 4 + 3) {
                curveTexels.add(0f)
                curveTexels.add(0f)
                curveTexels.add(0f)
                curveTexels.add(0f)
            }
        }

        var cursor = 0
        var prevLoc = -1
        var prevEndX = 0f
        var prevEndY = 0f
        var hasPrev = false
        for (i in 0 until count) {
            val curve = normalized[i]
            val continuous = hasPrev &&
                abs(curve.x0 - prevEndX) <= CONTINUITY_EPS &&
                abs(curve.y0 - prevEndY) <= CONTINUITY_EPS
            val loc = if (continuous) prevLoc + 1 else cursor
            ensureTexel(loc + 1)
            val base = loc * 4
            curveTexels[base] = curve.x0
            curveTexels[base + 1] = curve.y0
            curveTexels[base + 2] = curve.cx
            curveTexels[base + 3] = curve.cy
            val nextBase = (loc + 1) * 4
            curveTexels[nextBase] = curve.x1
            curveTexels[nextBase + 1] = curve.y1
            curveTexels[nextBase + 2] = 0f
            curveTexels[nextBase + 3] = 0f
            offsets[i] = loc
            prevLoc = loc
            prevEndX = curve.x1
            prevEndY = curve.y1
            hasPrev = true
            cursor = max(cursor, loc + 2)
        }

        val horizontal = chooseBands(normalized, horizontal = true)
        val vertical = chooseBands(normalized, horizontal = false)
        val maxList = max(horizontal.maxList, vertical.maxList)
        if (maxList > MAX_ITEMS) {
            return GlyphData(
                glyphKey, advanceEm,
                GlyphLocalTransform(originX, originY, sizeX, sizeY),
                null,
                "单 band 曲线数 $maxList 超过上限 $MAX_ITEMS"
            )
        }

        val bandCountX = vertical.count
        val bandCountY = horizontal.count
        val totalBands = bandCountX + bandCountY
        val bandMeta = FloatArray(totalBands * 2)
        val entries = ArrayList<Float>()
        val shared = HashMap<List<Int>, EntryList>()
        var entryTexels = 0

        fun store(indices: IntArray): EntryList {
            if (indices.isEmpty()) {
                return EntryList(0, 0)
            }
            val values = List(indices.size) { offsets[indices[it]] }
            shared[values]?.let { return it }
            val start = entryTexels
            val texels = (values.size + 3) / 4
            for (i in 0 until texels * 4) {
                entries.add(if (i < values.size) values[i].toFloat() else 0f)
            }
            entryTexels += texels
            val stored = EntryList(start, values.size)
            shared[values] = stored
            return stored
        }

        // meta 顺序与着色器一致：先水平（按 y）band，再垂直（按 x）band
        for (b in 0 until bandCountY) {
            val stored = store(horizontal.lists[b])
            bandMeta[b * 2] = stored.startTexel.toFloat()
            bandMeta[b * 2 + 1] = stored.count.toFloat()
        }
        for (b in 0 until bandCountX) {
            val stored = store(vertical.lists[b])
            val index = bandCountY + b
            bandMeta[index * 2] = stored.startTexel.toFloat()
            bandMeta[index * 2 + 1] = stored.count.toFloat()
        }

        val packed = PackedGlyph(
            curves = curveTexels.toFloatArray(),
            curveTexels = cursor,
            bandCountX = bandCountX,
            bandCountY = bandCountY,
            bandMeta = bandMeta,
            bandEntries = entries.toFloatArray(),
            bandEntryTexelCount = entryTexels,
            localMinX = 0f,
            localMinY = 0f,
            localMaxX = 1f,
            localMaxY = 1f
        )
        return GlyphData(
            glyphKey = glyphKey,
            advance = advanceEm,
            local = GlyphLocalTransform(originX, originY, sizeX, sizeY),
            packed = packed
        )
    }

    /** 缺字占位“口”字形（外框与内孔绕向相反，非零环绕形成空心方框），固定 glyphKey=-1。 */
    fun buildFallback(): GlyphData {
        val quads = ArrayList<EmQuad>(8)
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) {
            quads.add(EmQuad(x0, y0, (x0 + x1) * 0.5f, (y0 + y1) * 0.5f, x1, y1))
        }
        fun rect(left: Float, bottom: Float, right: Float, top: Float, clockwise: Boolean) {
            if (clockwise) {
                line(left, bottom, left, top)
                line(left, top, right, top)
                line(right, top, right, bottom)
                line(right, bottom, left, bottom)
            } else {
                line(left, bottom, right, bottom)
                line(right, bottom, right, top)
                line(right, top, left, top)
                line(left, top, left, bottom)
            }
        }
        rect(0.08f, -0.04f, 0.56f, 0.66f, true)
        rect(0.14f, 0.02f, 0.50f, 0.60f, false)
        return pack(-1, 0f, quads)
    }
}
