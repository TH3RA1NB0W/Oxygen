package org.oxygen.graphics.core

import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.shader.Framebuffer
import org.lwjgl.opengl.GL11

/**
 * Offscreen color (optionally depth) render target built on Minecraft's Framebuffer helper.
 * Lives in graphics.core so later UI screens / effects can render to a texture without touching GL directly.
 *
 * [bind] remembers the caller's framebuffer and viewport, so [unbind] returns to that target instead of
 * blindly binding framebuffer 0 / the main framebuffer (nested targets keep working). Use the returned
 * [width]/[height] for viewport math; the target never resizes itself implicitly.
 */
class RenderTarget(width: Int, height: Int, useDepth: Boolean = false) {

    private var framebuffer = Framebuffer(maxOf(1, width), maxOf(1, height), useDepth)
    private var depthEnabled = useDepth

    private var bound = false
    private var previousFramebuffer = 0
    private val previousViewport = IntArray(4)
    private val intScratch = org.lwjgl.BufferUtils.createIntBuffer(16)

    val width: Int get() = framebuffer.framebufferWidth
    val height: Int get() = framebuffer.framebufferHeight
    val textureId: Int get() = framebuffer.framebufferTexture
    val usesDepth: Boolean get() = depthEnabled

    fun bind(clear: Boolean = true, clearColor: Int = 0x00000000) {
        if (!bound) {
            previousFramebuffer = if (OpenGlHelper.isFramebufferEnabled()) queryInt(GL_FRAMEBUFFER_BINDING) else 0
            intScratch.clear()
            GL11.glGetInteger(GL11.GL_VIEWPORT, intScratch)
            for (i in 0 until 4) previousViewport[i] = intScratch.get(i)
            bound = true
        }
        if (clear) {
            framebuffer.setFramebufferColor(
                ColorUtil.redOf(clearColor) / 255f,
                ColorUtil.greenOf(clearColor) / 255f,
                ColorUtil.blueOf(clearColor) / 255f,
                ColorUtil.alphaOf(clearColor) / 255f
            )
            framebuffer.framebufferClear()
        }
        framebuffer.bindFramebuffer(true)
        GL11.glViewport(0, 0, framebuffer.framebufferWidth, framebuffer.framebufferHeight)
    }

    /** Restores the framebuffer/viewport that was bound before the matching [bind]. */
    fun unbind() {
        if (!bound) return
        bound = false
        if (OpenGlHelper.isFramebufferEnabled()) {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, previousFramebuffer)
        }
        GL11.glViewport(
            previousViewport[0], previousViewport[1],
            previousViewport[2], previousViewport[3]
        )
    }

    /**
     * Recreates the target at a new size. [newUseDepth] defaults to the current depth setting so a
     * plain resize keeps the depth attachment mode. No-op when size and depth mode are unchanged.
     */
    @JvmOverloads
    fun resize(newWidth: Int, newHeight: Int, newUseDepth: Boolean = depthEnabled) {
        val w = maxOf(1, newWidth)
        val h = maxOf(1, newHeight)
        if (w == framebuffer.framebufferWidth && h == framebuffer.framebufferHeight && newUseDepth == depthEnabled) return
        if (bound) unbind()
        runCatching { framebuffer.deleteFramebuffer() }
        depthEnabled = newUseDepth
        framebuffer = Framebuffer(w, h, depthEnabled)
    }

    fun delete() {
        bound = false
        runCatching { framebuffer.deleteFramebuffer() }
    }

    private fun queryInt(pname: Int): Int {
        intScratch.clear()
        GL11.glGetInteger(pname, intScratch)
        return intScratch.get(0)
    }

    private companion object {
        const val GL_FRAMEBUFFER_BINDING = 36006
    }
}
