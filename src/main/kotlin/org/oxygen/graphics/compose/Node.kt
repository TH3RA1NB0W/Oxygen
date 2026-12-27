package org.oxygen.graphics.compose

import androidx.compose.runtime.Applier
import org.oxygen.graphics.core.RectF
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.text.TextBridge

enum class LayoutKind { BOX, COLUMN, ROW, TEXT, CANVAS }

enum class Align { TOP_START, TOP_CENTER, TOP_END, CENTER_START, CENTER, CENTER_END, BOTTOM_START, BOTTOM_CENTER, BOTTOM_END }

enum class Arrange { START, CENTER, END, SPACE_BETWEEN }

data class Constraints(val maxWidth: Float, val maxHeight: Float)

/**
 * Retained UI node produced by [ComposeNode]. Layout is computed from the tree each frame
 * (Phase 2 keeps it simple; Phase 3 can add dirty flags/measure caching once screens are migrated).
 */
class Node {
    var modifier: UiModifier = Modifier.None
    var kind: LayoutKind = LayoutKind.BOX
    var align: Align = Align.TOP_START
    var arrange: Arrange = Arrange.START
    var spacing: Float = 0f

    var text: String = ""
    var textSize: Int = 20
    var textColor: Int = 0xFFECECF1.toInt()
    var textCentered: Boolean = false

    /** Leaf painter for LayoutKind.CANVAS; receives the node so it can read content bounds. */
    var painter: ((Canvas2D, Node) -> Unit)? = null

    var intrinsicWidth: Float = 0f
    var intrinsicHeight: Float = 0f

    val children = ArrayList<Node>()
    var parent: Node? = null

    var x: Float = 0f
    var y: Float = 0f
    var w: Float = 0f
    var h: Float = 0f

    var hovered: Boolean = false
    var pressed: Boolean = false
    /** Smoothed hover factor in 0..1, advanced every draw frame by [NodeLayout.stepHover]. */
    var hoverAnim: Float = 0f
    /** Velocity of [hoverAnim]'s spring, carried between frames. */
    var hoverVel: Float = 0f
    var pointerX: Float = 0f
    var pointerY: Float = 0f
    var canvasScale: Float = 1f
    var backdropApplied: Boolean = false
    var tag: String? = null
    var composedAlpha: Float = 1f
    var inputDisabled: Boolean = false

    val contentX: Float get() = x + modifier.padH
    val contentY: Float get() = y + modifier.padV
    val contentW: Float get() = (w - modifier.padH * 2f).coerceAtLeast(0f)
    val contentH: Float get() = (h - modifier.padV * 2f).coerceAtLeast(0f)
    val bounds: RectF get() = RectF(x, y, w, h)

    fun contains(vx: Float, vy: Float): Boolean = vx >= x && vy >= y && vx < x + w && vy < y + h
}

/** Applier that maintains the [Node] tree for a Compose [androidx.compose.runtime.Composition]. */
class NodeApplier(root: Node) : Applier<Node> {
    override var current: Node = root

    private val stack = ArrayList<Node>()

    fun reset(root: Node) {
        stack.clear()
        current = root
    }

    override fun down(node: Node) {
        stack.add(current)
        current = node
    }

    override fun up() {
        if (stack.isNotEmpty()) {
            current = stack.removeAt(stack.size - 1)
        }
    }

    override fun insertTopDown(index: Int, instance: Node) {
        current.children.add(index, instance)
        instance.parent = current
    }

    override fun insertBottomUp(index: Int, instance: Node) {
        // Children are stored immediately in insertTopDown; nothing to do here.
    }

    override fun remove(index: Int, count: Int) {
        repeat(count) {
            if (index < current.children.size) {
                val removed = current.children.removeAt(index)
                removed.parent = null
            }
        }
    }

    override fun move(from: Int, to: Int, count: Int) {
        if (from == to || count == 0) return
        val list = current.children
        val moved = ArrayList<Node>(count)
        repeat(count) {
            if (from < list.size) moved.add(list.removeAt(from))
        }
        if (moved.isNotEmpty()) {
            val insertAt = to.coerceIn(0, list.size)
            list.addAll(insertAt, moved)
        }
    }

