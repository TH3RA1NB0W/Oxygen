package org.oxygen.graphics.core

import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL14
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GLContext

/**
 * Snapshot of fixed-function, texture-unit, FBO and program GL state touched by Oxygen passes.
 *
 * Restore policy: whenever GlStateManager caches a state, apply the saved value through
 * GlStateManager (so its cache stores the saved value) and then apply the same value via direct GL
 * (so actual GL matches even when GlStateManager skipped because its cache already matched). This
 * stays coherent even when a pass mixed raw GL calls with GlStateManager calls inside the protected
 * block (e.g. model bodies in OutlineRenderer). Matrix contents are NOT saved (use GlStateManager
 * pushMatrix/popMatrix around matrix changes); current matrixMode is restored.
 *
 * Render thread only. Scratch NIO buffers are reused across captures to avoid per-frame allocation.
 */
class GlState private constructor(private val s: Snapshot) {

    private class Snapshot(
        val framebuffer: Int,
        val renderbuffer: Int,
        val viewport: IntArray,
        val arrayBuffer: Int,
        val elementArrayBuffer: Int,
        val activeTexture: Int,
        val texEnabled: BooleanArray,
        val texBindings: IntArray,
        val blend: Boolean,
        val blendSrcRgb: Int,
        val blendDstRgb: Int,
        val blendSrcAlpha: Int,
        val blendDstAlpha: Int,
        val depthTest: Boolean,
        val depthFunc: Int,
        val depthMask: Boolean,
        val cull: Boolean,
        val cullFace: Int,
        val alphaTest: Boolean,
        val alphaFunc: Int,
        val alphaRef: Float,
        val lighting: Boolean,
        val lights: BooleanArray,
        val fog: Boolean,
        val normalize: Boolean,
        val colorMaterial: Boolean,
        val rescaleNormal: Boolean,
        val scissor: Boolean,
        val scissorBox: IntArray,
        val stencilTest: Boolean,
        val stencilFunc: Int,
        val stencilRef: Int,
        val stencilMask: Int,
        val stencilFail: Int,
        val stencilZFail: Int,
        val stencilZPass: Int,
        val stencilClear: Int,
        val colorMask: BooleanArray,
        val color: FloatArray,
        val shadeModel: Int,
        val lineWidth: Float,
        val lineSmooth: Boolean,
        val lineSmoothHint: Int,
        val polygonMode: IntArray,
        val polygonOffsetFill: Boolean,
        val polygonOffsetLine: Boolean,
        val polygonOffsetFactor: Float,
        val polygonOffsetUnits: Float,
        val clearColor: FloatArray,
        val clearDepth: Float,
        val program: Int,
        val matrixMode: Int
    )

    fun restore() {
        // Render targets and viewport before drawing-state flags.
        if (OpenGlHelper.isFramebufferEnabled()) {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, s.framebuffer)
            OpenGlHelper.glBindRenderbuffer(OpenGlHelper.GL_RENDERBUFFER, s.renderbuffer)
        }
        GlStateManager.viewport(s.viewport[0], s.viewport[1], s.viewport[2], s.viewport[3])
        GL11.glScissor(s.scissorBox[0], s.scissorBox[1], s.scissorBox[2], s.scissorBox[3])
        setRaw(GL11.GL_SCISSOR_TEST, s.scissor)

