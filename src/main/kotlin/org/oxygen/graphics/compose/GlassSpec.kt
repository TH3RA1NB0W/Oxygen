package org.oxygen.graphics.compose

/**
 * Layered glass surface painted by [NodeLayout] with Canvas2D SDF primitives: optional cool ambient
 * glow, vertical tint gradient, top specular bevel band, inset refraction hairline, and outer rim.
 * Colors are scaled by the node's composed alpha at draw time.
 */
data class GlassSpec(
    val topColor: Int,
    val bottomColor: Int = topColor,
    val borderColor: Int,
    val rimHighlight: Int = 0x38FFFFFF,
    val innerLineColor: Int = 0x0EFFFFFF,
    val bevelHeight: Float = 7f,
    val glowColor: Int = 0,
    val glowBlur: Float = 20f,
    val glowOffsetY: Float = 2f,
    val hoverTint: Int = 0x0EFFFFFF,
    val borderThickness: Float = 1.2f,
    val accentBarColor: Int = 0,
    /**
     * Hover-state surface. `0` keeps [topColor]/[bottomColor]; otherwise the body gradient is
     * blended towards these colors while the pointer is over the node. Light themes need this
     * because a white overlay on an already white surface is invisible.
     */
    val hoverTopColor: Int = 0,
    val hoverBottomColor: Int = 0,
    /** Hover-state outline; `0` keeps [borderColor]. */
    val hoverBorderColor: Int = 0,
    /** Hover-state ambient glow; `0` disables the glow. */
    val hoverGlowColor: Int = 0,
    val hoverGlowBlur: Float = 12f
) {
    /** True when the spec defines a dedicated hover surface (surface/border) instead of a flat wash. */
    fun hasHoverSurface(): Boolean = hoverTopColor != 0 || hoverBottomColor != 0 || hoverBorderColor != 0
}