    override fun clear() {
        current.children.forEach { it.parent = null }
        current.children.clear()
    }

    override fun onBeginChanges() {}
    override fun onEndChanges() {}
}

/** Measures, lays out and draws the node tree (virtual 1920x1080 units, top-left origin). */
object NodeLayout {

    data class Size(val w: Float, val h: Float)

    fun measure(root: Node, canvasScale: Float) {
        measureNode(root, Constraints(1920f, 1080f), canvasScale, 0f, 0f, 1f)
        invokePlaced(root)
    }

    private fun invokePlaced(node: Node) {
        node.modifier.onPlaced?.invoke(node)
        for (child in node.children) invokePlaced(child)
    }

    private fun measureNode(
        node: Node,
        constraints: Constraints,
        canvasScale: Float,
        x: Float,
        y: Float,
        parentAlpha: Float
    ): Size {
        val m = node.modifier
        node.canvasScale = canvasScale
        node.tag = m.tag
        node.composedAlpha = (parentAlpha * m.alpha).coerceIn(0f, 1f)
        node.inputDisabled = m.inputDisabled
        val padH = m.padH
        val padV = m.padV
        val maxW = (m.width ?: if (m.fillWidth) constraints.maxWidth else constraints.maxWidth).coerceAtLeast(0f)
        val maxH = (m.height ?: if (m.fillHeight) constraints.maxHeight else constraints.maxHeight).coerceAtLeast(0f)
        val innerMaxW = (maxW - padH * 2f).coerceAtLeast(0f)
        val innerMaxH = (maxH - padV * 2f).coerceAtLeast(0f)

        node.x = x + m.offsetX
        node.y = y + m.offsetY

        var contentW = 0f
        var contentH = 0f
        val childSizes = ArrayList<Size>(node.children.size)

        when (node.kind) {
            LayoutKind.TEXT -> {
                contentW = TextBridge.measureWidth(node.text, node.textSize, 0f, canvasScale)
                contentH = node.textSize * 1.35f
            }
            LayoutKind.CANVAS -> {
                contentW = node.intrinsicWidth
                contentH = node.intrinsicHeight
            }
            LayoutKind.COLUMN -> {
                var cursorY = node.y + padV
                val childMaxH = if (m.height == null && !m.fillHeight) Float.POSITIVE_INFINITY else innerMaxH
                for ((i, child) in node.children.withIndex()) {
                    val sz = measureNode(child, Constraints(innerMaxW, childMaxH), canvasScale, node.x + padH, cursorY, node.composedAlpha)
                    childSizes.add(sz)
                    contentW = maxOf(contentW, sz.w)
                    contentH += sz.h + if (i > 0) node.spacing else 0f
                    cursorY += sz.h + node.spacing
                }
            }
            LayoutKind.ROW -> {
                var cursorX = node.x + padH
                val childMaxW = if (m.width == null && !m.fillWidth) Float.POSITIVE_INFINITY else innerMaxW
                for ((i, child) in node.children.withIndex()) {
                    val sz = measureNode(child, Constraints(childMaxW, innerMaxH), canvasScale, cursorX, node.y + padV, node.composedAlpha)
                    childSizes.add(sz)
                    contentW += sz.w + if (i > 0) node.spacing else 0f
                    contentH = maxOf(contentH, sz.h)
                    cursorX += sz.w + node.spacing
                }
            }
            LayoutKind.BOX -> {
                for (child in node.children) {
                    val sz = measureNode(child, Constraints(innerMaxW, innerMaxH), canvasScale, node.x + padH, node.y + padV, node.composedAlpha)
                    childSizes.add(sz)
                    contentW = maxOf(contentW, sz.w)
                    contentH = maxOf(contentH, sz.h)
                }
            }
        }

        val outerW = when {
            m.width != null -> m.width
            m.fillWidth -> constraints.maxWidth
            else -> contentW + padH * 2f
        }.coerceAtLeast(0f)
        val outerH = when {
            m.height != null -> m.height
            m.fillHeight -> constraints.maxHeight
            else -> contentH + padV * 2f
        }.coerceAtLeast(0f)
        node.w = outerW
        node.h = outerH

        val innerW = (outerW - padH * 2f).coerceAtLeast(0f)
        val innerH = (outerH - padV * 2f).coerceAtLeast(0f)

        when (node.kind) {
            LayoutKind.COLUMN -> {
                // Vertical positions were assigned during measurement; re-align only if needed for a fixed/fill width.
                if (node.align != Align.TOP_START) {
                    for ((i, child) in node.children.withIndex()) {
                        val sz = childSizes[i]
                        val targetX = node.x + padH + alignOffsetX(node.align, innerW, sz.w)
                        val oldX = child.x
                        if (targetX != oldX) shiftTree(child, targetX - oldX, 0f)
                    }
                }
            }
            LayoutKind.ROW -> {
                val n = node.children.size
                if (n > 0 && node.arrange == Arrange.SPACE_BETWEEN && n > 1) {
                    val sumW = childSizes.sumOf { it.w.toDouble() }.toFloat()
                    val free = innerW - sumW
                    val gap = if (free > 0f) free / (n - 1) else node.spacing
                    var cursorX = node.x + padH
                    for ((i, child) in node.children.withIndex()) {
                        val sz = childSizes[i]
                        val targetY = node.y + padV + alignOffsetY(node.align, innerH, sz.h)
                        val dx = cursorX - child.x
                        val dy = targetY - child.y
                        if (dx != 0f || dy != 0f) shiftTree(child, dx, dy)
                        cursorX += sz.w + gap
                    }
                } else if (node.align != Align.TOP_START) {
                    for ((i, child) in node.children.withIndex()) {
                        val sz = childSizes[i]
                        val targetY = node.y + padV + alignOffsetY(node.align, innerH, sz.h)
                        val oldY = child.y
                        if (targetY != oldY) shiftTree(child, 0f, targetY - oldY)
                    }
                }
            }
            LayoutKind.BOX -> {
                if (node.align != Align.TOP_START) {
                    for ((i, child) in node.children.withIndex()) {
                        val sz = childSizes[i]
                        val targetX = node.x + padH + alignOffsetX(node.align, innerW, sz.w)
                        val targetY = node.y + padV + alignOffsetY(node.align, innerH, sz.h)
                        val dx = targetX - child.x
                        val dy = targetY - child.y
                        if (dx != 0f || dy != 0f) shiftTree(child, dx, dy)
                    }
                }
            }
            else -> {}
        }
        node.modifier.onMeasured?.invoke(node)
        return Size(outerW, outerH)
    }