        // GlStateManager-cached boolean capabilities: sync cache via GlStateManager, then apply
        // directly so cache == GL == saved even if a pass toggled GL behind the cache.
        syncBool(s.blend, GL11.GL_BLEND, { GlStateManager.enableBlend() }, { GlStateManager.disableBlend() })
        syncBool(s.depthTest, GL11.GL_DEPTH_TEST, { GlStateManager.enableDepth() }, { GlStateManager.disableDepth() })
        syncBool(s.alphaTest, GL11.GL_ALPHA_TEST, { GlStateManager.enableAlpha() }, { GlStateManager.disableAlpha() })
        syncBool(s.cull, GL11.GL_CULL_FACE, { GlStateManager.enableCull() }, { GlStateManager.disableCull() })
        syncBool(s.fog, GL11.GL_FOG, { GlStateManager.enableFog() }, { GlStateManager.disableFog() })
        syncBool(s.lighting, GL11.GL_LIGHTING, { GlStateManager.enableLighting() }, { GlStateManager.disableLighting() })
        syncBool(s.normalize, GL11.GL_NORMALIZE, { GlStateManager.enableNormalize() }, { GlStateManager.disableNormalize() })
        syncBool(s.colorMaterial, GL11.GL_COLOR_MATERIAL, { GlStateManager.enableColorMaterial() }, { GlStateManager.disableColorMaterial() })
        syncBool(s.rescaleNormal, GL12.GL_RESCALE_NORMAL, { GlStateManager.enableRescaleNormal() }, { GlStateManager.disableRescaleNormal() })
        syncBool(
            s.polygonOffsetFill, GL11.GL_POLYGON_OFFSET_FILL,
            { GlStateManager.enablePolygonOffset() },
            { GlStateManager.disablePolygonOffset() }
        )
        for (i in s.lights.indices) {
            val lightIndex = i
            syncBool(s.lights[i], GL11.GL_LIGHT0 + i, {
                GlStateManager.enableLight(lightIndex)
            }, {
                GlStateManager.disableLight(lightIndex)
            })
        }

        // Capabilities without GlStateManager enable/disable wrappers.
        setRaw(GL11.GL_STENCIL_TEST, s.stencilTest)
        setRaw(GL11.GL_LINE_SMOOTH, s.lineSmooth)
        setRaw(GL11.GL_POLYGON_OFFSET_LINE, s.polygonOffsetLine)

        // Cached parameters.
        GlStateManager.depthMask(s.depthMask)
        GL11.glDepthMask(s.depthMask)
        GlStateManager.depthFunc(s.depthFunc)
        GL11.glDepthFunc(s.depthFunc)
        GlStateManager.alphaFunc(s.alphaFunc, s.alphaRef)
        GL11.glAlphaFunc(s.alphaFunc, s.alphaRef)
        GlStateManager.tryBlendFuncSeparate(s.blendSrcRgb, s.blendDstRgb, s.blendSrcAlpha, s.blendDstAlpha)
        OpenGlHelper.glBlendFunc(s.blendSrcRgb, s.blendDstRgb, s.blendSrcAlpha, s.blendDstAlpha)

        GlStateManager.colorMask(s.colorMask[0], s.colorMask[1], s.colorMask[2], s.colorMask[3])
        GL11.glColorMask(s.colorMask[0], s.colorMask[1], s.colorMask[2], s.colorMask[3])
        GlStateManager.resetColor()
        GlStateManager.color(s.color[0], s.color[1], s.color[2], s.color[3])

        GlStateManager.shadeModel(s.shadeModel)
        GL11.glShadeModel(s.shadeModel)
        GlStateManager.cullFace(s.cullFace)
        GL11.glCullFace(s.cullFace)
        GlStateManager.doPolygonOffset(s.polygonOffsetFactor, s.polygonOffsetUnits)
        GL11.glPolygonOffset(s.polygonOffsetFactor, s.polygonOffsetUnits)

        // Non-cached parameters.
        GL11.glStencilFunc(s.stencilFunc, s.stencilRef, s.stencilMask)
        GL11.glStencilOp(s.stencilFail, s.stencilZFail, s.stencilZPass)
        GL11.glClearStencil(s.stencilClear)
        GL11.glLineWidth(s.lineWidth)
        GL11.glHint(GL11.GL_LINE_SMOOTH_HINT, s.lineSmoothHint)
        GL11.glPolygonMode(GL11.GL_FRONT, s.polygonMode[0])
        GL11.glPolygonMode(GL11.GL_BACK, s.polygonMode[1])
        GlStateManager.clearColor(s.clearColor[0], s.clearColor[1], s.clearColor[2], s.clearColor[3])
        GL11.glClearColor(s.clearColor[0], s.clearColor[1], s.clearColor[2], s.clearColor[3])
        GlStateManager.clearDepth(s.clearDepth.toDouble())
        GL11.glClearDepth(s.clearDepth.toDouble())

