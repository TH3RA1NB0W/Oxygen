package org.oxygen.graphics.shaders

/** SLUG cache atlas raster shader used by [org.oxygen.graphics.text.slug.SlugCacheAtlas]. */
object SlugRasterShader {

    private val DEFINITION = ShaderManager.Definition(
        key = "font_slug_raster",
        vertexPath = "font/slug_raster.vsh",
        fragmentPath = "font/slug_raster.fsh",
        attributes = linkedMapOf(0 to "aPixelPos"),
        label = "slug_raster"
    )

    fun get(): GlShader? = ShaderManager.acquire(DEFINITION)

    fun release() = ShaderManager.release(DEFINITION.key)
}