    private fun shiftTree(node: Node, dx: Float, dy: Float) {
        node.x += dx
        node.y += dy
        for (child in node.children) shiftTree(child, dx, dy)
    }

    private fun alignOffsetX(align: Align, containerW: Float, childW: Float): Float = when (align) {
        Align.TOP_CENTER, Align.CENTER, Align.BOTTOM_CENTER -> (containerW - childW) * 0.5f
        Align.TOP_END, Align.CENTER_END, Align.BOTTOM_END -> containerW - childW
        else -> 0f
    }

    private fun alignOffsetY(align: Align, containerH: Float, childH: Float): Float = when (align) {
        Align.CENTER_START, Align.CENTER, Align.CENTER_END -> (containerH - childH) * 0.5f
        Align.BOTTOM_START, Align.BOTTOM_CENTER, Align.BOTTOM_END -> containerH - childH
        else -> 0f
    }

    fun draw(canvas: Canvas2D, node: Node) {
        val m = node.modifier
        if (node.w <= 0f || node.h <= 0f) return
        val alpha = node.composedAlpha
        // Cutoff just above the alpha byte ≤ 3 zone: OFontRenderer.adjustColor treats alpha < 4/255
        // as "legacy RGB-only color" and forces it opaque, which would flash text back to full
        // brightness during fade-out tails. Skipping below that threshold keeps fades monotonic.
        if (alpha < 3.5f / 255f) return

        val bg = m.background
        val backdrop = m.backdrop
        val g = m.glass
        val r = m.cornerRadius
        val backdropApplied = backdrop != null && node.backdropApplied
        val cu = org.oxygen.graphics.core.ColorUtil

        // Hover feedback is spring-animated (critically damped) so it reads as a light-up instead of
        // a hard on/off flash, and so both palettes can use the same mechanism.
        val interactive = m.onClick != null || m.onTap != null || m.onDrag != null
        val hoverTarget = if (node.hovered && !m.suppressHover && interactive) 1f else 0f
        val hover = advanceHover(node, hoverTarget)

        if (backdrop != null && !backdropApplied) {
            canvas.roundRect(node.x, node.y, node.w, node.h, r, cu.scaleAlpha(backdrop.fallback, alpha))
        }
        if (g != null) {
            if (!backdropApplied) {
                drawGlassBody(canvas, node, g, r, alpha, drawGlow = true, hover = hover)
            } else {
                drawGlassRims(canvas, node, g, r, alpha, drawBevel = true)
            }
        } else if (backdrop == null || !backdropApplied) {
            if (bg != null) {
                canvas.roundRect(node.x, node.y, node.w, node.h, r, cu.scaleAlpha(bg, alpha))
            }
        }

        // Flat hover wash: only for surfaces without a dedicated hover surface (glass spec).
        // Light palettes use an accent-tinted wash, because a white wash on a white surface is
        // invisible (see HoverPalette).
        if (hover > 0.002f && !(g != null && g.hasHoverSurface())) {
            val hoverColor = if (g != null) g.hoverTint else HoverPalette.wash
            if (cu.alphaOf(hoverColor) > 0) {
                canvas.roundRect(node.x, node.y, node.w, node.h, r, cu.scaleAlpha(hoverColor, alpha * hover))
            }
        }
        if (g != null && g.accentBarColor != 0 && node.w >= 10f && node.h >= 8f) {
            val bh = (node.h * 0.42f).coerceIn(8f, 18f)
            val by = node.y + (node.h - bh) * 0.5f
            canvas.roundRect(node.x + 1.5f, by, 3f, bh, 1.5f, cu.scaleAlpha(g.accentBarColor, alpha))
        }

        if (m.clip) {
            canvas.pushScissor(node.x, node.y, node.w, node.h)
        }
        when (node.kind) {
            LayoutKind.TEXT -> {
                if (node.text.isNotEmpty()) {
                    val cy = node.y + node.h * 0.5f
                    val cx = node.x + node.w * 0.5f
                    canvas.text(cx, cy, node.text, node.textSize, cu.scaleAlpha(node.textColor, alpha), centered = true)
                }
            }
            LayoutKind.CANVAS -> node.painter?.invoke(canvas, node)
            else -> {}
        }
        for (child in node.children) draw(canvas, child)
        if (m.clip) {
            canvas.popScissor()
        }
        if (g != null) {
            val borderC = if (hover > 0.002f && g.hoverBorderColor != 0) {
                cu.lerp(g.borderColor, g.hoverBorderColor, hover)
            } else {
                g.borderColor
            }
            canvas.outline(node.x, node.y, node.w, node.h, r, cu.scaleAlpha(borderC, alpha), g.borderThickness)
        }
        val border = m.borderColor
        if (border != null) {
            canvas.outline(node.x, node.y, node.w, node.h, r, cu.scaleAlpha(border, alpha), m.borderThickness)
        }
    }

