package org.oxygen.graphics.render3d.effects

import org.oxygen.Oxygen
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.entity.Entity
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.oxygen.graphics.core.GlState
import java.util.ArrayDeque

object OutlineRenderer {

    const val DEFAULT_LINE_WIDTH = 3f

    private const val GLOW_RING_COUNT = 20

    @JvmField
    var active: Boolean = false

    @JvmField
    var activeColor: Int = -1

    private const val GL_FRAMEBUFFER_BINDING = 36006
    private const val GL_RENDERBUFFER_BINDING = 36007 // 0x8CA7 GL_RENDERBUFFER_BINDING
    private const val GL_STENCIL_ATTACHMENT = 36128
    private const val GL_DEPTH24_STENCIL8 = 35056

    private val stateStack = ArrayDeque<GlState>()
    private val intBuf = BufferUtils.createIntBuffer(16)
    private var stencilFramebuffer: Any? = null
    private var stencilFboId = -1
    private var stencilRenderbufferId = -1
    private var stencilWidth = -1
    private var stencilHeight = -1

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    private var lineWidthMax = -1f
    private fun maxLineWidth(): Float {
        if (lineWidthMax < 0f) {
            lineWidthMax = try {
                val buf = BufferUtils.createFloatBuffer(2)
                GL11.glGetFloat(GL11.GL_LINE_WIDTH_RANGE, buf)
                buf.get(1).coerceIn(1f, 64f)
            } catch (_: Throwable) {
                10f
            }
        }
        return lineWidthMax
    }

    @JvmStatic
    @JvmOverloads
    fun outline(
        color: Int,
        lineWidth: Float = DEFAULT_LINE_WIDTH,
        keepTexture: Boolean = false,
        body: Runnable
    ) {
        // OptiFine's shadow pass binds `sfb` (depth-only); never run stencil outline passes there.
        if (org.oxygen.graphics.compat.OptifineShaders.isShadowPass()) {
            return
        }
        if (!ensureStencilBuffer()) {
            return
        }
        var begun = false
        try {
            begin(lineWidth)
            begun = true
            linePass()
            body.run()
            fillPass()
            body.run()
            colorPass(color, keepTexture)
            body.run()
        } catch (t: Throwable) {
            Oxygen.logger.error("[Outline] 描边绘制失败", t)
        } finally {
            if (begun) {
                end()
            }
        }
    }

    @JvmStatic
    @JvmOverloads
    fun outlineEntity(
        entity: Entity,
        partialTicks: Float,
        color: Int,
        lineWidth: Float = DEFAULT_LINE_WIDTH
    ) {
        val rm = mc.renderManager
        val prevActive = active
        active = true
        activeColor = color
        rm.setRenderOutlines(true)
        try {
            outline(color, lineWidth, keepTexture = false) {
                rm.renderEntitySimple(entity, partialTicks)
            }
        } finally {
            active = prevActive
            activeColor = -1
            rm.setRenderOutlines(false)
        }
    }

