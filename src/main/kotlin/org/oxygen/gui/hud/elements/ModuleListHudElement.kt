package org.oxygen.gui.hud.elements

import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import org.lwjgl.opengl.GL11
import org.oxygen.Oxygen
import org.oxygen.graphics.text.OFontRenderer
import org.oxygen.gui.hud.HudElement
import org.oxygen.managers.HudManager
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.utils.render.RenderUtil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

import org.oxygen.graphics.core.ColorUtil
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render2d.Renderer2D

object ModuleListHudElement : HudElement("modulelist", "ModuleList", 0f, 2f) {

    private const val ROW_H = 16f
        private const val TEXT_SIZE = 23
        private const val PADDING_LEFT = 4.75f
        private const val PADDING_RIGHT = 3.75f
        private const val VALUE_GAP = 2.75f
        private const val LINE_W = 0.5f
        private const val LINE_GLOW = 2f
        private const val LINE_GLOW_ALPHA = 0.16f

        private const val SLIDE_DISTANCE = 13.5f

        private const val ANIM_SPEED = 12f

        private const val SETTLED = 0.999f

        private const val TINT_BLUR = 0x9E252229.toInt()

        private const val BG_NO_BLUR_RGB = 0xFF0F0C12.toInt()
        private const val BG_NO_BLUR_ALPHA = 0.62f

        private const val TEXT_NAME = 0xFFFFFFFF.toInt()
        private const val TEXT_VALUE = 0xFFB4B4B4.toInt()

        private const val ACCENT_LINE = 0xFFFFFFFF.toInt()

        // Epsilon parity: default GlowSize 8 * 1.5 = 12 (Epsilon shadowBlur=12), full shadow alpha.
        private const val GLOW_EDGE = 1.0f
    private const val GLOW_SCALE = 1.5f

    private val glowCanvas = Canvas2D(Renderer2D())

    private data class RowSpec(
        val text: String,
        val name: String,
        val displayName: String?,
        val nameW: Float,
        val valueW: Float,
        val bgWidth: Float
    )

    private class ModListRow(val text: String) {
        var name = ""
        var displayName: String? = null
        var nameW = 0f
        var valueW = 0f
        var bgWidth = 0f

        var progress = 0f

        var order = -1
    }

    private val rows = LinkedHashMap<String, ModListRow>()
    private var lastFrameNanos = 0L
    private var displayMaxWidth = 0f

