package org.oxygen.graphics.render3d.effects

import org.oxygen.Oxygen
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.shader.Framebuffer
import net.minecraft.entity.Entity
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL20
import org.oxygen.graphics.core.GlState
import org.oxygen.graphics.shaders.GlowShader
import java.nio.FloatBuffer

object GlowEspRenderer {

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    private const val GL_CLAMP_TO_EDGE = 33071

    /**
     * One mask silhouette body (e.g. a chest model). [modelView]/[projection] carry the transform
     * captured at submission time, so the body can be rendered later in a deferred pass; null uses
     * the currently active fixed-function matrices.
     */
    class MaskSource(
        val body: Runnable,
        val modelView: FloatBuffer? = null,
        val projection: FloatBuffer? = null
    )

    private var mask: Framebuffer? = null
    private var unavailable = false
    private var maskChecked = false
    private var lastW = 0
    private var lastH = 0

    @JvmStatic
    fun isAvailable(): Boolean = !unavailable && OpenGlHelper.shadersSupported

    @JvmStatic
    fun renderGlow(
        entities: List<Entity>,
        partialTicks: Float,
        rgb: Int,
        radius: Float,
        opacity: Float
    ): Boolean {
        if (!isAvailable() || entities.isEmpty()) return false
        val w = mc.displayWidth
        val h = mc.displayHeight
        if (w <= 0 || h <= 0) return false

        val state = GlState.capture()
        try {
            if (!ensureReady(w, h)) {
                return false
            }

            captureMask(entities, partialTicks, w, h)
            // Restore the caller's framebuffer/viewport (plus whatever captureMask touched) before
            // compositing into the original target; finally restores it once more.
            state.restore()

            val scaledW = ScaledResolution(mc).scaledWidth.coerceAtLeast(1)
            val scale = w.toFloat() / scaledW.toFloat()
            composite(rgb, radius * scale, opacity.coerceIn(0f, 1f), w, h)
            return true
        } catch (t: Throwable) {
            Oxygen.logger.error("[GlowESP] 外发光渲染失败，已停用", t)
            unavailable = true
            releaseResources()
            return false
        } finally {
            state.restore()
        }
    }

    /** Renders arbitrary silhouette bodies (with captured matrices) into the glow mask and composites once. */
    @JvmStatic
    fun renderGlowModels(
        sources: List<MaskSource>,
        rgb: Int,
        radius: Float,
        opacity: Float
    ): Boolean {
        if (!isAvailable() || sources.isEmpty()) return false
        val w = mc.displayWidth
        val h = mc.displayHeight
        if (w <= 0 || h <= 0) return false

        val state = GlState.capture()
        try {
            if (!ensureReady(w, h)) {
                return false
            }

            captureMaskSources(sources, w, h)
            state.restore()

            val scaledW = ScaledResolution(mc).scaledWidth.coerceAtLeast(1)
            val scale = w.toFloat() / scaledW.toFloat()
            composite(rgb, radius * scale, opacity.coerceIn(0f, 1f), w, h)
            return true
        } catch (t: Throwable) {
            Oxygen.logger.error("[GlowESP] 模型外发光渲染失败，已停用", t)
            unavailable = true
            releaseResources()
            return false
        } finally {
            state.restore()
        }
    }

