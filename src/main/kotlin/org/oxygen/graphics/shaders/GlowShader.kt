package org.oxygen.graphics.shaders

/** Entity outline glow composite shader used by [org.oxygen.graphics.render3d.effects.GlowEspRenderer]. */
object GlowShader {

    private val DEFINITION = ShaderManager.Definition(
        key = "glow_entity",
        vertexPath = "glow/overlay.vsh",
        fragmentPath = "glow/entity_glow.fsh",
        label = "glow_entity"
    )

    fun ensureLoaded(): Boolean = ShaderManager.acquire(DEFINITION) != null

    fun isLoaded(): Boolean = ShaderManager.isLoaded(DEFINITION.key)

    fun use(width: Int, height: Int, radius: Float, opacity: Float, rgb: Int): GlShader? {
        val shader = ShaderManager.acquire(DEFINITION) ?: return null
        shader.use()
        shader.uniform1i("mask", 0)
        shader.uniform2f("iResolution", width.toFloat(), height.toFloat())
        shader.uniform2f("texel", 1f / width.toFloat(), 1f / height.toFloat())
        shader.uniform3f(
            "tint",
            ((rgb shr 16) and 0xFF) / 255f,
            ((rgb shr 8) and 0xFF) / 255f,
            (rgb and 0xFF) / 255f
        )
        shader.uniform1f("radius", radius)
        shader.uniform1f("opacity", opacity)
        return shader
    }

    fun release() = ShaderManager.release(DEFINITION.key)
}