    override fun render(sr: ScaledResolution): Boolean {
        val font = Oxygen.fontmanager.font(TEXT_SIZE)
        val textH = font.getHeight().toFloat()

        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos) / 1e9f).coerceIn(0f, 0.1f)
        lastFrameNanos = now
        val t = 1f - exp(-dt * ANIM_SPEED)

        val target = Oxygen.moduleManager.getEnableMods()
            .filter { !isBlacklisted(it) }
            .map { specOf(it, font) }
            .sortedByDescending { it.bgWidth }
        val targetSet = HashSet<String>(target.size)
        target.forEach { targetSet.add(it.text) }

        val iterator = rows.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in targetSet) {
                entry.value.progress -= entry.value.progress * t
                if (entry.value.progress < 0.02f) {
                    iterator.remove()
                }
            }
        }
        target.forEach { spec ->
            val state = rows.getOrPut(spec.text) { ModListRow(spec.text) }
            state.name = spec.name
            state.displayName = spec.displayName
            state.nameW = spec.nameW
            state.valueW = spec.valueW
            state.bgWidth = spec.bgWidth
            state.progress += (1f - state.progress) * t
        }
        if (rows.isEmpty()) {
            setSize(0f, 0f)
            return false
        }

        val ordered = ArrayList<ModListRow>(rows.size)
        target.forEach { spec -> rows[spec.text]?.let { ordered.add(it) } }
        rows.values.filter { it.text !in targetSet }
            .sortedBy { it.order }
            .forEach { row ->
                val index = if (row.order < 0) ordered.size else row.order.coerceIn(0, ordered.size)
                ordered.add(index, row)
            }
        ordered.forEachIndexed { index, row -> row.order = index }

        val exitMax = rows.values.filter { it.text !in targetSet }.maxOfOrNull { it.bgWidth } ?: 0f
        val targetMaxWidth = max(target.maxOfOrNull { it.bgWidth } ?: 0f, exitMax)
        displayMaxWidth += (targetMaxWidth - displayMaxWidth) * t

        var totalHeight = 0f
        ordered.forEach { totalHeight += ROW_H * it.progress }

        setSize(displayMaxWidth + LINE_W, totalHeight)
        if (!placed) {
            applyLayout(HudElement.AnchorH.Right, HudElement.AnchorV.Top, 0f, 2f)
            updatePosition(sr)
        } else {
            updatePosition(sr)
        }

        val factorY = mc.displayHeight.toFloat() / sr.scaledHeight.coerceAtLeast(1)
        val basePx = (y * factorY).roundToInt()
        val bounds = FloatArray(ordered.size + 1)
        bounds[0] = basePx / factorY
        var cum = 0f
        ordered.forEachIndexed { index, row ->
            cum += ROW_H * row.progress
            bounds[index + 1] = (basePx + (cum * factorY).roundToInt()) / factorY
        }
        val lineHeight = bounds[ordered.size] - bounds[0]

        val useBlur = HudManager.blur && BlurEngine.isAvailable()
        val glowSpec = if (HudManager.glow) BlurEngine.glow else null
        val glowOn = glowSpec != null && glowSpec.size > 0f && glowSpec.opacity > 0f
        val rightEdge = x + displayMaxWidth

        // Epsilon draws the shadow before the row backgrounds so the dist=0 edge is covered by
        // the panels; keep that order so the boundary shows neither a hairline nor a gap.
        if (glowOn) {
            drawStaircaseGlow(ordered, bounds, rightEdge, sr)
        }

        if (useBlur) {
            ordered.forEachIndexed { index, row ->
                val top = bounds[index]
                val bottom = bounds[index + 1]
                val h = bottom - top
                if (h <= 0f) return@forEachIndexed
                val p = row.progress
                val slide = (1f - p) * SLIDE_DISTANCE
                val bgX = rightEdge + slide - row.bgWidth
                val bgRight = minOf(rightEdge, bgX + row.bgWidth)
                if (bgRight <= bgX) return@forEachIndexed
                BlurEngine.panel(bgX, top, bgRight - bgX, h)
                    .tint(TINT_BLUR)
                    .noGlow()
                    .draw()
            }
        }

        GlStateManager.disableDepth()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        try {
            if (!useBlur) {
                ordered.forEachIndexed { index, row ->
                    val top = bounds[index]
                    val bottom = bounds[index + 1]
                    val h = bottom - top
                    if (h <= 0.001f) return@forEachIndexed
                    val p = row.progress
                    val slide = (1f - p) * SLIDE_DISTANCE
                    val bgX = rightEdge + slide - row.bgWidth
                    fillQuad(
                        bgX, top, minOf(rightEdge, bgX + row.bgWidth), bottom,
                        ColorUtil.withAlpha(BG_NO_BLUR_RGB, BG_NO_BLUR_ALPHA * p)
                    )
                }
            }

            val lineTop = bounds[0]
            val lineBottom = lineTop + lineHeight
            fillGradientQuad(
                rightEdge - LINE_GLOW, lineTop, rightEdge, lineBottom,
                ColorUtil.withAlpha(ACCENT_LINE, 0f), ColorUtil.withAlpha(ACCENT_LINE, LINE_GLOW_ALPHA)
            )
            fillGradientQuad(
                rightEdge + LINE_W, lineTop, rightEdge + LINE_W + LINE_GLOW, lineBottom,
                ColorUtil.withAlpha(ACCENT_LINE, LINE_GLOW_ALPHA), ColorUtil.withAlpha(ACCENT_LINE, 0f)
            )
            fillQuad(rightEdge, lineTop, rightEdge + LINE_W, lineBottom, ACCENT_LINE)

            val textOffset = (ROW_H - textH) * 0.5f
            ordered.forEachIndexed { index, row ->
                val p = row.progress
                val top = bounds[index]
                val bottom = bounds[index + 1]
                val h = bottom - top
                if (h <= 0.001f) return@forEachIndexed
                val slide = (1f - p) * SLIDE_DISTANCE
                val bgX = rightEdge + slide - row.bgWidth
                val textX = bgX + PADDING_LEFT
                val textY = top + textOffset
                val clipped = p < SETTLED
                if (clipped) {
                    val clipLeft = min(x, bgX) - 2f
                    val clipRight = rightEdge
                    beginClip(clipLeft, top, clipRight - clipLeft, h)
                }
                font.drawString(row.name, textX, textY, RenderUtil.reAlpha(TEXT_NAME, p))
                val display = row.displayName
                if (display != null) {
                    font.drawString(
                        display, textX + row.nameW + VALUE_GAP, textY,
                        RenderUtil.reAlpha(TEXT_VALUE, p)
                    )
                }
                if (clipped) endClip()
            }
        } finally {
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            GlStateManager.shadeModel(7424)
            GlStateManager.color(1f, 1f, 1f, 1f)
            GlStateManager.enableTexture2D()
            GlStateManager.enableDepth()
        }
        return true
    }

    private fun fillQuad(x0: Float, y0: Float, x1: Float, y1: Float, argb: Int) {
        if (x1 <= x0 || y1 <= y0) return
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.disableTexture2D()
        GlStateManager.shadeModel(7424)
        GlStateManager.color(
            ((argb shr 16) and 0xFF) / 255f,
            ((argb shr 8) and 0xFF) / 255f,
            (argb and 0xFF) / 255f,
            ((argb ushr 24) and 0xFF) / 255f
        )
        GL11.glBegin(GL11.GL_QUADS)
        GL11.glVertex2f(x0, y0)
        GL11.glVertex2f(x0, y1)
        GL11.glVertex2f(x1, y1)
        GL11.glVertex2f(x1, y0)
        GL11.glEnd()
        GlStateManager.color(1f, 1f, 1f, 1f)
        GlStateManager.enableTexture2D()
    }

    private fun fillGradientQuad(x0: Float, y0: Float, x1: Float, y1: Float, leftArgb: Int, rightArgb: Int) {
        if (x1 <= x0 || y1 <= y0) return
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.disableTexture2D()
        GlStateManager.shadeModel(7425)
        GL11.glBegin(GL11.GL_QUADS)
        GlStateManager.color(
            ((leftArgb shr 16) and 0xFF) / 255f,
            ((leftArgb shr 8) and 0xFF) / 255f,
            (leftArgb and 0xFF) / 255f,
            ((leftArgb ushr 24) and 0xFF) / 255f
        )
        GL11.glVertex2f(x0, y0)
        GL11.glVertex2f(x0, y1)
        GlStateManager.color(
            ((rightArgb shr 16) and 0xFF) / 255f,
            ((rightArgb shr 8) and 0xFF) / 255f,
            (rightArgb and 0xFF) / 255f,
            ((rightArgb ushr 24) and 0xFF) / 255f
        )
        GL11.glVertex2f(x1, y1)
        GL11.glVertex2f(x1, y0)
        GL11.glEnd()
        GlStateManager.shadeModel(7424)
        GlStateManager.color(1f, 1f, 1f, 1f)
        GlStateManager.enableTexture2D()
    }

    private fun beginClip(left: Float, top: Float, width: Float, height: Float) {
        GL11.glEnable(GL11.GL_SCISSOR_TEST)
        RenderUtil.doGlScissor(left, top, width, height)
    }

    private fun endClip() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST)
    }

    /**
     * Epsilon-style segmented outer glow: all rows are packed into one SDF union query rendered as a
     * single quad (analytic sigmoid falloff, no offscreen FBO, no per-row glow overlap).
     */
    private fun drawStaircaseGlow(
        ordered: List<ModListRow>,
        bounds: FloatArray,
        rightEdge: Float,
        sr: ScaledResolution
    ) {
        val glow = BlurEngine.glow ?: return
        if (!HudManager.glow) return
        val color = glow.color and 0xFFFFFF
        val size = glow.size * GLOW_SCALE
        val opacity = glow.opacity
        if (size <= 0f || opacity <= 0f) return
        val n = minOf(ordered.size, 32)
        if (n == 0) return

        glowCanvas.begin(sr)
        val frame = glowCanvas.frame ?: return
        val invScale = 1f / frame.canvasScale
        val cr = ((color shr 16) and 0xFF) / 255f
        val cg = ((color shr 8) and 0xFF) / 255f
        val cb = (color and 0xFF) / 255f
        val rects = FloatArray(n * 4)
        val colors = FloatArray(n * 4)
        var count = 0
        for (i in 0 until n) {
            val row = ordered[i]
            val p = row.progress
            val h = bounds[i + 1] - bounds[i]
            // Match Epsilon's animation cutoff: a row collapsing to a zero-height horizontal
            // strip would otherwise emit a bright horizontal band in the union SDF glow.
            if (p <= 0.02f || h <= 0.5f) continue
            val left = rightEdge + (1f - p) * SLIDE_DISTANCE - row.bgWidth
            val right = minOf(rightEdge, left + row.bgWidth)
            if (right <= left) continue
            val j = count * 4
            rects[j] = (left - frame.originLogicalX) * invScale
            rects[j + 1] = (bounds[i] - frame.originLogicalY) * invScale
            rects[j + 2] = (right - left) * invScale
            rects[j + 3] = h * invScale
            colors[j] = cr
            colors[j + 1] = cg
            colors[j + 2] = cb
            // Epsilon keeps shadow alpha independent of the row's slide-in animation;
            // scaling alpha by p makes the glow flash as a light sweep during toggles.
            colors[j + 3] = opacity * GLOW_EDGE
            count++
        }
        if (count > 0) {
            glowCanvas.segmentedShadow(rects, count, size * invScale, glow.color, colors)
        }
        glowCanvas.flush()
        glowCanvas.end()
    }

    private fun specOf(m: Module, font: OFontRenderer): RowSpec {
        val name = m.name
        val display: String? = m.displayName.takeIf { it.isNotEmpty() }
        val nameW = font.getStringWidth(name).toFloat()
        val valueW = if (display != null) font.getStringWidth(display).toFloat() else 0f
        val bgWidth = PADDING_LEFT + PADDING_RIGHT + nameW + if (display != null) VALUE_GAP + valueW else 0f
        val text = if (display == null) name else "$name $display"
        return RowSpec(text, name, display, nameW, valueW, bgWidth)
    }

    private fun isBlacklisted(mod: Module): Boolean = when (mod.category) {
        Category.Render, Category.ClientSetting -> true
        else -> false
    }
}