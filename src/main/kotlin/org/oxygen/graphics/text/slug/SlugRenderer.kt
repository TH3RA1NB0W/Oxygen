package org.oxygen.graphics.text.slug

import net.minecraft.client.renderer.GlStateManager
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.oxygen.graphics.shaders.GlShader
import org.oxygen.graphics.shaders.SlugTextShader
import org.oxygen.graphics.text.core.PackedGlyph
import java.util.concurrent.ConcurrentHashMap

/**
 * 解析模式 SLUG 渲染器：独立 program + 流式 VBO + 状态快照/恢复。
 * 只在渲染线程使用。
 */
object SlugRenderer {

    private const val FLOATS_PER_VERTEX = 14
    private const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4

    private var initAttempted = false
    private var shader: GlShader? = null
    private var vboId = 0
    private var pendingReset = false
    /** 跨 OFontRenderer（同一共享 face）去重：key = (faceId << 32) | glyphKey -> band header 索引。 */
    private val headerRegistry = ConcurrentHashMap<Long, Int>()
    // 每 drawString 复用的临时缓冲，避免每行/每帧分配 direct buffer
    private val attribQueryBuf = BufferUtils.createIntBuffer(4)
    private val matrixQueryBuf = BufferUtils.createFloatBuffer(16)
    private val viewportQueryBuf = BufferUtils.createIntBuffer(16)
    private val modelScratch = FloatArray(16)
    private val projectionScratch = FloatArray(16)
    private var mvpUploadBuf = BufferUtils.createFloatBuffer(16)
    private var vertexUploadBuf = BufferUtils.createFloatBuffer(2048)


    var isAvailable = false
        private set

    /** 解析 program 编译/链接耗时（ms），首次初始化时记录（A2 指标）。 */
    var initMillis = 0.0
        private set

    val textures = SlugTextures()
    val cache = SlugCacheAtlas()

    class SlugView(
        val mvp: FloatArray,
        val pxPerGuiX: Float,
        val pxPerGuiY: Float,
        val cacheSafe: Boolean,
        val screenW: Float,
        val screenH: Float
    )

