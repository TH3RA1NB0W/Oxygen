package org.oxygen.graphics.shaders

/** Backdrop blur programs (Jello single-pass and Kawase down/up) used by [org.oxygen.graphics.effects.BlurEngine]. */
object BlurShader {

    private const val VERTEX = "blur/overlay.vsh"

    private val JELLO = ShaderManager.Definition("blur_jello", VERTEX, "blur/jello_blur.fsh", label = "blur_jello")
    private val KAWASE_DOWN = ShaderManager.Definition("blur_kawase_down", VERTEX, "blur/kawase_down.fsh", label = "blur_kawase_down")
    private val KAWASE_UP = ShaderManager.Definition("blur_kawase_up", VERTEX, "blur/kawase_up.fsh", label = "blur_kawase_up")

    fun ensureLoaded(): Boolean =
        ShaderManager.acquire(JELLO) != null &&
                ShaderManager.acquire(KAWASE_DOWN) != null &&
                ShaderManager.acquire(KAWASE_UP) != null

    fun isLoaded(): Boolean =
        ShaderManager.isLoaded(JELLO.key) &&
                ShaderManager.isLoaded(KAWASE_DOWN.key) &&
                ShaderManager.isLoaded(KAWASE_UP.key)

    fun useJello(
        targetWidth: Int,
        targetHeight: Int,
        texelWidth: Float,
        texelHeight: Float,
        dirX: Float,
        dirY: Float,
        radius: Float
    ): GlShader? {
        val shader = ShaderManager.acquire(JELLO) ?: return null
        shader.use()
        shader.uniform1i("inTexture", 0)
        shader.uniform2f("iResolution", targetWidth.toFloat(), targetHeight.toFloat())
        shader.uniform2f("uTexel", texelWidth, texelHeight)
        shader.uniform2f("uDir", dirX, dirY)
        shader.uniform1f("uRadius", radius)
        return shader
    }

    fun useKawaseDown(targetWidth: Int, targetHeight: Int, offset: Float): GlShader? =
        useKawase(KAWASE_DOWN, targetWidth, targetHeight, offset)

    fun useKawaseUp(targetWidth: Int, targetHeight: Int, offset: Float): GlShader? =
        useKawase(KAWASE_UP, targetWidth, targetHeight, offset)

    private fun useKawase(
        definition: ShaderManager.Definition,
        targetWidth: Int,
        targetHeight: Int,
        offset: Float
    ): GlShader? {
        val shader = ShaderManager.acquire(definition) ?: return null
        shader.use()
        shader.uniform1i("inTexture", 0)
        shader.uniform1i("check", 0)
        shader.uniform2f("offset", offset, offset)
        shader.uniform2f("halfpixel", 1.0f / targetWidth.toFloat(), 1.0f / targetHeight.toFloat())
        shader.uniform2f("iResolution", targetWidth.toFloat(), targetHeight.toFloat())
        return shader
    }

    fun release() {
        ShaderManager.release(JELLO.key)
        ShaderManager.release(KAWASE_DOWN.key)
        ShaderManager.release(KAWASE_UP.key)
    }
}
