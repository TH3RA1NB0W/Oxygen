package org.oxygen.graphics.text.slug

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.ARBTextureFloat
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.oxygen.graphics.text.core.PackedGlyph
import java.nio.FloatBuffer

/**
 * 曲线/band 两条数据纹理（宽固定 4096 texel，RGBA16F 曲线 / RGBA32F band，GL_NEAREST + CLAMP_TO_EDGE）。
 *
 * 只做 CPU 累积，GL 上传由渲染线程按 16ms 时间窗预算增量执行（每窗最多 4 行曲线 + 4 行 band，
 * 避免大量新字形在同一帧集中上传造成卡顿）；字形只有在自身数据全部上传完成后才算就绪可绘制。
 * 追加可能落在已上传的半满行内，因此按“已上传 texel 前缀”而非行数判断脏数据与就绪状态。
 * 纹理首次创建/扩容时（容量翻倍，极少发生）会全量上传当前脏行，不受预算限制。
 * 纹理绑定与状态快照由 SlugRenderer / SlugCacheAtlas 负责（调用前需设置好活动纹理单元）。
 */
class SlugTextures {

    companion object {
        const val DATA_WIDTH = 4096
        const val FLOATS_PER_TEXEL = 4
        const val MAX_ROWS = 256
        private const val INITIAL_ROWS = 64
        private const val UPLOAD_WINDOW_NANOS = 16_000_000L
        private const val MAX_CURVE_ROWS_PER_WINDOW = 4
        private const val MAX_BAND_ROWS_PER_WINDOW = 4

        private fun ceilDiv(value: Int, divisor: Int): Int = (value + divisor - 1) / divisor
    }

    /** CPU 侧数据容量（按行，2 的幂增长）。 */
    private var curveData = FloatArray(DATA_WIDTH * FLOATS_PER_TEXEL * INITIAL_ROWS)
    private var bandData = FloatArray(DATA_WIDTH * FLOATS_PER_TEXEL * INITIAL_ROWS)
    private var curveCapacityRows = INITIAL_ROWS
    private var bandCapacityRows = INITIAL_ROWS
    private var curveTexels = 0
    private var bandTexels = 0

    /** GPU 纹理（创建后高度 = 对应容量行数；未创建时为 0 / -1）。 */
    var curveTexId = -1
        private set
    var bandTexId = -1
        private set
    var curveTexHeight = 0
        private set
    var bandTexHeight = 0
        private set

    /** 已上传到 GPU 的 texel 前缀长度（含半满行内已覆盖的部分）。 */
    private var curveUploadedTexels = 0
    private var bandUploadedTexels = 0

    /** 上传预算窗口状态。 */
    private var windowStartNanos = 0L
    private var curveRowsThisWindow = 0
    private var bandRowsThisWindow = 0

    /** 所有已注册字形数据均已上传（且纹理尺寸与容量一致）时的快速路径标记。 */
    private var allUploaded = true

    /** 字形就绪判定：header 对应的 band/curve 数据全部上传后才可绘制。 */
    private class GlyphRecord(val header: Int, val bandEndTexel: Int, val curveEndTexel: Int)

    private val records = ArrayList<GlyphRecord>()
    private val recordByHeader = HashMap<Int, GlyphRecord>()

    /** 数据纹理统计（曲线 RGBA16F = 8B/texel，band RGBA32F = 16B/texel，合计上限 24MiB）。 */
    var registeredGlyphs = 0
        private set
    var exhausted = 0
        private set
    private var exhaustedLogged = false

    val usedBytes: Long
        get() = curveTexels.toLong() * 8L + bandTexels.toLong() * 16L

    val capacityBytes: Long
        get() = DATA_WIDTH.toLong() * MAX_ROWS * (8L + 16L)

    fun statsLine(): String =
        "glyphs=$registeredGlyphs curveTexels=$curveTexels bandTexels=$bandTexels " +
            "used=${usedBytes / 1024}KiB cap=${capacityBytes / (1024 * 1024)}MiB exhausted=$exhausted " +
            "curveRows=${curveTexHeight}/${MAX_ROWS} bandRows=${bandTexHeight}/${MAX_ROWS} " +
            "uploadedRows=${ceilDiv(curveUploadedTexels, DATA_WIDTH)}/${ceilDiv(curveTexels, DATA_WIDTH)}+" +
            "${ceilDiv(bandUploadedTexels, DATA_WIDTH)}/${ceilDiv(bandTexels, DATA_WIDTH)}"

