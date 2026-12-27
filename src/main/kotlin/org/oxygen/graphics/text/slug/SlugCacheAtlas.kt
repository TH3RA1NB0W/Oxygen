package org.oxygen.graphics.text.slug

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.EXTFramebufferObject
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL20
import org.oxygen.graphics.shaders.GlShader
import org.oxygen.graphics.shaders.SlugRasterShader
import org.oxygen.graphics.text.core.GlyphLocalTransform
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 小字 16spp 覆盖率缓存图集（RGBA8，coverage 存 R 通道），FBO 离屏光栅。
 * 缓存 key = (band header, emPx*16 量化)；字形在槽内以“pen 原点对齐整数像素格”光栅化，
 * 绘制时对每个字形取整 pen/baseline 设备坐标提交整数像素对齐的 quad（与旧 Legacy 位图逐字取整 pen、行共享基线一致），
 * 因此无需亚像素相位维。只在渲染线程使用。
 *
 * 【当前停用】文本管线已切换为纯解析模式（SlugTextPainter 全亚像素提交，
 * 与 SLUG 分辨率无关渲染理念对齐），不再调用 slotFor。本类保留休眠以备恢复，
 * 但恢复前必须先给缓存 key 增加亚像素相位维（如 pen 相位 1/4px 量化），
 * 否则浮点 pen 位置的字形会采样到错误相位的 coverage。
 */
class SlugCacheAtlas {

    companion object {
        const val SIZE = 2048
        private const val SIZE_F = SIZE.toFloat()
        private const val FRAME_WINDOW_NANOS = 16_000_000L
        private const val MAX_RASTERS_PER_WINDOW = 8
        private const val MAX_RASTER_NANOS_PER_WINDOW = 1_500_000L
        private const val MAX_PENDING = 512
    }

    class Slot(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        /** pen 原点在槽内的整数单元格坐标（水平自槽左边界、垂直自槽底边向上）。 */
        val penCellX: Int,
        val penCellY: Int
    ) {
        val u0: Float get() = x / SIZE_F
        val v0: Float get() = y / SIZE_F
        val u1: Float get() = (x + w) / SIZE_F
        val v1: Float get() = (y + h) / SIZE_F
    }

    /** 字形在槽内的布局：bbox 以 pen 原点为锚取整到整数像素格，槽四周各留 1px 以上余量。 */
    private class Layout(
        val wDev: Float,
        val hDev: Float,
        val bboxCellX: Float,
        val bboxCellY: Float,
        val w: Int,
        val h: Int,
        val penCellX: Int,
        val penCellY: Int
    )

    private fun layoutFor(emPx: Float, local: GlyphLocalTransform): Layout? {
        val sizeKey = (emPx * 16f).roundToInt()
        if (sizeKey <= 0) {
            return null
        }
        val quantEm = sizeKey / 16f
        val wDev = local.sizeX * quantEm
        val hDev = local.sizeY * quantEm
        if (wDev <= 0.01f || hDev <= 0.01f) {
            return null
        }
        val originPxX = local.originX * quantEm
        val originPxY = local.originY * quantEm
        val penCellX = ceil(-originPxX).toInt() + 1
        val penCellY = ceil(-originPxY).toInt() + 1
        val w = ceil(wDev).toInt() + 2
        val h = ceil(hDev).toInt() + 2
        if (w + 1 > SIZE || h + 1 > SIZE) {
            return null
        }
        return Layout(
            wDev = wDev,
            hDev = hDev,
            bboxCellX = penCellX + originPxX,
            bboxCellY = penCellY + originPxY,
            w = w,
            h = h,
            penCellX = penCellX,
            penCellY = penCellY
        )
    }

    var available = false
        private set
    var textureId = -1
        private set

    /** 缓存光栅 program + 图集 FBO 初始化耗时（ms），首次 ensureInit 记录（A2 指标）。 */
    var initMillis = 0.0
        private set

    private var initAttempted = false
    private var fboId = -1
    private var shader: GlShader? = null

    private val slots = HashMap<Long, Slot>()
    private var shelfCursorX = 1
    private var shelfY = 1
    private var shelfHeight = 0
    var generation = 0
        private set

