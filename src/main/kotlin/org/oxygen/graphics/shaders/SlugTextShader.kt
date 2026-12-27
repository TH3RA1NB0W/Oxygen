package org.oxygen.graphics.shaders

/** SLUG analytic text shader used by [org.oxygen.graphics.text.slug.SlugRenderer]. */
object SlugTextShader {

    private val ATTRIBUTES = linkedMapOf(
        0 to "aPos",
        1 to "aLocal",
        2 to "aInfo",
        3 to "aColor",
        4 to "aUv"
    )

    private val DEFINITION = ShaderManager.Definition(
        key = "font_slug_text",
        vertexPath = "font/slug_text.vsh",
        fragmentPath = "font/slug_text.fsh",
        attributes = ATTRIBUTES,
        label = "slug_text"
    )

    fun get(): GlShader? = ShaderManager.acquire(DEFINITION)

    fun release() = ShaderManager.release(DEFINITION.key)
}