    /** 追加字形数据（仅 CPU），返回 band header 的 texel 索引；容量耗尽返回 -1。 */
    fun register(packed: PackedGlyph): Int {
        val totalBands = packed.bandCountX + packed.bandCountY
        val needBandTexels = 1 + totalBands + packed.bandEntryTexelCount
        val needCurveTexels = packed.curveTexels
        if (!ensureBandCapacity(bandTexels + needBandTexels) ||
            !ensureCurveCapacity(curveTexels + needCurveTexels)
        ) {
            exhausted++
            if (!exhaustedLogged) {
                exhaustedLogged = true
                System.err.println(
                    "[OxygenFont] SLUG 数据纹理容量耗尽（${capacityBytes / (1024 * 1024)}MiB），超限字形显示占位：" +
                        statsLine()
                )
            }
            return -1
        }

        val headerIndex = bandTexels
        var cursor = headerIndex * FLOATS_PER_TEXEL
        bandData[cursor] = packed.bandCountX.toFloat()
        bandData[cursor + 1] = packed.bandCountY.toFloat()
        bandData[cursor + 2] = curveTexels.toFloat()
        bandData[cursor + 3] = 0f
        val metaBase = headerIndex + 1
        for (i in 0 until totalBands) {
            val base = (metaBase + i) * FLOATS_PER_TEXEL
            bandData[base] = packed.bandMeta[i * 2]
            bandData[base + 1] = packed.bandMeta[i * 2 + 1]
            bandData[base + 2] = 0f
            bandData[base + 3] = 0f
        }
        val listBase = metaBase + totalBands
        System.arraycopy(
            packed.bandEntries, 0, bandData, listBase * FLOATS_PER_TEXEL,
            packed.bandEntryTexelCount * FLOATS_PER_TEXEL
        )
        bandTexels = listBase + packed.bandEntryTexelCount

        System.arraycopy(packed.curves, 0, curveData, curveTexels * FLOATS_PER_TEXEL, packed.curveTexels * FLOATS_PER_TEXEL)
        curveTexels += needCurveTexels
        registeredGlyphs++

        val record = GlyphRecord(headerIndex, bandEndTexel = bandTexels, curveEndTexel = curveTexels)
        records.add(record)
        recordByHeader[headerIndex] = record
        allUploaded = false
        return headerIndex
    }

    private fun ensureCurveCapacity(needTexels: Int): Boolean {
        var rows = curveCapacityRows
        while (needTexels > DATA_WIDTH * rows) {
            rows *= 2
            if (rows > MAX_ROWS) {
                return false
            }
        }
        if (rows != curveCapacityRows) {
            val next = FloatArray(DATA_WIDTH * FLOATS_PER_TEXEL * rows)
            System.arraycopy(curveData, 0, next, 0, curveTexels * FLOATS_PER_TEXEL)
            curveData = next
            curveCapacityRows = rows
        }
        return true
    }

    private fun ensureBandCapacity(needTexels: Int): Boolean {
        var rows = bandCapacityRows
        while (needTexels > DATA_WIDTH * rows) {
            rows *= 2
            if (rows > MAX_ROWS) {
                return false
            }
        }
        if (rows != bandCapacityRows) {
            val next = FloatArray(DATA_WIDTH * FLOATS_PER_TEXEL * rows)
            System.arraycopy(bandData, 0, next, 0, bandTexels * FLOATS_PER_TEXEL)
            bandData = next
            bandCapacityRows = rows
        }
        return true
    }

    private fun curveNeedsRecreate(): Boolean =
        curveTexels > 0 && (curveTexId < 0 || curveTexHeight != curveCapacityRows)

    private fun bandNeedsRecreate(): Boolean =
        bandTexels > 0 && (bandTexId < 0 || bandTexHeight != bandCapacityRows)