        // Texture units 0 (default) and 1 (lightmap), then the previously active unit.
        for (i in s.texEnabled.indices) {
            val glUnit = OpenGlHelper.defaultTexUnit + i
            forceActiveTexture(glUnit)
            syncBool(s.texEnabled[i], GL11.GL_TEXTURE_2D, { GlStateManager.enableTexture2D() }, { GlStateManager.disableTexture2D() })
            GlStateManager.bindTexture(s.texBindings[i])
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, s.texBindings[i])
        }
        forceActiveTexture(s.activeTexture)

        // VBO bindings and matrix/program modes.
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, s.arrayBuffer)
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, s.elementArrayBuffer)
        GlStateManager.matrixMode(s.matrixMode)
        if (GLContext.getCapabilities().OpenGL20) {
            GL20.glUseProgram(s.program)
        }
    }

    companion object {
        private const val GL_FRAMEBUFFER_BINDING = 36006 // GL_FRAMEBUFFER_BINDING_EXT / GL30
        private const val GL_RENDERBUFFER_BINDING = 36007 // 0x8CA7 GL_RENDERBUFFER_BINDING / GL_RENDERBUFFER_BINDING_EXT

        private val intBuf = BufferUtils.createIntBuffer(16)
        private val floatBuf = BufferUtils.createFloatBuffer(16)
        private val boolBuf = BufferUtils.createByteBuffer(16)

        private fun getInt(pname: Int): Int {
            intBuf.clear()
            GL11.glGetInteger(pname, intBuf)
            return intBuf.get(0)
        }

        private fun getInts(pname: Int, count: Int): IntArray {
            intBuf.clear()
            GL11.glGetInteger(pname, intBuf)
            return IntArray(count) { intBuf.get(it) }
        }

        private fun getFloat(pname: Int): Float {
            floatBuf.clear()
            GL11.glGetFloat(pname, floatBuf)
            return floatBuf.get(0)
        }

        private fun getFloats(pname: Int, count: Int): FloatArray {
            floatBuf.clear()
            GL11.glGetFloat(pname, floatBuf)
            return FloatArray(count) { floatBuf.get(it) }
        }

        private fun getBooleans(pname: Int, count: Int): BooleanArray {
            boolBuf.clear()
            GL11.glGetBoolean(pname, boolBuf)
            return BooleanArray(count) { boolBuf.get(it).toInt() != 0 }
        }

        private fun setRaw(cap: Int, enabled: Boolean) {
            if (enabled) GL11.glEnable(cap) else GL11.glDisable(cap)
        }

        private inline fun syncBool(enabled: Boolean, cap: Int, on: () -> Unit, off: () -> Unit) {
            if (enabled) on() else off() // GlStateManager cache becomes [enabled]
            setRaw(cap, enabled)         // actual GL state becomes [enabled] even if cache skipped
        }

        /** Forces both GlStateManager's activeTextureUnit cache and GL_ACTIVE_TEXTURE to [unit]. */
        private fun forceActiveTexture(unit: Int) {
            GlStateManager.setActiveTexture(unit) // updates GlStateManager cache (may skip)
            OpenGlHelper.setActiveTexture(unit)   // raw GL set of the same unit
        }

        fun capture(): GlState {
            val activeUnit = getInt(GL13.GL_ACTIVE_TEXTURE)
            val texEnabled = BooleanArray(2)
            val texBindings = IntArray(2)
            for (i in 0 until 2) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + i)
                texEnabled[i] = GL11.glIsEnabled(GL11.GL_TEXTURE_2D)
                texBindings[i] = getInt(GL11.GL_TEXTURE_BINDING_2D)
            }
            GL13.glActiveTexture(activeUnit)

            val colorMask = getBooleans(GL11.GL_COLOR_WRITEMASK, 4)
            return GlState(
                Snapshot(
                    framebuffer = if (OpenGlHelper.isFramebufferEnabled()) getInt(GL_FRAMEBUFFER_BINDING) else 0,
                    renderbuffer = if (OpenGlHelper.isFramebufferEnabled()) getInt(GL_RENDERBUFFER_BINDING) else 0,
                    viewport = getInts(GL11.GL_VIEWPORT, 4),
                    arrayBuffer = getInt(GL15.GL_ARRAY_BUFFER_BINDING),
                    elementArrayBuffer = getInt(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING),
                    activeTexture = activeUnit,
                    texEnabled = texEnabled,
                    texBindings = texBindings,
                    blend = GL11.glIsEnabled(GL11.GL_BLEND),
                    blendSrcRgb = getInt(GL14.GL_BLEND_SRC_RGB),
                    blendDstRgb = getInt(GL14.GL_BLEND_DST_RGB),
                    blendSrcAlpha = getInt(GL14.GL_BLEND_SRC_ALPHA),
                    blendDstAlpha = getInt(GL14.GL_BLEND_DST_ALPHA),
                    depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                    depthFunc = getInt(GL11.GL_DEPTH_FUNC),
                    depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                    cull = GL11.glIsEnabled(GL11.GL_CULL_FACE),
                    cullFace = getInt(GL11.GL_CULL_FACE_MODE),
                    alphaTest = GL11.glIsEnabled(GL11.GL_ALPHA_TEST),
                    alphaFunc = getInt(GL11.GL_ALPHA_TEST_FUNC),
                    alphaRef = getFloat(GL11.GL_ALPHA_TEST_REF),
                    lighting = GL11.glIsEnabled(GL11.GL_LIGHTING),
                    lights = BooleanArray(8) { GL11.glIsEnabled(GL11.GL_LIGHT0 + it) },
                    fog = GL11.glIsEnabled(GL11.GL_FOG),
                    normalize = GL11.glIsEnabled(GL11.GL_NORMALIZE),
                    colorMaterial = GL11.glIsEnabled(GL11.GL_COLOR_MATERIAL),
                    rescaleNormal = GL11.glIsEnabled(GL12.GL_RESCALE_NORMAL),
                    scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),
                    scissorBox = getInts(GL11.GL_SCISSOR_BOX, 4),
                    stencilTest = GL11.glIsEnabled(GL11.GL_STENCIL_TEST),
                    stencilFunc = getInt(GL11.GL_STENCIL_FUNC),
                    stencilRef = getInt(GL11.GL_STENCIL_REF),
                    stencilMask = getInt(GL11.GL_STENCIL_VALUE_MASK),
                    stencilFail = getInt(GL11.GL_STENCIL_FAIL),
                    stencilZFail = getInt(GL11.GL_STENCIL_PASS_DEPTH_FAIL),
                    stencilZPass = getInt(GL11.GL_STENCIL_PASS_DEPTH_PASS),
                    stencilClear = getInt(GL11.GL_STENCIL_CLEAR_VALUE),
                    colorMask = colorMask,
                    color = getFloats(GL11.GL_CURRENT_COLOR, 4),
                    shadeModel = getInt(GL11.GL_SHADE_MODEL),
                    lineWidth = getFloat(GL11.GL_LINE_WIDTH),
                    lineSmooth = GL11.glIsEnabled(GL11.GL_LINE_SMOOTH),
                    lineSmoothHint = getInt(GL11.GL_LINE_SMOOTH_HINT),
                    polygonMode = getInts(GL11.GL_POLYGON_MODE, 2),
                    polygonOffsetFill = GL11.glIsEnabled(GL11.GL_POLYGON_OFFSET_FILL),
                    polygonOffsetLine = GL11.glIsEnabled(GL11.GL_POLYGON_OFFSET_LINE),
                    polygonOffsetFactor = getFloat(GL11.GL_POLYGON_OFFSET_FACTOR),
                    polygonOffsetUnits = getFloat(GL11.GL_POLYGON_OFFSET_UNITS),
                    clearColor = getFloats(GL11.GL_COLOR_CLEAR_VALUE, 4),
                    clearDepth = getFloat(GL11.GL_DEPTH_CLEAR_VALUE),
                    program = if (GLContext.getCapabilities().OpenGL20) getInt(GL20.GL_CURRENT_PROGRAM) else 0,
                    matrixMode = getInt(GL11.GL_MATRIX_MODE)
                )
            )
        }
    }
}
