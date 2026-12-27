package org.oxygen.graphics.core

import net.minecraft.client.renderer.GlStateManager
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL14
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GLContext

/**
 * Snapshot of the fixed-function / program GL state touched by OxygenGraphics passes.
 * Always restore inside `finally` so Minecraft's own rendering and GlStateManager cache stay consistent.
 */
class GlState private constructor(
    private val blend: Boolean,
    private val blendSrcRgb: Int,
    private val blendDstRgb: Int,
    private val blendSrcAlpha: Int,
    private val blendDstAlpha: Int,
    private val depthTest: Boolean,
    private val depthMask: Boolean,
    private val cull: Boolean,
    private val alphaTest: Boolean,
    private val texture2d: Boolean,
    private val scissor: Boolean,
    private val scissorBox: IntArray,
    private val colorMask: BooleanArray,
    private val color: FloatArray,
    private val textureBinding: Int,
    private val program: Int,
    private val matrixMode: Int
) {
    fun restore() {
        // Fixed pipeline / GlStateManager-cached states go through GlStateManager to keep its cache coherent.
        if (blend) GlStateManager.enableBlend() else GlStateManager.disableBlend()
        GlStateManager.tryBlendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha)
        if (depthTest) GlStateManager.enableDepth() else GlStateManager.disableDepth()
        GlStateManager.depthMask(depthMask)
        if (cull) GlStateManager.enableCull() else GlStateManager.disableCull()
        if (alphaTest) GlStateManager.enableAlpha() else GlStateManager.disableAlpha()
        if (texture2d) GlStateManager.enableTexture2D() else GlStateManager.disableTexture2D()
        GlStateManager.colorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3])
        GlStateManager.color(color[0], color[1], color[2], color[3])
        GlStateManager.bindTexture(textureBinding)
        GlStateManager.matrixMode(matrixMode)

        if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST) else GL11.glDisable(GL11.GL_SCISSOR_TEST)
        GL11.glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3])

        if (GLContext.getCapabilities().OpenGL20) {
            GL20.glUseProgram(program)
        }
    }

    companion object {
        fun capture(): GlState {
            val scissorBuf = BufferUtils.createIntBuffer(16)
            scissorBuf.clear()
            GL11.glGetInteger(GL11.GL_SCISSOR_BOX, scissorBuf)
            val scissorBox = intArrayOf(scissorBuf.get(0), scissorBuf.get(1), scissorBuf.get(2), scissorBuf.get(3))

            val maskBuf = BufferUtils.createByteBuffer(16)
            maskBuf.clear()
            GL11.glGetBoolean(GL11.GL_COLOR_WRITEMASK, maskBuf)
            val colorMask = BooleanArray(4) { maskBuf.get(it).toInt() != 0 }

            val colorBuf = BufferUtils.createFloatBuffer(16)
            colorBuf.clear()
            GL11.glGetFloat(GL11.GL_CURRENT_COLOR, colorBuf)
            val color = floatArrayOf(colorBuf.get(0), colorBuf.get(1), colorBuf.get(2), colorBuf.get(3))

            val matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE)
            val caps = GLContext.getCapabilities()
            val program = if (caps.OpenGL20) GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) else 0
            return GlState(
                blend = GL11.glIsEnabled(GL11.GL_BLEND),
                blendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                blendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                blendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                blendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                cull = GL11.glIsEnabled(GL11.GL_CULL_FACE),
                alphaTest = GL11.glIsEnabled(GL11.GL_ALPHA_TEST),
                texture2d = GL11.glIsEnabled(GL11.GL_TEXTURE_2D),
                scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),
                scissorBox = scissorBox,
                colorMask = colorMask,
                color = color,
                textureBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D),
                program = program,
                matrixMode = matrixMode
            )
        }
    }
}
