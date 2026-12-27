package org.oxygen.graphics.shaders

/** GLSL 120 SDF shader used by [org.oxygen.graphics.render2d.Renderer2D] for the shared Canvas2D batch. */
object UiShader {

    private val ATTRIBUTES = linkedMapOf(
        0 to "aPos",
        1 to "aLocal",
        2 to "aHalf",
        3 to "aShape",
        4 to "aUv",
        5 to "aColor",
        6 to "aColor2"
    )

    private val DEFINITION = ShaderManager.Definition(
        key = "ui_oxygen",
        vertexPath = "ui/ui_oxygen.vsh",
        fragmentPath = "ui/ui_oxygen.fsh",
        attributes = ATTRIBUTES,
        label = "ui_oxygen"
    )

    fun get(): GlShader? = ShaderManager.acquire(DEFINITION)

    fun release() = ShaderManager.release(DEFINITION.key)
}