    /** 数据纹理是否有待上传内容且当前时间窗仍有预算；有则执行一次带状态保存/恢复的 GL 上传。 */
    fun pumpUploads() {
        val now = System.nanoTime()
        if (!textures.wantUpload(now)) {
            return
        }
        val prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        GL13.glActiveTexture(GL13.GL_TEXTURE0)
        val prevTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        GL13.glActiveTexture(GL13.GL_TEXTURE1)
        val prevTex1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            textures.uploadCurves(now)
            GL13.glActiveTexture(GL13.GL_TEXTURE1)
            textures.uploadBands(now)
        } catch (t: Throwable) {
            System.err.println("[OxygenFont] 数据纹理上传失败: " + t.message)
        } finally {
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex0)
            GL13.glActiveTexture(GL13.GL_TEXTURE1)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex1)
            GL13.glActiveTexture(prevActive)
        }
    }

    /** 字形数据是否已完整上传（未就绪时本帧跳过绘制，下一帧上传完成后显示）。 */
    fun isGlyphReady(header: Int): Boolean = textures.isReady(header)

    fun available(): Boolean {
        if (!initAttempted) {
            initAttempted = true
            init()
        }
        return isAvailable
    }

    fun requestReset() {
        pendingReset = true
    }

    private fun consumeReset() {
        if (!pendingReset) {
            return
        }
        pendingReset = false
        headerRegistry.clear()
        if (isAvailable) {
            textures.dispose()
            cache.dispose()
        }
        GlyphRasterAtlas.dispose()
    }

    fun statsLine(): String =
        "slugInit=${"%.2f".format(initMillis)}ms rasterInit=${"%.2f".format(cache.initMillis)}ms | " +
            textures.statsLine() + " | " + cache.stats()

    private fun init() {
        val initStart = System.nanoTime()
        fun finish(msg: String? = null) {
            initMillis = (System.nanoTime() - initStart) / 1_000_000.0
            if (msg != null) System.err.println(msg)
        }
        val caps = SlugCaps.query()
        if (caps == null || !caps.floatTextures) {
            isAvailable = false
            finish("[OxygenFont] 缺少 ARB_texture_float，SLUG 渲染后端不可用，文本将不显示")
            return
        }
        val loaded = SlugTextShader.get()
        if (loaded == null) {
            isAvailable = false
            finish("[OxygenFont] SLUG shader 不可用")
            return
        }
        shader = loaded
        vboId = GL15.glGenBuffers()
        isAvailable = true
        finish()
    }

    /** 登记字形数据纹理（按共享 face 去重），返回 band header 索引；不可用或容量满返回 -1。 */
    fun registerGlyph(faceId: Int, glyphKey: Int, packed: PackedGlyph): Int {
        if (!available()) {
            return -1
        }
        consumeReset()
        val key = (faceId.toLong() shl 32) or (glyphKey.toLong() and 0xffffffffL)
        headerRegistry[key]?.let { return it }
        val header = textures.register(packed)
        if (header >= 0) {
            headerRegistry[key] = header
        }
        return header
    }

    // ---- text-run batching ----
    // Renderer2D brackets every contiguous run of Text commands with [beginBatch]/[endBatch] so all
    // glyphs of the run (any font / size / colour) upload and draw in one drawBatch instead of one
    // per string. Render thread only; a glowing draw has its own uniform so it splits the run.

    private var batching = false
    private var batchView: SlugView? = null
    private var batchGlowPx = 0f
    private var batchVertexCount = 0
    private var batchData = FloatArray(0)

    fun isBatching(): Boolean = batching

    fun beginBatch() {
        batching = true
        batchGlowPx = 0f
        batchVertexCount = 0
        batchView = null
    }

    /** Drops any accumulated batch (used when an exception aborts a text run). */
    fun cancelBatch() {
        batching = false
        batchVertexCount = 0
        batchView = null
    }

    /**
     * Submits one glyph batch (vertices of 14 floats). Outside a batch this forwards straight to
     * [drawBatch]; inside a batch the vertices are appended to the shared run buffer and uploaded
     * once by [endBatch]. [view] may be null while batching because the run captured its own view.
     */
    fun submit(vertices: FloatArray, vertexCount: Int, view: SlugView?, glowRadiusLogical: Float) {
        if (vertexCount <= 0) return
        if (!batching) {
            val v = view ?: return
            drawBatch(vertices, vertexCount, v, glowLogicalToDevice(glowRadiusLogical, v))
            return
        }
        val bv = batchView ?: captureView().also { batchView = it }
        val glowPx = glowLogicalToDevice(glowRadiusLogical, bv)
        if (batchVertexCount > 0 && glowPx != batchGlowPx) {
            flushTextBatch()
        }
        batchGlowPx = glowPx
        val need = (batchVertexCount + vertexCount) * FLOATS_PER_VERTEX
        if (batchData.size < need) {
            batchData = batchData.copyOf(maxOf(need, maxOf(batchData.size * 2, 1024 * FLOATS_PER_VERTEX)))
        }
        System.arraycopy(vertices, 0, batchData, batchVertexCount * FLOATS_PER_VERTEX, vertexCount * FLOATS_PER_VERTEX)
        batchVertexCount += vertexCount
    }

    /** Flushes pending run glyphs to the screen; also brackets immediate decoration draws. */
    fun flushTextBatch() {
        if (batchVertexCount <= 0) return
        val count = batchVertexCount
        val v = batchView
        batchVertexCount = 0
        if (v != null) {
            drawBatch(batchData, count, v, batchGlowPx)
        }
    }

    fun endBatch() {
        if (!batching) return
        flushTextBatch()
        batching = false
        batchView = null
    }

    private fun glowLogicalToDevice(glowRadiusLogical: Float, view: SlugView): Float =
        if (glowRadiusLogical > 0f) glowRadiusLogical * (view.pxPerGuiX + view.pxPerGuiY) * 0.5f else 0f

    /** 提交一批字形顶点（顶点格式每顶点 14 float，见 SlugTextPainter）。[glowRadiusPx] 为外发光模糊半径（设备像素，0 为普通文本）。 */
    fun drawBatch(vertices: FloatArray, vertexCount: Int, view: SlugView, glowRadiusPx: Float = 0f) {
        if (!available() || vertexCount <= 0) {
            return
        }
        consumeReset()
        val sh = shader ?: return

        val prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
        val prevVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)
        val prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        val prevEnabled = IntArray(5)
        val attribState = attribQueryBuf
        for (i in 0 until 5) {
            attribState.clear()
            GL20.glGetVertexAttrib(i, GL20.GL_VERTEX_ATTRIB_ARRAY_ENABLED, attribState)
            prevEnabled[i] = attribState.get(0)
        }

        GL13.glActiveTexture(GL13.GL_TEXTURE0)
        val prevTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        GL13.glActiveTexture(GL13.GL_TEXTURE1)
        val prevTex1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        GL13.glActiveTexture(GL13.GL_TEXTURE2)
        val prevTex2 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)

        try {
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)

            sh.use()
            sh.uniform1f("uGlowRadius", glowRadiusPx)
            // 回退 R8 图集有新字形时先上传（内部保存/恢复 activeTexture）。
            GlyphRasterAtlas.flushIfDirty()

            GL13.glActiveTexture(GL13.GL_TEXTURE1)
            textures.bindBands()
            sh.uniform1i("uBands", 1)
            sh.uniform2f("uBandTexSize", SlugTextures.DATA_WIDTH.toFloat(), textures.bandTexHeight.toFloat())

            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            textures.bindCurves()
            sh.uniform1i("uCurves", 0)
            sh.uniform2f("uCurveTexSize", SlugTextures.DATA_WIDTH.toFloat(), textures.curveTexHeight.toFloat())

            GL13.glActiveTexture(GL13.GL_TEXTURE2)
            val rasterAtlas = GlyphRasterAtlas.textureId
            if (rasterAtlas > 0) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, rasterAtlas)
            }
            sh.uniform1i("uAtlas", 2)
            sh.uniform2f("uAtlasSize", GlyphRasterAtlas.atlasSize.toFloat(), GlyphRasterAtlas.atlasSize.toFloat())

            mvpUploadBuf.clear()
            mvpUploadBuf.put(view.mvp).flip()
            sh.uniformMatrix4("uMvp", false, mvpUploadBuf)
            sh.uniform2f("uScreenSize", view.screenW, view.screenH)

            val needFloats = vertexCount * FLOATS_PER_VERTEX
            if (vertexUploadBuf.capacity() < needFloats) {
                vertexUploadBuf = BufferUtils.createFloatBuffer(needFloats.coerceAtLeast(vertexUploadBuf.capacity() * 2))
            }
            val buffer = vertexUploadBuf
            buffer.clear()
            buffer.put(vertices, 0, needFloats).flip()

            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vboId)
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, buffer, GL15.GL_STREAM_DRAW)

            GL20.glEnableVertexAttribArray(0)
            GL20.glEnableVertexAttribArray(1)
            GL20.glEnableVertexAttribArray(2)
            GL20.glEnableVertexAttribArray(3)
            GL20.glEnableVertexAttribArray(4)
            GL20.glVertexAttribPointer(0, 2, GL11.GL_FLOAT, false, STRIDE_BYTES, 0L)
            GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, STRIDE_BYTES, 8L)
            GL20.glVertexAttribPointer(2, 4, GL11.GL_FLOAT, false, STRIDE_BYTES, 16L)
            GL20.glVertexAttribPointer(3, 4, GL11.GL_FLOAT, false, STRIDE_BYTES, 32L)
            GL20.glVertexAttribPointer(4, 2, GL11.GL_FLOAT, false, STRIDE_BYTES, 48L)

            GL11.glDrawArrays(GL11.GL_QUADS, 0, vertexCount)
        } catch (t: Throwable) {
            System.err.println("[OxygenFont] SLUG draw 失败: " + t.message)
        } finally {
            for (i in 0 until 5) {
                if (prevEnabled[i] != 0) {
                    GL20.glEnableVertexAttribArray(i)
                } else {
                    GL20.glDisableVertexAttribArray(i)
                }
            }
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevVbo)
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex0)
            GL13.glActiveTexture(GL13.GL_TEXTURE1)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex1)
            GL13.glActiveTexture(GL13.GL_TEXTURE2)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex2)
            GL13.glActiveTexture(prevActive)
            GL20.glUseProgram(prevProgram)
        }
    }

    /** 读取当前 GL 状态并组合 MVP = Projection * Modelview（列主序 16 float）。 */
    fun captureMvp(): FloatArray {
        val mvp = FloatArray(16)
        computeMvp(mvp)
        return mvp
    }

    private fun computeMvp(mvp: FloatArray) {
        val model = modelScratch
        val proj = projectionScratch
        matrixQueryBuf.clear()
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, matrixQueryBuf)
        matrixQueryBuf.get(model)
        matrixQueryBuf.clear()
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, matrixQueryBuf)
        matrixQueryBuf.get(proj)
        for (col in 0 until 4) {
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += proj[row + k * 4] * model[k + col * 4]
                }
                mvp[row + col * 4] = sum
            }
        }
    }

    /** 读取 MVP 与视口，推导 GUI 单位到设备像素的缩放与小字缓存安全性（仅轴对齐等比时可用）。 */
    fun captureView(): SlugView {
        val mvp = captureMvp()
        val viewportBuf = viewportQueryBuf
        viewportBuf.clear()
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewportBuf)
        val vx = viewportBuf.get(0)
        val vy = viewportBuf.get(1)
        val vw = viewportBuf.get(2).toFloat()
        val vh = viewportBuf.get(3).toFloat()

        // Project (0,0), (1,0), (0,1) inline; no per-call temporary arrays.
        val cw00 = mvp[15]
        val w00 = if (kotlin.math.abs(cw00) < 1e-6f) 1f else cw00
        val p0x = vx + (mvp[12] / w00 * 0.5f + 0.5f) * vw
        val p0y = vy + (1f - (mvp[13] / w00 * 0.5f + 0.5f)) * vh

        val cw10 = mvp[3] + mvp[15]
        val w10 = if (kotlin.math.abs(cw10) < 1e-6f) 1f else cw10
        val p1x = vx + ((mvp[0] + mvp[12]) / w10 * 0.5f + 0.5f) * vw
        val p1y = vy + (1f - ((mvp[1] + mvp[13]) / w10 * 0.5f + 0.5f)) * vh

        val cw01 = mvp[7] + mvp[15]
        val w01 = if (kotlin.math.abs(cw01) < 1e-6f) 1f else cw01
        val qx = vx + ((mvp[4] + mvp[12]) / w01 * 0.5f + 0.5f) * vw
        val qy = vy + (1f - ((mvp[5] + mvp[13]) / w01 * 0.5f + 0.5f)) * vh

        val dxX = p1x - p0x
        val dxY = p1y - p0y
        val dyX = qx - p0x
        val dyY = qy - p0y
        val lenX = kotlin.math.sqrt(dxX * dxX + dxY * dxY)
        val lenY = kotlin.math.sqrt(dyX * dyX + dyY * dyY)
        val scaleMax = kotlin.math.max(lenX, lenY).coerceAtLeast(1e-4f)
        val cacheSafe = dxX > 0f && dyY > 0f &&
            kotlin.math.abs(dxY) <= 0.01f * lenX &&
            kotlin.math.abs(dyX) <= 0.01f * lenY &&
            kotlin.math.abs(lenX - lenY) <= 0.02f * scaleMax
        return SlugView(mvp, dxX, dyY, cacheSafe, vw, vh)
    }
}