    /**
     * Critically damped spring on [Node.hoverAnim]. Response 0.16s gives a quick but smooth
     * light-up; no overshoot so surface colors never exceed their hover target.
     */
    private fun advanceHover(node: Node, target: Float): Float {
        val dt = MotionClock.lastDelta
        if (dt <= 0f) return node.hoverAnim
        val omega = (2.0 * Math.PI / 0.16).toFloat()
        val k = omega * omega
        val c = 2f * omega
        val steps = kotlin.math.ceil((dt / (1f / 240f)).toDouble()).toInt().coerceIn(1, 32)
        val h = dt / steps
        repeat(steps) {
            val a = -k * (node.hoverAnim - target) - c * node.hoverVel
            node.hoverVel += a * h
            node.hoverAnim += node.hoverVel * h
        }
        if (kotlin.math.abs(node.hoverAnim - target) < 0.002f && kotlin.math.abs(node.hoverVel) < 0.02f) {
            node.hoverAnim = target
            node.hoverVel = 0f
        }
        return node.hoverAnim
    }

    private fun drawGlassBody(
        canvas: Canvas2D,
        node: Node,
        g: GlassSpec,
        radius: Float,
        alpha: Float,
        drawGlow: Boolean,
        hover: Float
    ) {
        val cu = org.oxygen.graphics.core.ColorUtil
        if (drawGlow && g.glowColor != 0 && cu.alphaOf(g.glowColor) > 0) {
            canvas.shadow(node.x, node.y, node.w, node.h, radius, cu.scaleAlpha(g.glowColor, alpha), g.glowBlur, g.glowOffsetY)
        }
        if (hover > 0.002f && g.hoverGlowColor != 0 && cu.alphaOf(g.hoverGlowColor) > 0) {
            canvas.shadow(
                node.x, node.y, node.w, node.h, radius,
                cu.scaleAlpha(g.hoverGlowColor, alpha * hover), g.hoverGlowBlur, 0f
            )
        }
        val top = if (hover > 0.002f && g.hoverTopColor != 0) cu.lerp(g.topColor, g.hoverTopColor, hover) else g.topColor
        val bottom = if (hover > 0.002f && g.hoverBottomColor != 0) cu.lerp(g.bottomColor, g.hoverBottomColor, hover) else g.bottomColor
        canvas.verticalGradient(node.x, node.y, node.w, node.h, radius, cu.scaleAlpha(top, alpha), cu.scaleAlpha(bottom, alpha))
        drawGlassRims(canvas, node, g, radius, alpha, drawBevel = true)
    }

