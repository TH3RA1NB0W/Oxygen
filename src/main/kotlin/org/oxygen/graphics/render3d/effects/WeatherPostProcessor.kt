package org.oxygen.graphics.render3d.effects

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.util.Vec3
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL13
import org.oxygen.Oxygen
import org.oxygen.graphics.compat.OptifineShaders
import org.oxygen.graphics.core.GlState
import org.oxygen.graphics.render3d.WorldToScreen
import org.oxygen.graphics.shaders.GlShader
import org.oxygen.graphics.shaders.ShaderManager
import kotlin.math.max
import java.nio.FloatBuffer

/**
 * No-shader world post-process for CustomWeather:
 *  - redirects the world pass (pass 2) into an offscreen color + depth texture FBO;
 *  - reconstructs view/world positions from depth for wet ground masks, procedural puddles, animated
 *    ripples and screen-space reflections (including third-person player bodies);
 *  - adds heavy rainy distance fog tinted blue-grey;
 *  - composites back to the original framebuffer before HUD rendering.
 *
 * Skipped automatically while an OptiFine shaderpack is active (the painter owns the frame then and
 * receives CustomWeather's visual rain strength through the world mixin instead).
 */
object WeatherPostProcessor {

    private const val GL_RGBA8 = 32856
    private const val GL_DEPTH_COMPONENT = 6402
    private const val GL_DEPTH_COMPONENT24 = 33190
    private const val GL_COLOR_ATTACHMENT0 = 36064
    private const val GL_DEPTH_ATTACHMENT = 36096
    private const val GL_CLAMP_TO_EDGE = 33071
    private const val GL_FRAMEBUFFER_BINDING = 36006

    private val POST_DEF = ShaderManager.Definition(
        "weather_post", "weather/post.vsh", "weather/post.fsh", label = "weather_post"
    )

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    private var unavailable = false
    private var fboId = 0
    private var colorTexId = 0
    private var depthTexId = 0
    private var texWidth = 0
    private var texHeight = 0

    private var capturing = false
    private var savedState: GlState? = null
    private var previousFramebuffer = 0
    private val previousViewport = IntArray(4)
    private val intScratch = BufferUtils.createIntBuffer(16)

    private var paramRain = 0f
    private var paramReflection = 0f
    private var paramFog = 0f
    private var paramFogHeight = 1.5f

    /** Smoothed world Y the mist layer rests on, so stepping across block heights does not snap the fog. */
    private var smoothedFogBaseY = Double.NaN

    private val modelView = FloatArray(16)
    private val projection = FloatArray(16)
    private val invProjection = FloatArray(16)
    private val invModelView = FloatArray(16)
    private val matrixBuffer: FloatBuffer = BufferUtils.createFloatBuffer(16)
    private val noPixels: java.nio.ByteBuffer? = null

    /**
     * True while the capture pass is active with wet-ground reflections enabled. Used to skip
     * vanilla circular entity shadows so their disc does not show through the wet ground.
     */
    @JvmStatic
    fun isShadowSuppressed(): Boolean = capturing && paramReflection > 0.001f