    private fun captureMaskSources(sources: List<MaskSource>, w: Int, h: Int) {
        val fb = mask!!
        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, fb.framebufferObject)
        GL11.glViewport(0, 0, w, h)
        GL11.glDisable(GL11.GL_SCISSOR_TEST)
        GlStateManager.colorMask(true, true, true, true)
        GlStateManager.clearColor(0f, 0f, 0f, 0f)
        GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT)

        try {
            GlStateManager.disableDepth()
            GlStateManager.disableBlend()
            GlStateManager.disableLighting()
            GlStateManager.disableAlpha()
            GlStateManager.disableCull()
            GlStateManager.depthMask(false)
            GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit)
            GlStateManager.disableTexture2D()
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit)
            GlStateManager.disableTexture2D()
            GlStateManager.color(1f, 1f, 1f, 1f)

            for (source in sources) {
                drawMaskSource(source)
            }
        } finally {
            GlStateManager.color(1f, 1f, 1f, 1f)
        }

        if (!maskChecked) {
            maskChecked = true
            diagnoseMask(w, h)
        }
    }

    private fun drawMaskSource(source: MaskSource) {
        val mv = source.modelView
        val proj = source.projection
        if (mv == null || proj == null) {
            source.body.run()
            return
        }
        val prevMode = getInt(GL11.GL_MATRIX_MODE)
        try {
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.pushMatrix()
            GlStateManager.loadIdentity()
            proj.position(0)
            GlStateManager.multMatrix(proj)
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.pushMatrix()
            GlStateManager.loadIdentity()
            mv.position(0)
            GlStateManager.multMatrix(mv)
            source.body.run()
        } finally {
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(prevMode)
        }
    }

    private fun captureMask(entities: List<Entity>, partialTicks: Float, w: Int, h: Int) {
        val fb = mask!!
        val rm = mc.renderManager
        val prevActive = OutlineRenderer.active
        val prevColor = OutlineRenderer.activeColor
        val prevShadow = rm.isRenderShadow

        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, fb.framebufferObject)
        GL11.glViewport(0, 0, w, h)
        GL11.glDisable(GL11.GL_SCISSOR_TEST)
        GlStateManager.colorMask(true, true, true, true)
        GlStateManager.clearColor(0f, 0f, 0f, 0f)
        GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT)

        try {
            GlStateManager.disableDepth()
            GlStateManager.disableBlend()
            GlStateManager.disableLighting()
            GlStateManager.disableAlpha()
            GlStateManager.disableCull()
            GlStateManager.depthMask(false)
            GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit)
            GlStateManager.disableTexture2D()
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit)
            GlStateManager.disableTexture2D()
            GlStateManager.color(1f, 1f, 1f, 1f)

            OutlineRenderer.active = true
            OutlineRenderer.activeColor = 0xFFFFFFFF.toInt()
            rm.setRenderOutlines(true)
            rm.isRenderShadow = false
            for (e in entities) {
                OutlineRenderer.activeColor = 0xFFFFFFFF.toInt()
                rm.renderEntitySimple(e, partialTicks)
            }
        } finally {
            OutlineRenderer.active = prevActive
            OutlineRenderer.activeColor = prevColor
            rm.setRenderOutlines(false)
            rm.isRenderShadow = prevShadow
        }

        if (!maskChecked) {
            maskChecked = true
            diagnoseMask(w, h)
        }
    }

    private fun diagnoseMask(w: Int, h: Int) {
        try {
            val buf = BufferUtils.createByteBuffer(w * h * 4)
            GL11.glReadPixels(0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf)
            val size = w * h * 4
            var max = 0
            var i = 3
            while (i < size) {
                val v = buf.get(i).toInt() and 0xFF
                if (v > max) max = v
                i += 4 * 97
            }
            Oxygen.logger.info("[GlowESP] 蒙版抽样最大A=$max（0=捕获失败，>0=正常）")
        } catch (t: Throwable) {
            Oxygen.logger.warn("[GlowESP] 蒙版自检失败：${t.message}")
        }
    }

    private fun composite(rgb: Int, radiusPx: Float, opacity: Float, w: Int, h: Int) {
        val prevProgram = getInt(GL20.GL_CURRENT_PROGRAM)
        GlStateManager.matrixMode(GL11.GL_PROJECTION)
        GlStateManager.pushMatrix()
        GlStateManager.loadIdentity()
        GlStateManager.ortho(0.0, 1.0, 1.0, 0.0, -1.0, 1.0)
        GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        GlStateManager.pushMatrix()
        GlStateManager.loadIdentity()
        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            GlStateManager.disableDepth()
            GlStateManager.depthMask(false)
            GlStateManager.disableLighting()
            GlStateManager.disableCull()
            GlStateManager.disableAlpha()
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(
                GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ZERO
            )
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit)
            GlStateManager.enableTexture2D()
            GlStateManager.color(1f, 1f, 1f, 1f)

            GlowShader.use(w, h, radiusPx, opacity, rgb) ?: return
            GlStateManager.bindTexture(mask!!.framebufferTexture)

            // Fullscreen quad through fixed-function client arrays (glow/overlay.vsh consumes
            // gl_Vertex / gl_ModelViewProjectionMatrix); no immediate-mode glBegin.
            quadVerts.position(0)
            GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY)
            GL11.glVertexPointer(2, 0, quadVerts)
            GL11.glDrawArrays(GL11.GL_TRIANGLE_FAN, 0, 4)
            GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY)

            GlStateManager.bindTexture(0)
        } finally {
            GL20.glUseProgram(prevProgram)
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        }
    }

    private fun ensureReady(w: Int, h: Int): Boolean {
        if (unavailable) return false
        val fb = mask
        if (GlowShader.isLoaded() && fb != null && lastW == w && lastH == h
            && fb.framebufferWidth == w && fb.framebufferHeight == h
        ) {
            return true
        }
        return init(w, h)
    }

    private fun init(w: Int, h: Int): Boolean {
        if (unavailable) return false
        releaseResources()
        return try {
            if (!GlowShader.ensureLoaded()) {
                throw IllegalStateException("外发光着色器不可用")
            }
            val fb = Framebuffer(w, h, false)
            fb.setFramebufferFilter(GL11.GL_NEAREST)
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit)
            GlStateManager.bindTexture(fb.framebufferTexture)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            GlStateManager.bindTexture(0)
            mask = fb
            lastW = w
            lastH = h
            maskChecked = false
            Oxygen.logger.info("[GlowESP] 已初始化：${w}x${h}")
            true
        } catch (t: Throwable) {
            Oxygen.logger.error("[GlowESP] 初始化失败，外发光已停用", t)
            releaseResources()
            unavailable = true
            false
        }
    }

    private fun releaseResources() {
        mask?.let { runCatching { it.deleteFramebuffer() } }
        mask = null
        GlowShader.release()
        lastW = 0
        lastH = 0
        maskChecked = false
    }

    private val intScratch = BufferUtils.createIntBuffer(16)

    /** Fullscreen unit quad (triangle-fan order) for the composite pass; allocated once. */
    private val quadVerts: FloatBuffer = BufferUtils.createFloatBuffer(8).apply {
        put(0f); put(0f)
        put(1f); put(0f)
        put(1f); put(1f)
        put(0f); put(1f)
        flip()
    }

    private fun getInt(name: Int): Int {
        intScratch.clear()
        GL11.glGetInteger(name, intScratch)
        return intScratch.get(0)
    }
}