    private fun drawGlassRims(canvas: Canvas2D, node: Node, g: GlassSpec, radius: Float, alpha: Float, drawBevel: Boolean) {
        val cu = org.oxygen.graphics.core.ColorUtil
        if (drawBevel && g.bevelHeight > 0f && g.rimHighlight != 0 && node.h > 4f && node.w > radius * 2.2f) {
            val rSafe = radius.coerceIn(4f, node.w * 0.3f)
            // Keep the highlight strictly inside the straight (non-arc) span of the rounded top edge:
            // start at the corner radius with a small fade margin, never at 0.55r (pokes past the arc).
            val x0 = node.x + rSafe + 1.5f
            val x1 = node.x + node.w - rSafe - 1.5f
            if (x1 - x0 < 4f) return
            val cx = node.x + node.w * 0.5f
            val midColor = cu.scaleAlpha(g.rimHighlight, alpha)
            val clearColor = g.rimHighlight and 0x00FFFFFF
            val y = node.y + 0.6f
            val lineH = (g.bevelHeight * 0.2f).coerceIn(1.2f, 2f)
            canvas.horizontalGradient(x0, y, (cx - x0).coerceAtLeast(1f), lineH, lineH * 0.5f, clearColor, midColor)
            canvas.horizontalGradient(cx, y, (x1 - cx).coerceAtLeast(1f), lineH, lineH * 0.5f, midColor, clearColor)
        }
        if (g.innerLineColor != 0 && cu.alphaOf(g.innerLineColor) > 0 && node.w > 5f && node.h > 5f) {
            canvas.outline(
                node.x + 1.5f, node.y + 1.5f, node.w - 3f, node.h - 3f,
                (radius - 1.5f).coerceAtLeast(0f),
                cu.scaleAlpha(g.innerLineColor, alpha), 1f
            )
        }
    }
}
