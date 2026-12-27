package org.oxygen.graphics.shaders

import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL20
import org.oxygen.utils.Assets
import java.nio.FloatBuffer

/** Small GLSL shader wrapper with cached uniform locations and explicit error logging. */
class GlShader private constructor(val programId: Int, val label: String) {

    private val uniformCache = HashMap<String, Int>()

    fun use() {
        GL20.glUseProgram(programId)
    }

    fun stop() {
        GL20.glUseProgram(0)
    }

    fun uniformLocation(name: String): Int =
        uniformCache.getOrPut(name) { GL20.glGetUniformLocation(programId, name) }

    fun uniform1i(name: String, value: Int) {
        val loc = uniformLocation(name)
        if (loc >= 0) GL20.glUniform1i(loc, value)
    }

    fun uniform1f(name: String, value: Float) {
        val loc = uniformLocation(name)
        if (loc >= 0) GL20.glUniform1f(loc, value)
    }

    fun uniform2f(name: String, x: Float, y: Float) {
        val loc = uniformLocation(name)
        if (loc >= 0) GL20.glUniform2f(loc, x, y)
    }

    fun uniform3f(name: String, x: Float, y: Float, z: Float) {
        val loc = uniformLocation(name)
        if (loc >= 0) GL20.glUniform3f(loc, x, y, z)
    }

    fun uniform4f(name: String, x: Float, y: Float, z: Float, w: Float) {
        val loc = uniformLocation(name)
        if (loc >= 0) GL20.glUniform4f(loc, x, y, z, w)
    }

    fun uniform4(name: String, values: FloatBuffer) {
        val loc = uniformLocation(name)
        if (loc >= 0) GL20.glUniform4(loc, values)
    }

    fun uniformMatrix4(name: String, transpose: Boolean, values: FloatBuffer) {
        val loc = uniformLocation(name)
        if (loc >= 0) GL20.glUniformMatrix4(loc, transpose, values)
    }

    fun delete() {
        GL20.glDeleteProgram(programId)
    }

    companion object {
        private const val TAG = "[OxygenGraphics]"

        /**
         * Compiles and links a vertex/fragment shader. Attribute locations are bound before link.
         * Returns null (and logs the full info log) on any failure; callers must have a fallback path.
         */
        fun compile(
            vertexSource: String,
            fragmentSource: String,
            attributes: Map<Int, String> = emptyMap(),
            label: String = "shader"
        ): GlShader? {
            val vertex = compileStage(GL20.GL_VERTEX_SHADER, vertexSource, "$label vertex") ?: return null
            val fragment = compileStage(GL20.GL_FRAGMENT_SHADER, fragmentSource, "$label fragment")
            if (fragment == null) {
                GL20.glDeleteShader(vertex)
                return null
            }
            var program = 0
            try {
                program = GL20.glCreateProgram()
                if (program == 0) {
                    System.err.println("$TAG $label: glCreateProgram returned 0")
                    return null
                }
                GL20.glAttachShader(program, vertex)
                GL20.glAttachShader(program, fragment)
                for ((location, name) in attributes) {
                    GL20.glBindAttribLocation(program, location, name)
                }
                GL20.glLinkProgram(program)
                val linked = GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) != 0
                if (!linked) {
                    System.err.println("$TAG $label: link failed:\n${GL20.glGetProgramInfoLog(program, 8192)}")
                    GL20.glDeleteProgram(program)
                    return null
                }
                return GlShader(program, label)
            } catch (t: Throwable) {
                System.err.println("$TAG $label: link crashed: ${t.javaClass.name}: ${t.message}")
                if (program != 0) runCatching { GL20.glDeleteProgram(program) }
                return null
            } finally {
                GL20.glDeleteShader(vertex)
                GL20.glDeleteShader(fragment)
            }
        }

        private fun compileStage(type: Int, source: String, label: String): Int? {
            val shader = GL20.glCreateShader(type)
            if (shader == 0) {
                System.err.println("$TAG $label: glCreateShader returned 0")
                return null
            }
            GL20.glShaderSource(shader, source)
            GL20.glCompileShader(shader)
            val compiled = GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != 0
            if (!compiled) {
                System.err.println("$TAG $label: compile failed:\n${GL20.glGetShaderInfoLog(shader, 8192)}")
                runCatching { GL20.glDeleteShader(shader) }
                return null
            }
            // Clear any stale GL error produced by the driver while compiling.
            while (GL11.glGetError() != GL11.GL_NO_ERROR) {
            }
            return shader
        }
    }
}

/** Loads shader sources from /assets/oxygen/shaders as UTF-8 and compiles them. */
object ShaderLoader {
    private const val ROOT = "shaders/"

    fun read(path: String): String {
        val stream = Assets.stream(ROOT + path)
            ?: throw IllegalStateException("Shader resource not found: $ROOT$path")
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    fun load(
        vertexPath: String,
        fragmentPath: String,
        attributes: Map<Int, String> = emptyMap(),
        label: String = vertexPath
    ): GlShader? {
        return try {
            GlShader.compile(read(vertexPath), read(fragmentPath), attributes, label)
        } catch (t: Throwable) {
            System.err.println("[OxygenGraphics] $label: failed to load shader sources: ${t.message}")
            null
        }
    }
}