    private fun pendingWork(): Boolean =
        curveNeedsRecreate() || bandNeedsRecreate() ||
            curveUploadedTexels < curveTexels || bandUploadedTexels < bandTexels

    /** 是否还有未上传的数据（含需要重建纹理）。 */
    fun hasPendingUpload(): Boolean = !allUploaded && pendingWork()

    /** 所有已注册字形是否都已就绪（快速路径 true 时调用方无需逐字查询）。 */
    fun allUploaded(): Boolean = allUploaded

    /** 指定 header 的 band 与 curve 数据是否已完整上传，可安全绘制。 */
    fun isReady(header: Int): Boolean {
        if (allUploaded) {
            return true
        }
        val record = recordByHeader[header] ?: return false
        return curveUploadedTexels >= record.curveEndTexel && bandUploadedTexels >= record.bandEndTexel
    }

    /**
     * 当前时间窗是否值得执行一次 GL 上传（有 pending、预算未耗尽或需要重建纹理）。
     * 无 pending 时仅是一个布尔判断，不会触发任何 GL 状态查询。
     */
    fun wantUpload(now: Long): Boolean {
        if (!hasPendingUpload()) {
            return false
        }
        if (now - windowStartNanos >= UPLOAD_WINDOW_NANOS) {
            windowStartNanos = now
            curveRowsThisWindow = 0
            bandRowsThisWindow = 0
        }
        if (curveNeedsRecreate() || bandNeedsRecreate()) {
            return true
        }
        val curveLeft = curveUploadedTexels < curveTexels && curveRowsThisWindow < MAX_CURVE_ROWS_PER_WINDOW
        val bandLeft = bandUploadedTexels < bandTexels && bandRowsThisWindow < MAX_BAND_ROWS_PER_WINDOW
        return curveLeft || bandLeft
    }

    /** 在当前活动纹理单元上传曲线脏行（预算内）；纹理缺失或扩容时重建并全量上传。 */
    fun uploadCurves(now: Long) {
        if (curveTexels <= 0) {
            return
        }
        if (curveTexId < 0 || curveTexHeight != curveCapacityRows) {
            recreateCurveTexture()
            val rows = ceilDiv(curveTexels, DATA_WIDTH)
            uploadCurveRows(0, rows)
            curveUploadedTexels = curveTexels
            refreshAllUploaded()
            return
        }
        if (curveUploadedTexels >= curveTexels) {
            return
        }
        val budget = MAX_CURVE_ROWS_PER_WINDOW - curveRowsThisWindow
        if (budget <= 0) {
            return
        }
        val startRow = curveUploadedTexels / DATA_WIDTH
        val endRow = ceilDiv(curveTexels, DATA_WIDTH)
        val rows = minOf(budget, endRow - startRow)
        if (rows <= 0) {
            return
        }
        uploadCurveRows(startRow, rows)
        curveUploadedTexels = minOf(curveTexels, (startRow + rows) * DATA_WIDTH)
        curveRowsThisWindow += rows
        refreshAllUploaded()
    }

    /** 在当前活动纹理单元上传 band 脏行（预算内）；纹理缺失或扩容时重建并全量上传。 */
    fun uploadBands(now: Long) {
        if (bandTexels <= 0) {
            return
        }
        if (bandTexId < 0 || bandTexHeight != bandCapacityRows) {
            recreateBandTexture()
            val rows = ceilDiv(bandTexels, DATA_WIDTH)
            uploadBandRows(0, rows)
            bandUploadedTexels = bandTexels
            refreshAllUploaded()
            return
        }
        if (bandUploadedTexels >= bandTexels) {
            return
        }
        val budget = MAX_BAND_ROWS_PER_WINDOW - bandRowsThisWindow
        if (budget <= 0) {
            return
        }
        val startRow = bandUploadedTexels / DATA_WIDTH
        val endRow = ceilDiv(bandTexels, DATA_WIDTH)
        val rows = minOf(budget, endRow - startRow)
        if (rows <= 0) {
            return
        }
        uploadBandRows(startRow, rows)
        bandUploadedTexels = minOf(bandTexels, (startRow + rows) * DATA_WIDTH)
        bandRowsThisWindow += rows
        refreshAllUploaded()
    }

