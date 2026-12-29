package org.oxygen.graphics.render3d

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.oxygen.graphics.shaders.GlShader
import org.oxygen.graphics.shaders.ShaderManager
import java.nio.ByteBuffer
import java.nio.FloatBuffer

/**
 * VBO + GLSL 120 draw path for the deferred 3D overlay pass that [WorldRenderer3D.flushDeferred]
 * runs after OptiFine's `Shaders.endRender()`. Because the program and vertex attributes are ours,
 * the draw is independent of the shaderpack's gbuffers programs and of the fixed-function matrix
 * stack. The caller is responsible for blend/depth/line state and for restoring them afterwards.
 */
internal object Overlay3DShader {

    private const val ATTR_POS = 0
    private const val ATTR_COLOR = 1

    private val DEFINITION = ShaderManager.Definition(
        key = "world3d_color",
        vertexPath = "world3d/color.vsh",
        fragmentPath = "world3d/color.fsh",
        attributes = mapOf(ATTR_POS to "aPos", ATTR_COLOR to "aColor"),
        label = "world3d color"
    )

    private var vbo = 0
    private var staging: ByteBuffer? = null
    private var previousProgram = 0

    fun ensureLoaded(): Boolean = ShaderManager.acquire(DEFINITION) != null

    fun begin(proj: FloatBuffer, modelView: FloatBuffer): GlShader? {
        val shader = ShaderManager.acquire(DEFINITION) ?: return null
        previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
        shader.use()
        proj.position(0)
        shader.uniformMatrix4("uProj", false, proj)
        modelView.position(0)
        shader.uniformMatrix4("uModelView", false, modelView)
        return shader
    }

    /** Uploads [mesh] into the shared VBO and draws it with [mode] using the program bound in [begin]. */
    fun draw(mesh: MeshBuilder, mode: Int): Boolean {
        val count = mesh.vertexCount
        if (count <= 0) return false
        val floats = count * MeshBuilder.STRIDE
        val bytes = floats * 4
        val buf = ensureStaging(bytes)
        val view = buf.asFloatBuffer()
        view.clear()
        view.put(mesh.rawData, 0, floats)
        view.flip()

        val buffer = ensureVbo()
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer)
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, view, GL15.GL_STREAM_DRAW)
        GL20.glEnableVertexAttribArray(ATTR_POS)
        GL20.glEnableVertexAttribArray(ATTR_COLOR)
        GL20.glVertexAttribPointer(
            ATTR_POS, 3, GL11.GL_FLOAT, false, MeshBuilder.BYTES_PER_VERTEX, 0L
        )
        GL20.glVertexAttribPointer(
            ATTR_COLOR, 4, GL11.GL_FLOAT, false, MeshBuilder.BYTES_PER_VERTEX, 3L * 4L
        )
        GL11.glDrawArrays(mode, 0, count)
        return true
    }

    /** Unbinds attributes, restores the caller's array-buffer binding and the program bound before [begin]. */
    fun end(prevArrayBuffer: Int) {
        GL20.glDisableVertexAttribArray(ATTR_POS)
        GL20.glDisableVertexAttribArray(ATTR_COLOR)
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevArrayBuffer)
        GL20.glUseProgram(previousProgram)
    }

    private fun ensureVbo(): Int {
        if (vbo == 0) {
            vbo = GL15.glGenBuffers()
        }
        return vbo
    }

    private fun ensureStaging(bytes: Int): ByteBuffer {
        val current = staging
        if (current != null && current.capacity() >= bytes) return current
        var capacity = 4096
        while (capacity < bytes) capacity = capacity shl 1
        val created = BufferUtils.createByteBuffer(capacity)
        staging = created
        return created
    }
}
