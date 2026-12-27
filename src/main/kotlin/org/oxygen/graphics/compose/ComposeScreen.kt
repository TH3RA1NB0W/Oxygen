package org.oxygen.graphics.compose

import androidx.compose.runtime.Composable
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.gui.ScaledResolution
import org.lwjgl.input.Mouse
import org.oxygen.graphics.effects.BackdropBlur
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render2d.Renderer2D

/**
 * GuiScreen host for OxygenUI: drives Compose recomposition, node layout, backdrop blur (via
 * [BackdropBlur]) and Canvas2D rendering, and forwards pointer / wheel / keyboard input to the
 * retained node tree.
 */
abstract class ComposeScreen(
    protected val screenContent: @Composable () -> Unit,
    private val drawBackdrop: Boolean = true
) : GuiScreen() {

    private var host = ComposeHost()
    private var renderer = Renderer2D()
    private var canvas: Canvas2D? = null
    private var contentBound = false

    var lastStats: String = "n/a"
        private set

    override fun initGui() {
        super.initGui()
        if (host.isDisposed) {
            // onGuiClosed() disposes the runtime/GL objects; re-entry on the same screen instance
            // (ClickGui.gui returning from HUD editor, or close + reopen) needs a fresh host.
            host = ComposeHost()
            renderer = Renderer2D()
            canvas = null
            contentBound = false
        }
        // initGui also runs on window resize without a close; never bind a second composition.
        if (!contentBound) {
            host.setContent(screenContent)
            contentBound = true
        }
    }

    override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
        val sr = ScaledResolution(mc)
        val t = VirtualCanvas.transform(sr)
        val now = System.nanoTime()
        MotionClock.advance(now)
        host.frame(now)
        host.layout(t.scale)
        val vx = VirtualCanvas.toVirtualX(mouseX.toFloat(), sr)
        val vy = VirtualCanvas.toVirtualY(mouseY.toFloat(), sr)
        host.updateHover(vx, vy)

        val c = canvas ?: Canvas2D(renderer).also { canvas = it }
        c.begin(sr)
        if (drawBackdrop) {
            c.verticalGradient(
                0f, 0f, VirtualCanvas.BASE_WIDTH, VirtualCanvas.BASE_HEIGHT, 0f,
                0xFF101218.toInt(), 0xFF1B1E29.toInt()
            )
        }
        c.flush()

        // Backdrop blur pass: blurs the freshly painted background before any UI shape is batched.
        val backdropNodes = host.backdropNodes()
        var appliedCount = 0
        for (node in backdropNodes) {
            val spec = node.modifier.backdrop ?: continue
            if (node.composedAlpha <= 0.002f) {
                host.markBackdrop(node, false)
                continue
            }
            val lx = t.originX + node.x * t.scale
            val ly = t.originY + node.y * t.scale
            val lw = node.w * t.scale
            val lh = node.h * t.scale
            val radius = (spec.radius ?: node.modifier.cornerRadius) * t.scale
            val applied = try {
                BackdropBlur.panel(lx, ly, lw, lh)
                    .round(radius)
                    .tint(org.oxygen.graphics.core.ColorUtil.scaleAlpha(spec.tint, node.composedAlpha))
                    .draw()
            } catch (t1: Throwable) {
                false
            }
            host.markBackdrop(node, applied)
            if (applied) appliedCount++
        }
        host.draw(c)
        c.flush()
        lastStats = renderer.stats.summary() +
            " frame=${host.frameCount} recomposed=${host.lastRecomposeCount} totalRecomposed=${host.totalRecomposeCount}" +
            " backdrop=$appliedCount/${backdropNodes.size}"
    }

    override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
        if (mouseButton == 0) {
            val sr = ScaledResolution(mc)
            val vx = VirtualCanvas.toVirtualX(mouseX.toFloat(), sr)
            val vy = VirtualCanvas.toVirtualY(mouseY.toFloat(), sr)
            if (host.press(vx, vy)) return
        }
        super.mouseClicked(mouseX, mouseY, mouseButton)
    }

    override fun mouseClickMove(mouseX: Int, mouseY: Int, clickedMouseButton: Int, timeSinceLastClick: Long) {
        if (clickedMouseButton == 0) {
            val sr = ScaledResolution(mc)
            val vx = VirtualCanvas.toVirtualX(mouseX.toFloat(), sr)
            val vy = VirtualCanvas.toVirtualY(mouseY.toFloat(), sr)
            if (host.drag(vx, vy)) return
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick)
    }

    override fun mouseReleased(mouseX: Int, mouseY: Int, state: Int) {
        host.releasePointer()
        super.mouseReleased(mouseX, mouseY, state)
    }

    override fun keyTyped(typedChar: Char, keyCode: Int) {
        if (host.dispatchKey(typedChar, keyCode)) return
        super.keyTyped(typedChar, keyCode)
    }

    override fun handleMouseInput() {
        super.handleMouseInput()
        val wheel = Mouse.getEventDWheel()
        if (wheel != 0) {
            val sr = ScaledResolution(mc)
            val scaledX = Mouse.getEventX() * width / mc.displayWidth.toFloat()
            val scaledY = height - Mouse.getEventY() * height / mc.displayHeight.toFloat() - 1f
            val vx = VirtualCanvas.toVirtualX(scaledX, sr)
            val vy = VirtualCanvas.toVirtualY(scaledY, sr)
            host.scroll(vx, vy, wheel / 120f)
        }
    }

    override fun onGuiClosed() {
        super.onGuiClosed()
        host.releasePointer()
        host.clearFocus()
        host.dispose()
        MotionClock.resetDelta()
        renderer.dispose()
        canvas = null
        contentBound = false
    }

    /** Finds a laid-out node by its [UiModifier.tag] (see [org.oxygen.graphics.compose.UiModifier.tag]). */
    fun findTag(tag: String): Node? = host.findNode(tag)

    /** Moves keyboard focus to the node carrying [tag]. */
    fun focusTag(tag: String): Boolean = host.focusNode(tag)

    fun clearFocus() = host.clearFocus()
}
