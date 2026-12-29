package org.oxygen.graphics.render2d

import org.oxygen.graphics.core.RectF

/** Layer constants shared by Canvas2D / LayerQueue2D (stride 100, relative offsets clamped to +-99). */
object UiLayer {
    const val BACKGROUND = 0
    const val CHROME = 100
    const val CONTENT = 200
    const val FLOATING = 300
    const val POPUP = 400
    const val OVERLAY = 500

    fun withOffset(layer: Int, offset: Int): Int = layer + offset.coerceIn(-99, 99)
}

/**
 * Immutable 2D draw command. Coordinates are virtual canvas units (1920x1080 by convention),
 * colors are non-premultiplied ARGB.
 */
sealed interface Render2DCommand {
    val bounds: RectF

    data class RoundRect(override val bounds: RectF, val radius: Float, val color: Int) : Render2DCommand

    data class Outline(
        override val bounds: RectF,
        val radius: Float,
        val color: Int,
        val thickness: Float
    ) : Render2DCommand

    data class Shadow(
        override val bounds: RectF,
        val radius: Float,
        val color: Int,
        val blur: Float,
        val offsetY: Float
    ) : Render2DCommand

    /**
     * Union outer glow of multiple rectangles (module list rows): one quad, analytic sigmoid falloff
     * in the fragment shader, no overlapping row shadows and no offscreen FBO.
     * [segmentRects] / [segmentColors] are packed as (x, y, w, h) and (r, g, b, a) in 0..1.
     */
    data class SegmentedShadow(
        override val bounds: RectF,
        val color: Int,
        val blur: Float,
        val segmentRects: FloatArray,
        val segmentColors: FloatArray?,
        val count: Int
    ) : Render2DCommand

    data class Gradient(
        override val bounds: RectF,
        val radius: Float,
        val startColor: Int,
        val endColor: Int,
        val vertical: Boolean
    ) : Render2DCommand

    data class Texture(
        override val bounds: RectF,
        val radius: Float,
        val u0: Float,
        val v0: Float,
        val u1: Float,
        val v1: Float,
        val textureId: Int,
        val color: Int = 0xFFFFFFFF.toInt()
    ) : Render2DCommand

    data class Text(
        override val bounds: RectF,
        val x: Float,
        val y: Float,
        val text: String,
        val baseSize: Int,
        val color: Int,
        val centered: Boolean = false,
        val tracking: Float = 0f,
        /** Empty means the default UI font; otherwise a named font such as `icons.ttf`. */
        val fontName: String = "",
        /** Draws a 0.5px drop shadow (OFontRenderer.drawStringWithShadow semantics). */
        val shadow: Boolean = false,
        /** Outer-glow blur radius in virtual canvas units; 0 disables the glow pass. */
        val glowRadius: Float = 0f,
        /** Number of stacked glow passes behind the crisp glyphs (1..5). */
        val glowPasses: Int = 1
    ) : Render2DCommand
}