    @JvmStatic
    fun glow(color: Int, body: Runnable) {
        if (org.oxygen.graphics.compat.OptifineShaders.isShadowPass()) {
            return
        }
        if (!ensureStencilBuffer()) {
            return
        }
        var begun = false
        try {
            begin(DEFAULT_LINE_WIDTH)
            begun = true

            GL11.glColorMask(false, false, false, false)
            GL11.glStencilFunc(GL11.GL_ALWAYS, 1, 0xF)
            GL11.glStencilOp(GL11.GL_REPLACE, GL11.GL_REPLACE, GL11.GL_REPLACE)
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL)
            body.run()

            GL11.glColorMask(true, true, true, true)
            GL11.glStencilFunc(GL11.GL_EQUAL, 1, 0xF)
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP)
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL)
            GL11.glDisable(GL11.GL_DEPTH_TEST)
            GL11.glDepthMask(false)
            GL11.glEnable(GL11.GL_BLEND)
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA)
            setColor(color)
            body.run()
        } catch (t: Throwable) {
            Oxygen.logger.error("[Outline] 发光模型绘制失败", t)
        } finally {
            if (begun) {
                end()
            }
        }
    }

    @JvmStatic
    fun glowEntity(entity: Entity, partialTicks: Float, color: Int) {
        val rm = mc.renderManager
        val prevActive = active
        active = true
        activeColor = color
        rm.setRenderOutlines(true)
        try {
            glow(color) {
                rm.renderEntitySimple(entity, partialTicks)
            }
        } finally {
            active = prevActive
            activeColor = -1
            rm.setRenderOutlines(false)
        }
    }

    @JvmStatic
    @JvmOverloads
    fun glowOutline(
        color: Int,
        glowRadius: Float = 5f,
        glowOpacity: Float = 0.6f,
        crispWidth: Float = 1f,
        body: Runnable
    ) {
        if (org.oxygen.graphics.compat.OptifineShaders.isShadowPass()) {
            return
        }
        if (!ensureStencilBuffer()) {
            return
        }
        val rgb = color and 0xFFFFFF
        val opacity = glowOpacity.coerceIn(0f, 1f)
        val radius = glowRadius.coerceIn(1f, 12f)
        val maxWidth = (radius * 2f).coerceIn(2f, maxLineWidth())
        val crisp = crispWidth.coerceIn(0.5f, 2f)

        var begun = false
        try {
            begin(maxWidth)
            begun = true
            linePass()
            body.run()
            fillPass()
            body.run()

            colorStencilPass()
            GL11.glDisable(GL11.GL_DEPTH_TEST)
            GL11.glDepthMask(false)
            GL11.glEnable(GL11.GL_BLEND)
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA)
            if (opacity > 0f) {
                val rings = GLOW_RING_COUNT
                for (i in rings - 1 downTo 0) {
                    val t = (i + 1).toFloat() / rings
                    val a = opacity * (1f - t) * (1f - t)
                    if (a <= 0.002f) continue
                    GL11.glLineWidth(lerp(1.2f, maxWidth, t))
                    val argb = (Math.round(a * 255f) shl 24) or rgb
                    if (active) activeColor = argb
                    setColor(argb)
                    body.run()
                }
            }

            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA)
            GL11.glLineWidth(crisp)
            val crispArgb = (0xFF shl 24) or rgb
            if (active) activeColor = crispArgb
            setColor(crispArgb)
            body.run()
        } catch (t: Throwable) {
            Oxygen.logger.error("[Outline] 描边 + 光晕绘制失败", t)
        } finally {
            if (begun) {
                end()
            }
        }
    }

    @JvmStatic
    @JvmOverloads
    fun glowOutlineEntity(
        entity: Entity,
        partialTicks: Float,
        color: Int,
        glowRadius: Float = 5f,
        glowOpacity: Float = 0.6f
    ) {
        val rm = mc.renderManager
        val prevActive = active
        active = true
        activeColor = (0xFF shl 24) or (color and 0xFFFFFF)
        rm.setRenderOutlines(true)
        try {
            glowOutline(color, glowRadius, glowOpacity, 1f) {
                rm.renderEntitySimple(entity, partialTicks)
            }
        } finally {
            active = prevActive
            activeColor = -1
            rm.setRenderOutlines(false)
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    @JvmStatic
    @JvmOverloads
    fun begin(lineWidth: Float = DEFAULT_LINE_WIDTH) {
        // Snapshot via core.GlState (restores both GL and GlStateManager caches coherently); a stack
        // supports nested passes instead of pushing OpenGL's fixed attrib stack behind GlStateManager.
        stateStack.addLast(GlState.capture())
        try {
            GL11.glDisable(GL11.GL_ALPHA_TEST)
            GL11.glDisable(GL11.GL_TEXTURE_2D)
            GL11.glDisable(GL11.GL_LIGHTING)
            GL11.glEnable(GL11.GL_BLEND)
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA)
            GL11.glLineWidth(lineWidth.coerceIn(1f, maxLineWidth()))
            GL11.glEnable(GL11.GL_LINE_SMOOTH)
            GL11.glHint(GL11.GL_LINE_SMOOTH_HINT, GL11.GL_NICEST)
            GL11.glEnable(GL11.GL_STENCIL_TEST)
            GL11.glClearStencil(0xF)
            GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT)
            syncStateCache()
        } catch (t: Throwable) {
            end()
            throw t
        }
    }

    @JvmStatic
    fun linePass() {
        GL11.glStencilFunc(GL11.GL_NEVER, 1, 0xF)
        GL11.glStencilOp(GL11.GL_REPLACE, GL11.GL_REPLACE, GL11.GL_REPLACE)
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_LINE)
    }

    @JvmStatic
    fun fillPass() {
        GL11.glStencilFunc(GL11.GL_NEVER, 0, 0xF)
        GL11.glStencilOp(GL11.GL_REPLACE, GL11.GL_REPLACE, GL11.GL_REPLACE)
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL)
    }

    @JvmStatic
    fun colorStencilPass() {
        GL11.glStencilFunc(GL11.GL_EQUAL, 1, 0xF)
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP)
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_LINE)
    }

    @JvmStatic
    fun applyColor(color: Int) {
        setColor(color)
        GL11.glDepthMask(false)
        GL11.glDisable(GL11.GL_DEPTH_TEST)
        GL11.glEnable(GL11.GL_POLYGON_OFFSET_LINE)
        GL11.glPolygonOffset(1.0f, -2000000f)
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0f, 240.0f)
    }

    @JvmStatic
    @JvmOverloads
    fun colorPass(color: Int, keepTexture: Boolean = false) {
        colorStencilPass()
        if (keepTexture) {
            GL11.glEnable(GL11.GL_TEXTURE_2D)
            GlStateManager.enableTexture2D()
        } else {
            GL11.glDisable(GL11.GL_TEXTURE_2D)
            GlStateManager.disableTexture2D()
        }
        applyColor(color)
    }

    @JvmStatic
    fun end() {
        if (stateStack.isEmpty()) return
        val state = stateStack.removeLast()
        try {
            state.restore()
        } catch (_: Throwable) {
        }
    }

    /**
     * Ensures Minecraft's main framebuffer has a combined 24/8 depth-stencil renderbuffer attached to
     * both DEPTH and STENCIL attachments, in place (never recreates the color attachment mid-frame).
     * The new renderbuffer ID is stored back into Framebuffer.depthBuffer so vanilla FBO delete/resize
     * cleans it up instead of leaking it; the attachment cache keys on the Framebuffer instance and
     * renderbuffer ID so vanilla/OptiFine FBO recreation triggers re-attachment automatically.
     * Previous FBO and renderbuffer bindings are restored on exit, so it can never touch another FBO
     * (e.g. OptiFine's shadow FBO `sfb`).
     */
    private fun ensureStencilBuffer(): Boolean {
        val fbo = mc.framebuffer ?: return false
        if (!OpenGlHelper.isFramebufferEnabled()) return false
        val targetFbo = fbo.framebufferObject
        if (targetFbo < 0) return false
        if (stencilFramebuffer === fbo &&
            stencilFboId == targetFbo &&
            stencilRenderbufferId > -1 &&
            stencilRenderbufferId == fbo.depthBuffer &&
            stencilWidth == fbo.framebufferWidth &&
            stencilHeight == fbo.framebufferHeight
        ) {
            return true
        }

        intBuf.clear()
        GL11.glGetInteger(GL_FRAMEBUFFER_BINDING, intBuf)
        val prevFbo = intBuf.get(0)
        intBuf.clear()
        GL11.glGetInteger(GL_RENDERBUFFER_BINDING, intBuf)
        val prevRenderbuffer = intBuf.get(0)

        val width = fbo.framebufferWidth
        val height = fbo.framebufferHeight
        val oldRenderbuffer = fbo.depthBuffer
        var combined = -1
        try {
            combined = OpenGlHelper.glGenRenderbuffers()
            OpenGlHelper.glBindRenderbuffer(OpenGlHelper.GL_RENDERBUFFER, combined)
            OpenGlHelper.glRenderbufferStorage(
                OpenGlHelper.GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, width, height
            )
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, targetFbo)
            OpenGlHelper.glFramebufferRenderbuffer(
                OpenGlHelper.GL_FRAMEBUFFER, OpenGlHelper.GL_DEPTH_ATTACHMENT,
                OpenGlHelper.GL_RENDERBUFFER, combined
            )
            OpenGlHelper.glFramebufferRenderbuffer(
                OpenGlHelper.GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT,
                OpenGlHelper.GL_RENDERBUFFER, combined
            )
            if (OpenGlHelper.glCheckFramebufferStatus(OpenGlHelper.GL_FRAMEBUFFER) !=
                OpenGlHelper.GL_FRAMEBUFFER_COMPLETE
            ) {
                // Roll back depth attachment to the original renderbuffer and drop our failed one.
                OpenGlHelper.glFramebufferRenderbuffer(
                    OpenGlHelper.GL_FRAMEBUFFER, OpenGlHelper.GL_DEPTH_ATTACHMENT,
                    OpenGlHelper.GL_RENDERBUFFER, oldRenderbuffer.coerceAtLeast(0)
                )
                OpenGlHelper.glFramebufferRenderbuffer(
                    OpenGlHelper.GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT,
                    OpenGlHelper.GL_RENDERBUFFER, 0
                )
                OpenGlHelper.glDeleteRenderbuffers(combined)
                combined = -1
                return false
            }
            fbo.depthBuffer = combined
            combined = -1 // ownership recorded on fbo.depthBuffer now
            if (oldRenderbuffer > -1 && oldRenderbuffer != fbo.depthBuffer) {
                OpenGlHelper.glDeleteRenderbuffers(oldRenderbuffer)
            }
            stencilFramebuffer = fbo
            stencilFboId = targetFbo
            stencilRenderbufferId = fbo.depthBuffer
            stencilWidth = width
            stencilHeight = height
            return true
        } catch (t: Throwable) {
            Oxygen.logger.error("[Outline] 模板缓冲初始化失败", t)
            if (combined > -1) runCatching { OpenGlHelper.glDeleteRenderbuffers(combined) }
            return false
        } finally {
            OpenGlHelper.glBindRenderbuffer(OpenGlHelper.GL_RENDERBUFFER, prevRenderbuffer)
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, prevFbo)
        }
    }

    private fun setColor(color: Int) {
        val alpha = (color ushr 24 and 0xFF) / 255f
        GL11.glColor4f(
            (color shr 16 and 0xFF) / 255f,
            (color shr 8 and 0xFF) / 255f,
            (color and 0xFF) / 255f,
            if (alpha == 0f) 1f else alpha
        )
    }

    private fun syncStateCache() {
        GL11.glColor4f(1f, 1f, 1f, 1f)
        GlStateManager.color(1f, 1f, 1f, 1f)

        if (GL11.glIsEnabled(GL11.GL_TEXTURE_2D)) GlStateManager.enableTexture2D() else GlStateManager.disableTexture2D()
        if (GL11.glIsEnabled(GL11.GL_BLEND)) GlStateManager.enableBlend() else GlStateManager.disableBlend()
        if (GL11.glIsEnabled(GL11.GL_ALPHA_TEST)) GlStateManager.enableAlpha() else GlStateManager.disableAlpha()
        if (GL11.glIsEnabled(GL11.GL_DEPTH_TEST)) GlStateManager.enableDepth() else GlStateManager.disableDepth()
        if (GL11.glIsEnabled(GL11.GL_LIGHTING)) GlStateManager.enableLighting() else GlStateManager.disableLighting()
        if (GL11.glIsEnabled(GL11.GL_CULL_FACE)) GlStateManager.enableCull() else GlStateManager.disableCull()
        GlStateManager.depthMask(GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK))
    }
}