    // 缓存统计（§14.4/P1 验收）：命中、未命中、光栅化次数、淘汰槽位数、满表重建次数。
    var hits = 0L
        private set
    var misses = 0L
        private set
    var rasterizations = 0L
        private set
    var rasterFailures = 0L
        private set
    var evictions = 0L
        private set
    var rebuilds = 0L
        private set
    var deferred = 0L
        private set

    class Stats(
        val hits: Long,
        val misses: Long,
        val rasterizations: Long,
        val rasterFailures: Long,
        val evictions: Long,
        val rebuilds: Long,
        val deferred: Long,
        val generation: Int,
        val usedSlots: Int
    ) {
        val hitRate: Double
            get() {
                val total = hits + misses
                return if (total <= 0L) 0.0 else hits.toDouble() / total.toDouble()
            }

        override fun toString(): String =
            "hits=$hits misses=$misses hitRate=${"%.2f".format(hitRate * 100)}% " +
                "raster=$rasterizations fail=$rasterFailures deferred=$deferred " +
                "evictions=$evictions rebuilds=$rebuilds generation=$generation slots=$usedSlots"
    }

    fun stats(): Stats = Stats(hits, misses, rasterizations, rasterFailures, evictions, rebuilds, deferred, generation, slots.size)

    // 每帧（16ms 时间窗）新光栅化预算：超出部分本帧回落解析模式并延迟到后续时间窗。
    private class Pending(val header: Int, val layout: Layout)

    private val pending = LinkedHashMap<Long, Pending>()
    private var windowStartNanos = 0L
    private var windowRasters = 0
    private var windowRasterNanos = 0L

    private fun beginWindowIfNeeded(now: Long) {
        if (windowStartNanos == 0L || now - windowStartNanos >= FRAME_WINDOW_NANOS) {
            windowStartNanos = now
            windowRasters = 0
            windowRasterNanos = 0L
            drainPending()
        }
    }

    private fun hasBudget(): Boolean =
        windowRasters < MAX_RASTERS_PER_WINDOW && windowRasterNanos < MAX_RASTER_NANOS_PER_WINDOW

    private fun drainPending() {
        if (pending.isEmpty()) {
            return
        }
        val iterator = pending.entries.iterator()
        while (iterator.hasNext() && hasBudget()) {
            val entry = iterator.next()
            val request = entry.value
            iterator.remove()
            if (rasterizeEntry(entry.key, request)) {
                continue
            }
        }
    }

    /** 为一次请求分配槽位并同步光栅化；预算内调用。 */
    private fun rasterizeEntry(key: Long, request: Pending): Boolean {
        val layout = request.layout
        var slot = allocate(layout)
        if (slot == null) {
            clearAtlas(countEviction = true)
            slot = allocate(layout) ?: return false
        }
        val start = System.nanoTime()
        val ok = rasterize(request.header, slot, layout)
        windowRasterNanos += System.nanoTime() - start
        windowRasters++
        if (!ok) {
            rasterFailures++
            return false
        }
        rasterizations++
        slots[key] = slot
        return true
    }

    fun ensureInit(): Boolean {
        if (initAttempted) {
            return available
        }
        initAttempted = true
        val initStart = System.nanoTime()
        try {
            return initInternal()
        } finally {
            initMillis = (System.nanoTime() - initStart) / 1_000_000.0
        }
    }

