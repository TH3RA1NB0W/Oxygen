package org.oxygen.graphics.render2d

import net.minecraft.client.gui.ScaledResolution
import org.oxygen.graphics.core.ColorUtil
import org.oxygen.graphics.core.RectF

/**
 * High-level recording API for OxygenGraphics 2D.
 *
 * Coordinates follow the existing 1920x1080 virtual canvas convention (same as FlatUi): a screen calls
 * [begin] with the current [ScaledResolution], records commands in virtual units, then calls [flush].
 * Nothing touches GL directly; [Renderer2D] owns batching and state.
 */
class Canvas2D(val renderer: Renderer2D = Renderer2D()) {

    val queue = LayerQueue2D()
    private val scissorStack = ArrayList<RectF?>()
    private var currentScissor: RectF? = null

    var frame: Renderer2D.Frame? = null
        private set

    fun begin(sr: ScaledResolution) {
        queue.clear()
        queue.layer = UiLayer.CONTENT
        scissorStack.clear()
        currentScissor = null
        frame = renderer.begin(sr)
    }

    /** Submits recorded commands (ordered by layer, sequence) and clears the queue. */
    fun flush() {
        val f = frame ?: return
        if (queue.isEmpty) return
        val sorted = queue.sortedEntries()
        queue.clear()
        renderer.draw(sorted, f)
    }

    fun end() {
        frame = null
    }

    // ---------------------------------------------------------------- layers & clipping

    fun setLayer(layer: Int) {
        queue.layer = layer
    }

    /** Pushes a virtual-unit clip rectangle; intersecting with the parent clip. */
    fun pushScissor(x: Float, y: Float, w: Float, h: Float) {
        val rect = RectF(x, y, w, h)
        val parent = scissorStack.lastOrNull()
        val next: RectF = when {
            parent == null -> rect
            parent.isEmpty || rect.isEmpty -> RectF.EMPTY
            else -> parent.intersect(rect) ?: RectF.EMPTY
        }
        scissorStack.add(next)
        currentScissor = next
    }

    fun popScissor() {
        if (scissorStack.isNotEmpty()) scissorStack.removeAt(scissorStack.size - 1)
        currentScissor = scissorStack.lastOrNull()
    }

    fun clearScissor() {
        scissorStack.clear()
        currentScissor = null
    }

    // ---------------------------------------------------------------- primitives

    fun roundRect(x: Float, y: Float, w: Float, h: Float, radius: Float, color: Int) {
        if (w <= 0f || h <= 0f || ColorUtil.alphaOf(color) == 0) return
        queue.add(currentScissor, Render2DCommand.RoundRect(RectF(x, y, w, h), radius, color))
    }

    fun rect(x: Float, y: Float, w: Float, h: Float, color: Int) = roundRect(x, y, w, h, 0f, color)

    fun outline(x: Float, y: Float, w: Float, h: Float, radius: Float, color: Int, thickness: Float) {
        if (w <= 0f || h <= 0f || thickness <= 0f || ColorUtil.alphaOf(color) == 0) return
        queue.add(currentScissor, Render2DCommand.Outline(RectF(x, y, w, h), radius, color, thickness))
    }

    fun shadow(
        x: Float, y: Float, w: Float, h: Float, radius: Float, color: Int,
        blur: Float, offsetY: Float = 0f
    ) {
        if (w <= 0f || h <= 0f || ColorUtil.alphaOf(color) == 0) return
        queue.add(currentScissor, Render2DCommand.Shadow(RectF(x, y, w, h), radius, color, blur, offsetY))
    }

    fun horizontalGradient(x: Float, y: Float, w: Float, h: Float, radius: Float, start: Int, end: Int) {
        if (w <= 0f || h <= 0f) return
        queue.add(currentScissor, Render2DCommand.Gradient(RectF(x, y, w, h), radius, start, end, false))
    }

    fun verticalGradient(x: Float, y: Float, w: Float, h: Float, radius: Float, top: Int, bottom: Int) {
        if (w <= 0f || h <= 0f) return
        queue.add(currentScissor, Render2DCommand.Gradient(RectF(x, y, w, h), radius, top, bottom, true))
    }

    fun circle(centerX: Float, centerY: Float, radius: Float, color: Int) {
        if (radius <= 0f) return
        roundRect(centerX - radius, centerY - radius, radius * 2f, radius * 2f, radius, color)
    }

    fun circleOutline(centerX: Float, centerY: Float, radius: Float, color: Int, thickness: Float) {
        if (radius <= 0f) return
        outline(centerX - radius, centerY - radius, radius * 2f, radius * 2f, radius, color, thickness)
    }

    fun texture(
        x: Float, y: Float, w: Float, h: Float, radius: Float,
        u0: Float, v0: Float, u1: Float, v1: Float,
        textureId: Int, color: Int = 0xFFFFFFFF.toInt()
    ) {
        if (w <= 0f || h <= 0f || textureId == 0) return
        queue.add(
            currentScissor,
            Render2DCommand.Texture(RectF(x, y, w, h), radius, u0, v0, u1, v1, textureId, color)
        )
    }

    /**
     * Records a union outer glow for [count] rectangles packed as (x, y, w, h) in virtual units.
     * Optional [segmentColors] packs per-segment (r, g, b, a) in 0..1; falls back to [color].
     * The quad covers the union bounds padded by 1.5 * [blur] (sigmoid falloff is ~0.02 at blur).
     */
    fun segmentedShadow(
        rects: FloatArray,
        count: Int,
        blur: Float,
        color: Int,
        segmentColors: FloatArray? = null
    ) {
        val n = minOf(count, rects.size / 4, 32)
        if (n <= 0 || blur <= 0f || ColorUtil.alphaOf(color) == 0) return
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            val j = i * 4
            val x = rects[j]
            val y = rects[j + 1]
            val w = maxOf(0f, rects[j + 2])
            val h = maxOf(0f, rects[j + 3])
            minX = minOf(minX, x)
            minY = minOf(minY, y)
            maxX = maxOf(maxX, x + w)
            maxY = maxOf(maxY, y + h)
        }
        if (!minX.isFinite() || !minY.isFinite() || maxX <= minX || maxY <= minY) return
        val pad = blur * 1.5f
        val bounds = RectF(minX - pad, minY - pad, maxX - minX + pad * 2f, maxY - minY + pad * 2f)
        queue.add(currentScissor, Render2DCommand.SegmentedShadow(bounds, color, blur, rects, segmentColors, n))
    }

    /**
     * Draws text using the legacy SLUG font pipeline through TextBridge.
     * [x]/[y] follow FlatUi.drawText semantics: x is the left (or center when [centered]) edge,
     * y is the vertical center of the text line.
     */
    fun text(
        x: Float, y: Float, text: String, baseSize: Int, color: Int,
        centered: Boolean = false, tracking: Float = 0f, font: String = "",
        shadow: Boolean = false,
        glowRadius: Float = 0f, glowPasses: Int = 1
    ) {
        if (text.isEmpty()) return
        queue.add(
            currentScissor,
            Render2DCommand.Text(
                RectF(x, y, 0f, 0f), x, y, text, baseSize, color, centered, tracking, font, shadow,
                glowRadius, glowPasses
            )
        )
    }

    /** Convenience: [x] is the horizontal center of the text, [y] the vertical center. */
    fun textCentered(centerX: Float, y: Float, text: String, baseSize: Int, color: Int, tracking: Float = 0f) =
        text(centerX, y, text, baseSize, color, centered = true, tracking = tracking)
}
