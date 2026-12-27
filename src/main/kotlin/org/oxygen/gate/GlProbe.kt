package org.oxygen.gate

import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GLContext

/**
 * Phase 0 OpenGL capability probe; read-only, no GL state changes. Startup entry removed — call [run] manually if needed.
 */
object GlProbe {

    fun run() {
        // Drain any pre-existing error so the reported state belongs to the probe itself.
        while (GL11.glGetError() != GL11.GL_NO_ERROR) {
        }
        val caps = GLContext.getCapabilities()
        val vendor = GL11.glGetString(GL11.GL_VENDOR) ?: "unknown"
        val renderer = GL11.glGetString(GL11.GL_RENDERER) ?: "unknown"
        val version = GL11.glGetString(GL11.GL_VERSION) ?: "unknown"
        val glsl = GL11.glGetString(GL20.GL_SHADING_LANGUAGE_VERSION) ?: "unknown"

        println("[GlProbe] vendor=$vendor")
        println("[GlProbe] renderer=$renderer")
        println("[GlProbe] version=$version")
        println("[GlProbe] glsl=$glsl")
        println(
            "[GlProbe] versions opengl20=${caps.OpenGL20} opengl21=${caps.OpenGL21} opengl30=${caps.OpenGL30} opengl33=${caps.OpenGL33}"
        )
        println(
            "[GlProbe] features fboArb=${caps.GL_ARB_framebuffer_object} fboExt=${caps.GL_EXT_framebuffer_object} " +
                "fboBlit=${caps.GL_EXT_framebuffer_blit} msaa=${caps.GL_EXT_framebuffer_multisample} " +
                "instancedArb=${caps.GL_ARB_instanced_arrays} instancedExt=${caps.GL_EXT_draw_instanced} " +
                "vbo=${caps.GL_ARB_vertex_buffer_object} pbo=${caps.GL_ARB_pixel_buffer_object} " +
                "shaderObjects=${caps.GL_ARB_shader_objects} npot=${caps.GL_ARB_texture_non_power_of_two} " +
                "textureFloat=${caps.GL_ARB_texture_float} shaderLod=${caps.GL_ARB_shader_texture_lod}"
        )
        val maxTextureSize = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE)
        val maxTextureUnits = if (caps.OpenGL20) GL11.glGetInteger(GL20.GL_MAX_TEXTURE_IMAGE_UNITS) else -1
        val maxCombinedTextureUnits = if (caps.OpenGL20) GL11.glGetInteger(GL20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS) else -1
        val maxVertexAttribs = if (caps.OpenGL20) GL11.glGetInteger(GL20.GL_MAX_VERTEX_ATTRIBS) else -1
        val maxColorAttachments = if (caps.OpenGL30) GL11.glGetInteger(GL30.GL_MAX_COLOR_ATTACHMENTS) else -1
        val maxSamples = if (caps.OpenGL30) GL11.glGetInteger(GL30.GL_MAX_SAMPLES) else -1
        val maxRenderbufferSize = if (caps.OpenGL30) GL11.glGetInteger(GL30.GL_MAX_RENDERBUFFER_SIZE) else -1
        println(
            "[GlProbe] limits maxTextureSize=$maxTextureSize textureUnits=$maxTextureUnits " +
                "combinedTextureUnits=$maxCombinedTextureUnits vertexAttribs=$maxVertexAttribs " +
                "colorAttachments=$maxColorAttachments maxSamples=$maxSamples renderbufferSize=$maxRenderbufferSize"
        )
        println("[GlProbe] glError=${GL11.glGetError()}")
    }
}