    private fun initInternal(): Boolean {
        val caps = SlugCaps.query()
        if (caps == null || !caps.framebuffer) {
            System.err.println("[OxygenFont] 缺少 FBO，小字缓存图集禁用")
            return false
        }
        val loaded = SlugRasterShader.get()
        if (loaded == null) {
            System.err.println("[OxygenFont] cache raster shader 不可用")
            return false
        }
        shader = loaded

        val prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        GL13.glActiveTexture(GL13.GL_TEXTURE0)
        val prevTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        val prevFbo = GL11.glGetInteger(EXTFramebufferObject.GL_FRAMEBUFFER_BINDING_EXT)
        textureId = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexImage2D(
            GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, SIZE, SIZE, 0,
            GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null as java.nio.ByteBuffer?
        )
        fboId = EXTFramebufferObject.glGenFramebuffersEXT()
        EXTFramebufferObject.glBindFramebufferEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT, fboId)
        EXTFramebufferObject.glFramebufferTexture2DEXT(
            EXTFramebufferObject.GL_FRAMEBUFFER_EXT,
            EXTFramebufferObject.GL_COLOR_ATTACHMENT0_EXT,
            GL11.GL_TEXTURE_2D, textureId, 0
        )
        val status = EXTFramebufferObject.glCheckFramebufferStatusEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT)
        EXTFramebufferObject.glBindFramebufferEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT, prevFbo)
        GL13.glActiveTexture(GL13.GL_TEXTURE0)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex0)
        GL13.glActiveTexture(prevActive)
        if (status != EXTFramebufferObject.GL_FRAMEBUFFER_COMPLETE_EXT) {
            System.err.println("[OxygenFont] cache FBO incomplete: $status")
            return false
        }
        clearAtlas()
        available = true
        return true
    }

    /**
     * 缓存槽查询：命中直接返回；未命中在每帧光栅预算内分配并光栅化，
     * 预算耗尽则记入延迟队列并返回 null（调用方本帧回落解析模式，后续时间窗再光栅）。
     */
    fun slotFor(header: Int, emPx: Float, local: GlyphLocalTransform): Slot? {
        if (!ensureInit()) {
            return null
        }
        val sizeKey = (emPx * 16f).roundToInt()
        if (sizeKey <= 0) {
            return null
        }
        val key = (header.toLong() shl 32) or (sizeKey.toLong() and 0xffffffffL)
        slots[key]?.let {
            hits++
            return it
        }
        val layout = layoutFor(emPx, local) ?: return null
        misses++
        val now = System.nanoTime()
        beginWindowIfNeeded(now)
        slots[key]?.let {
            hits++
            return it
        }
        if (pending.containsKey(key)) {
            // 已排队：本帧继续用解析模式，避免重复入队
            return null
        }
        if (hasBudget()) {
            val request = Pending(header, layout)
            if (rasterizeEntry(key, request)) {
                return slots[key]
            }
            return null
        }
        deferred++
        if (pending.size >= MAX_PENDING) {
            // 队列满：丢弃最老的请求，防止长时间未消费的无限增长
            val oldest = pending.keys.iterator()
            if (oldest.hasNext()) {
                oldest.next()
                oldest.remove()
            }
        }
        pending[key] = Pending(header, layout)
        return null
    }

    private fun allocate(layout: Layout): Slot? {
        val w = layout.w
        val h = layout.h
        if (shelfHeight == 0) {
            shelfY = 1
            shelfHeight = h
            shelfCursorX = 1
        } else if (h > shelfHeight) {
            shelfY += shelfHeight
            shelfHeight = h
            shelfCursorX = 1
        } else if (shelfCursorX + w > SIZE) {
            shelfY += shelfHeight
            shelfCursorX = 1
        }
        if (shelfY + h > SIZE) {
            return null
        }
        val slot = Slot(shelfCursorX, shelfY, w, h, layout.penCellX, layout.penCellY)
        shelfCursorX += w
        return slot
    }

    private fun clearAtlas(countEviction: Boolean = false) {
        if (countEviction) {
            evictions += slots.size
            rebuilds++
        }
        slots.clear()
        shelfCursorX = 1
        shelfY = 1
        shelfHeight = 0
        generation++
        val prevFbo = GL11.glGetInteger(EXTFramebufferObject.GL_FRAMEBUFFER_BINDING_EXT)
        val prevScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)
        val clearBuf = BufferUtils.createFloatBuffer(16)
        GL11.glGetFloat(GL11.GL_COLOR_CLEAR_VALUE, clearBuf)
        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            EXTFramebufferObject.glBindFramebufferEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT, fboId)
            GL11.glClearColor(0f, 0f, 0f, 0f)
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT)
        } finally {
            EXTFramebufferObject.glBindFramebufferEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT, prevFbo)
            GL11.glClearColor(clearBuf.get(0), clearBuf.get(1), clearBuf.get(2), clearBuf.get(3))
            if (prevScissor) {
                GL11.glEnable(GL11.GL_SCISSOR_TEST)
            }
        }
        if (countEviction) {
            System.err.println("[OxygenFont] cache atlas 满，整表重建 #$rebuilds（${stats()}）")
        }
    }

    private fun rasterize(header: Int, slot: Slot, layout: Layout): Boolean {
        val prevFbo = GL11.glGetInteger(EXTFramebufferObject.GL_FRAMEBUFFER_BINDING_EXT)
        val prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
        val prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        val viewportBuf = BufferUtils.createIntBuffer(16)
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewportBuf)
        val prevViewport = IntArray(4)
        viewportBuf.get(prevViewport)
        val prevDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
        val prevScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)
        val prevBlend = GL11.glIsEnabled(GL11.GL_BLEND)
        val attribState = BufferUtils.createIntBuffer(4)
        val prevEnabled = IntArray(2)
        for (i in 0 until 2) {
            attribState.clear()
            GL20.glGetVertexAttrib(i, GL20.GL_VERTEX_ATTRIB_ARRAY_ENABLED, attribState)
            prevEnabled[i] = attribState.get(0)
        }
        GL13.glActiveTexture(GL13.GL_TEXTURE0)
        val prevTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        GL13.glActiveTexture(GL13.GL_TEXTURE1)
        val prevTex1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)

        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            GL11.glDisable(GL11.GL_DEPTH_TEST)
            GL11.glDisable(GL11.GL_BLEND)
            GL20.glDisableVertexAttribArray(0)
            GL20.glDisableVertexAttribArray(1)

            EXTFramebufferObject.glBindFramebufferEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT, fboId)
            GL11.glViewport(0, 0, SIZE, SIZE)
            val sh = shader ?: return false
            sh.use()
            val textures = SlugRenderer.textures
            if (textures.curveTexHeight <= 0 || textures.bandTexHeight <= 0) {
                return false
            }

            GL13.glActiveTexture(GL13.GL_TEXTURE1)
            textures.bindBands()
            sh.uniform1i("uBands", 1)
            sh.uniform2f("uBandTexSize", SlugTextures.DATA_WIDTH.toFloat(), textures.bandTexHeight.toFloat())
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            textures.bindCurves()
            sh.uniform1i("uCurves", 0)
            sh.uniform2f("uCurveTexSize", SlugTextures.DATA_WIDTH.toFloat(), textures.curveTexHeight.toFloat())

            sh.uniform1f("uHeader", header.toFloat())
            sh.uniform2f("uLocalScale", layout.wDev, layout.hDev)
            sh.uniform2f("uBboxCell", layout.bboxCellX, layout.bboxCellY)
            sh.uniform2f("uSlot", slot.x.toFloat(), slot.y.toFloat())
            sh.uniform2f("uAtlasSize", SIZE_F, SIZE_F)

            val x0 = slot.x.toFloat()
            val y0 = slot.y.toFloat()
            val x1 = (slot.x + slot.w).toFloat()
            val y1 = (slot.y + slot.h).toFloat()
            GL11.glBegin(GL11.GL_QUADS)
            GL20.glVertexAttrib2f(0, x0, y0)
            GL20.glVertexAttrib2f(0, x1, y0)
            GL20.glVertexAttrib2f(0, x1, y1)
            GL20.glVertexAttrib2f(0, x0, y1)
            GL11.glEnd()
            return true
        } catch (t: Throwable) {
            System.err.println("[OxygenFont] cache raster 失败: " + t.message)
            return false
        } finally {
            for (i in 0 until 2) {
                if (prevEnabled[i] != 0) {
                    GL20.glEnableVertexAttribArray(i)
                } else {
                    GL20.glDisableVertexAttribArray(i)
                }
            }
            EXTFramebufferObject.glBindFramebufferEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT, prevFbo)
            GL11.glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3])
            GL20.glUseProgram(prevProgram)
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex0)
            GL13.glActiveTexture(GL13.GL_TEXTURE1)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex1)
            GL13.glActiveTexture(prevActive)
            if (prevDepth) GL11.glEnable(GL11.GL_DEPTH_TEST)
            if (prevScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST)
            if (prevBlend) GL11.glEnable(GL11.GL_BLEND)
        }
    }

    fun dispose() {
        if (fboId > 0) {
            EXTFramebufferObject.glDeleteFramebuffersEXT(fboId)
            fboId = -1
        }
        if (textureId > 0) {
            GL11.glDeleteTextures(textureId)
            textureId = -1
        }
        if (shader != null) {
            SlugRasterShader.release()
            shader = null
        }
        slots.clear()
        pending.clear()
        hits = 0
        misses = 0
        rasterizations = 0
        rasterFailures = 0
        evictions = 0
        rebuilds = 0
        deferred = 0
        windowStartNanos = 0L
        windowRasters = 0
        windowRasterNanos = 0L
        initAttempted = false
        available = false
    }
}