    private fun refreshAllUploaded() {
        allUploaded = !pendingWork()
    }

    /** 采样用：绑定已创建的曲线纹理（不触发上传）。 */
    fun bindCurves() {
        if (curveTexId > 0) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, curveTexId)
        }
    }

    /** 采样用：绑定已创建的 band 纹理（不触发上传）。 */
    fun bindBands() {
        if (bandTexId > 0) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, bandTexId)
        }
    }

    private fun recreateCurveTexture() {
        val old = curveTexId
        curveTexHeight = curveCapacityRows
        curveTexId = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, curveTexId)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexImage2D(
            GL11.GL_TEXTURE_2D, 0, ARBTextureFloat.GL_RGBA16F_ARB,
            DATA_WIDTH, curveTexHeight, 0, GL11.GL_RGBA, GL11.GL_FLOAT, null as FloatBuffer?
        )
        if (old > 0) {
            GL11.glDeleteTextures(old)
        }
        curveUploadedTexels = 0
    }

    private fun recreateBandTexture() {
        val old = bandTexId
        bandTexHeight = bandCapacityRows
        bandTexId = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, bandTexId)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexImage2D(
            GL11.GL_TEXTURE_2D, 0, ARBTextureFloat.GL_RGBA32F_ARB,
            DATA_WIDTH, bandTexHeight, 0, GL11.GL_RGBA, GL11.GL_FLOAT, null as FloatBuffer?
        )
        if (old > 0) {
            GL11.glDeleteTextures(old)
        }
        bandUploadedTexels = 0
    }

    private fun uploadCurveRows(startRow: Int, rows: Int) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, curveTexId)
        val floatOffset = startRow * DATA_WIDTH * FLOATS_PER_TEXEL
        val floatCount = rows * DATA_WIDTH * FLOATS_PER_TEXEL
        val buffer = BufferUtils.createFloatBuffer(floatCount)
        buffer.put(curveData, floatOffset, floatCount).flip()
        GL11.glTexSubImage2D(
            GL11.GL_TEXTURE_2D, 0, 0, startRow, DATA_WIDTH, rows,
            GL11.GL_RGBA, GL11.GL_FLOAT, buffer
        )
    }

    private fun uploadBandRows(startRow: Int, rows: Int) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, bandTexId)
        val floatOffset = startRow * DATA_WIDTH * FLOATS_PER_TEXEL
        val floatCount = rows * DATA_WIDTH * FLOATS_PER_TEXEL
        val buffer = BufferUtils.createFloatBuffer(floatCount)
        buffer.put(bandData, floatOffset, floatCount).flip()
        GL11.glTexSubImage2D(
            GL11.GL_TEXTURE_2D, 0, 0, startRow, DATA_WIDTH, rows,
            GL11.GL_RGBA, GL11.GL_FLOAT, buffer
        )
    }

    fun dispose() {
        if (curveTexId > 0) {
            GL11.glDeleteTextures(curveTexId)
        }
        if (bandTexId > 0) {
            GL11.glDeleteTextures(bandTexId)
        }
        // 完整重置 CPU 侧状态：否则 reload 后旧曲线/band 数据会被保留并再次追加（索引与纹理页重建后失效）
        curveTexId = -1
        bandTexId = -1
        curveTexHeight = 0
        bandTexHeight = 0
        curveUploadedTexels = 0
        bandUploadedTexels = 0
        curveData = FloatArray(DATA_WIDTH * FLOATS_PER_TEXEL * INITIAL_ROWS)
        bandData = FloatArray(DATA_WIDTH * FLOATS_PER_TEXEL * INITIAL_ROWS)
        curveCapacityRows = INITIAL_ROWS
        bandCapacityRows = INITIAL_ROWS
        curveTexels = 0
        bandTexels = 0
        records.clear()
        recordByHeader.clear()
        windowStartNanos = 0L
        curveRowsThisWindow = 0
        bandRowsThisWindow = 0
        allUploaded = true
        registeredGlyphs = 0
        exhausted = 0
        exhaustedLogged = false
    }
}
