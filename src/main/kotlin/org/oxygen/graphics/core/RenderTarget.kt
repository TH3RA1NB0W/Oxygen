package org.oxygen.graphics.core

import net.minecraft.client.shader.Framebuffer
import org.lwjgl.opengl.GL11

/**
 * Offscreen color (optionally depth) render target built on Minecraft's Framebuffer helper.
 * Lives in graphics.core so later UI screens / effects can render to a texture without touching GL directly.
 */
class RenderTarget(width: Int, height: Int, useDepth: Boolean = false) {

    private var framebuffer = Framebuffer(maxOf(1, width), maxOf(1, height), useDepth)

    val width: Int get() = framebuffer.framebufferWidth
    val height: Int get() = framebuffer.framebufferHeight
    val textureId: Int get() = framebuffer.framebufferTexture

    fun bind(clear: Boolean = true, clearColor: Int = 0x00000000) {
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

    fun unbind() {
        framebuffer.unbindFramebuffer()
    }

    fun resize(newWidth: Int, newHeight: Int, useDepth: Boolean = false) {
        if (newWidth == framebuffer.framebufferWidth && newHeight == framebuffer.framebufferHeight) return
        runCatching { framebuffer.deleteFramebuffer() }
        framebuffer = Framebuffer(maxOf(1, newWidth), maxOf(1, newHeight), useDepth)
    }

    fun delete() {
        runCatching { framebuffer.deleteFramebuffer() }
    }
}
