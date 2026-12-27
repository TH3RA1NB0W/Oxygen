package org.oxygen.graphics.text.slug

import org.lwjgl.opengl.GLContext

/** GL 能力探测（仅在渲染线程、上下文有效时调用）。 */
object SlugCaps {

    class Caps(
        val floatTextures: Boolean,
        val framebuffer: Boolean,
        val rg: Boolean,
        val halfFloatPixel: Boolean
    )

    fun query(): Caps? {
        val caps = try {
            GLContext.getCapabilities()
        } catch (_: Throwable) {
            return null
        } ?: return null
        return Caps(
            floatTextures = caps.GL_ARB_texture_float,
            framebuffer = caps.OpenGL30 || caps.GL_ARB_framebuffer_object || caps.GL_EXT_framebuffer_object,
            rg = caps.GL_ARB_texture_rg,
            halfFloatPixel = caps.GL_ARB_half_float_pixel
        )
    }
}