    /** Called at renderWorldPass HEAD (pass 2). Diverts the world pass into the capture FBO when enabled. */
    @JvmStatic
    fun beginCapture(rain: Float, reflectionStrength: Float, fogDensity: Float, fogHeight: Float = 1.5f) {
        if (capturing || unavailable) return
        if (OptifineShaders.isActive()) return
        if (!OpenGlHelper.framebufferSupported || !OpenGlHelper.isFramebufferEnabled()) {
            unavailable = true
            return
        }
        val world = mc.theWorld ?: return
        if (mc.thePlayer == null) return
        val w = mc.displayWidth
        val h = mc.displayHeight
        if (w <= 0 || h <= 0) return
        if (!ensureTarget(w, h)) return
        if (ShaderManager.acquire(POST_DEF) == null) {
            unavailable = true
            return
        }

        paramRain = rain.coerceIn(0f, 1f)
        paramReflection = reflectionStrength.coerceIn(0f, 1f)
        paramFog = fogDensity.coerceAtLeast(0f)
        paramFogHeight = fogHeight.coerceIn(0.2f, 4f)

        savedState = GlState.capture()
        previousFramebuffer = getInt(GL_FRAMEBUFFER_BINDING)
        intScratch.clear()
        GL11.glGetInteger(GL11.GL_VIEWPORT, intScratch)
        for (i in 0 until 4) previousViewport[i] = intScratch.get(i)

        OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, fboId)
        GL11.glViewport(0, 0, w, h)
        capturing = true
    }

    /** Called at renderWorldPass RETURN. Restores the target and composites wet ground + fog. */
    @JvmStatic
    fun endCaptureAndComposite(partialTicks: Float) {
        if (!capturing) return
        capturing = false
        val state = savedState
        savedState = null

        try {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousFramebuffer)
            GL11.glViewport(0, 0, texWidth.coerceAtLeast(1), texHeight.coerceAtLeast(1))

            val shader = ShaderManager.acquire(POST_DEF)
            if (shader == null || texWidth <= 0 || texHeight <= 0) {
                drawPlainCopy()
                return
            }

            val matricesValid = WorldToScreen.valid
            if (matricesValid) {
                WorldToScreen.copyModelView(modelView)
                WorldToScreen.copyProjection(projection)
                invert4x4(projection, invProjection)
                invert4x4(modelView, invModelView)
            } else {
                java.util.Arrays.fill(modelView, 0f)
                java.util.Arrays.fill(projection, 0f)
                modelView[0] = 1f; modelView[5] = 1f; modelView[10] = 1f; modelView[15] = 1f
                projection[0] = 1f; projection[5] = 1f; projection[10] = 1f; projection[15] = 1f
                System.arraycopy(modelView, 0, invModelView, 0, 16)
                System.arraycopy(projection, 0, invProjection, 0, 16)
            }

            val fogColor = computeFogColor(partialTicks, paramRain)
            val wet = paramRain.coerceIn(0f, 1f)
            val reflection = if (matricesValid) paramReflection else 0f
            val fog = if (matricesValid) paramFog else 0f

            prepareCompositeState()
            shader.use()

            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0)
            GlStateManager.enableTexture2D()
            GlStateManager.bindTexture(colorTexId)
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE1)
            GlStateManager.enableTexture2D()
            GlStateManager.bindTexture(depthTexId)
            shader.uniform1i("sceneColor", 0)
            shader.uniform1i("sceneDepth", 1)
            shader.uniform2f("resolution", texWidth.toFloat(), texHeight.toFloat())
            uploadMatrix(shader, "projection", projection)
            uploadMatrix(shader, "invProjection", invProjection)
            uploadMatrix(shader, "modelView", modelView)
            uploadMatrix(shader, "invModelView", invModelView)
            shader.uniform3f(
                "cameraPos",
                WorldToScreen.viewerX.toFloat(),
                WorldToScreen.viewerY.toFloat(),
                WorldToScreen.viewerZ.toFloat()
            )
            shader.uniform3f("fogColor", fogColor[0], fogColor[1], fogColor[2])
            shader.uniform1f("wetness", wet)
            shader.uniform1f("reflectionStrength", reflection)
            shader.uniform1f("fogDensity", fog)
            shader.uniform1f("fogHeight", paramFogHeight)
            shader.uniform1f("fogBaseY", smoothedGroundBaseY().toFloat())
            shader.uniform1f("time", ((System.nanoTime() / 1_000_000L) % 3_600_000L) / 1000f)

            GL11.glBegin(GL11.GL_QUADS)
            GL11.glTexCoord2f(0f, 0f); GL11.glVertex2f(-1f, -1f)
            GL11.glTexCoord2f(1f, 0f); GL11.glVertex2f(1f, -1f)
            GL11.glTexCoord2f(1f, 1f); GL11.glVertex2f(1f, 1f)
            GL11.glTexCoord2f(0f, 1f); GL11.glVertex2f(-1f, 1f)
            GL11.glEnd()
            shader.stop()
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit)
        } catch (t: Throwable) {
            Oxygen.logger.error("[WeatherPost] 后处理失败，已停用", t)
            unavailable = true
            releaseTarget()
            runCatching { drawPlainCopy() }
        } finally {
            runCatching { state?.restore() }
        }
    }

    private fun prepareCompositeState() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST)
        GlStateManager.colorMask(true, true, true, true)
        GlStateManager.disableDepth()
        GlStateManager.depthMask(false)
        GlStateManager.disableBlend()
        GlStateManager.disableAlpha()
        GlStateManager.disableCull()
        GlStateManager.disableLighting()
        GlStateManager.disableFog()
        GlStateManager.color(1f, 1f, 1f, 1f)
    }

    /** Minimal fixed-function textured copy used only if the post-process shader failed. */
    private fun drawPlainCopy() {
        if (colorTexId == 0) return
        GL11.glDisable(GL11.GL_SCISSOR_TEST)
        GlStateManager.colorMask(true, true, true, true)
        GlStateManager.disableDepth()
        GlStateManager.depthMask(false)
        GlStateManager.disableBlend()
        GlStateManager.disableAlpha()
        GlStateManager.disableLighting()
        GlStateManager.disableFog()
        GlStateManager.enableTexture2D()
        GlStateManager.color(1f, 1f, 1f, 1f)
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE0)
        GlStateManager.enableTexture2D()
        GlStateManager.bindTexture(colorTexId)
        GlStateManager.matrixMode(GL11.GL_PROJECTION)
        GlStateManager.pushMatrix()
        GlStateManager.loadIdentity()
        GlStateManager.ortho(0.0, 1.0, 1.0, 0.0, -1.0, 1.0)
        GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        GlStateManager.pushMatrix()
        GlStateManager.loadIdentity()
        GL11.glBegin(GL11.GL_QUADS)
        GL11.glTexCoord2f(0f, 1f); GL11.glVertex2f(0f, 0f)
        GL11.glTexCoord2f(1f, 1f); GL11.glVertex2f(1f, 0f)
        GL11.glTexCoord2f(1f, 0f); GL11.glVertex2f(1f, 1f)
        GL11.glTexCoord2f(0f, 0f); GL11.glVertex2f(0f, 1f)
        GL11.glEnd()
        GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        GlStateManager.popMatrix()
        GlStateManager.matrixMode(GL11.GL_PROJECTION)
        GlStateManager.popMatrix()
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit)
    }

    /**
     * Eases [groundBaseY] towards the current support height. Stepping up/down blocks would otherwise
     * jump the whole reference layer by a block in one frame (visible as ground fog flicker); teleports
     * (large delta) snap instead of sliding across the map.
     */
    private fun smoothedGroundBaseY(): Double {
        val target = groundBaseY()
        val current = smoothedFogBaseY
        if (current.isNaN() || Math.abs(target - current) > 5.0) {
            smoothedFogBaseY = target
        } else {
            smoothedFogBaseY = current + (target - current) * 0.22
        }
        return smoothedFogBaseY
    }

    /**
     * World-space Y the mist layer rests on: the top of the first solid block below the player's
     * feet (water counts as a surface), so the layer stays glued to the ground while the player
     * jumps, climbs or stands under trees instead of riding along with the player's Y.
     */
    private fun groundBaseY(): Double {
        val player = mc.thePlayer ?: return 0.0
        val world = mc.theWorld ?: return player.entityBoundingBox.minY
        return try {
            val from = Vec3(player.posX, player.posY + 0.1, player.posZ)
            val to = Vec3(player.posX, player.posY - 24.0, player.posZ)
            val hit = world.rayTraceBlocks(from, to, true, true, false)
            if (hit != null && hit.typeOfHit == net.minecraft.util.MovingObjectPosition.MovingObjectType.BLOCK) {
                hit.blockPos.y + 1.0
            } else {
                player.entityBoundingBox.minY
            }
        } catch (_: Throwable) {
            player.entityBoundingBox.minY
        }
    }

    private fun computeFogColor(partialTicks: Float, rain: Float): FloatArray {
        val default = floatArrayOf(0.34f, 0.43f, 0.58f)
        val world = mc.theWorld ?: return default
        val view = mc.renderViewEntity ?: mc.thePlayer ?: return default
        return try {
            val sky = world.getSkyColor(view, partialTicks) ?: return default
            val lum = (sky.xCoord * 0.3 + sky.yCoord * 0.59 + sky.zCoord * 0.11).toFloat().coerceIn(0.12f, 1.0f)
            val day = 0.35f + 0.65f * lum
            val storm = 0.88f + 0.12f * rain
            floatArrayOf(0.38f * day * storm, 0.47f * day * storm, 0.64f * day * storm)
        } catch (_: Throwable) {
            default
        }
    }

    private fun ensureTarget(w: Int, h: Int): Boolean {
        if (fboId != 0 && texWidth == w && texHeight == h) return true
        releaseTarget()

        val prevTex = getInt(GL11.GL_TEXTURE_BINDING_2D)
        val prevFbo = getInt(GL_FRAMEBUFFER_BINDING)
        try {
            colorTexId = GL11.glGenTextures()
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, colorTexId)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, noPixels)

            depthTexId = GL11.glGenTextures()
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexId)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT24, w, h, 0, GL_DEPTH_COMPONENT, GL11.GL_FLOAT, noPixels)

            fboId = OpenGlHelper.glGenFramebuffers()
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, fboId)
            OpenGlHelper.glFramebufferTexture2D(OpenGlHelper.GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorTexId, 0)
            OpenGlHelper.glFramebufferTexture2D(OpenGlHelper.GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depthTexId, 0)
            GL11.glDrawBuffer(GL_COLOR_ATTACHMENT0)
            val status = OpenGlHelper.glCheckFramebufferStatus(OpenGlHelper.GL_FRAMEBUFFER)
            if (status != OpenGlHelper.GL_FRAMEBUFFER_COMPLETE) {
                Oxygen.logger.warn("[WeatherPost] FBO 不完整: 0x${Integer.toHexString(status)}，已停用")
                OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, prevFbo)
                releaseTarget()
                unavailable = true
                return false
            }
            texWidth = w
            texHeight = h
            return true
        } catch (t: Throwable) {
            Oxygen.logger.error("[WeatherPost] 创建捕获 FBO 失败，已停用", t)
            unavailable = true
            runCatching { OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, prevFbo) }
            runCatching { releaseTarget() }
            return false
        } finally {
            runCatching { GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex) }
            runCatching { OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, prevFbo) }
        }
    }

    private fun releaseTarget() {
        if (fboId != 0) {
            runCatching { OpenGlHelper.glDeleteFramebuffers(fboId) }
            fboId = 0
        }
        if (colorTexId != 0) {
            runCatching { GL11.glDeleteTextures(colorTexId) }
            colorTexId = 0
        }
        if (depthTexId != 0) {
            runCatching { GL11.glDeleteTextures(depthTexId) }
            depthTexId = 0
        }
        texWidth = 0
        texHeight = 0
    }

    private fun uploadMatrix(shader: GlShader, name: String, values: FloatArray) {
        matrixBuffer.clear()
        matrixBuffer.put(values)
        matrixBuffer.flip()
        shader.uniformMatrix4(name, false, matrixBuffer)
    }

    private fun getInt(pname: Int): Int {
        intScratch.clear()
        GL11.glGetInteger(pname, intScratch)
        return intScratch.get(0)
    }

    /** Inverts a column-major 4x4 matrix (OpenGL layout). */
    private fun invert4x4(m: FloatArray, out: FloatArray) {
        out[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10]
        out[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10]
        out[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9]
        out[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9]

        out[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10]
        out[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10]
        out[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9]
        out[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9]

        out[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6]
        out[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6]
        out[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5]
        out[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5]

        out[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6]
        out[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6]
        out[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5]
        out[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5]

        val det = m[0] * out[0] + m[1] * out[4] + m[2] * out[8] + m[3] * out[12]
        if (det == 0f || !det.isFinite()) {
            System.arraycopy(m, 0, out, 0, 16)
            return
        }
        val invDet = 1f / det
        for (i in 0 until 16) out[i] *= invDet
    }
}
