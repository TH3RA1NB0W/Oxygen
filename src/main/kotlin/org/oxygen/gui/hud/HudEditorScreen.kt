package org.oxygen.gui.hud

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import org.lwjgl.input.Keyboard
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.managers.HudManager
import org.oxygen.module.modules.client.ClickGui
import org.oxygen.gui.components.ModeSwitch
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.Canvas
import org.oxygen.graphics.compose.ComposeScreen
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.Text
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.gui.settings.SettingsDialogs
import org.oxygen.gui.theme.ClickGuiMetrics
import org.oxygen.utils.Lang
import org.oxygen.utils.render.ColorUtils

/**
 * Compose HUD editor: draws the default dimmed background, renders all HUD elements through
 * [HudManager.renderAll] and layers a Compose overlay on top (Canvas2D selection boxes, hidden
 * markers, labels, edge/center snap guides, the floating [HudEditorPanel] configuration panel,
 * title/hint and the ClickGui/HUD Editor mode switch). Dragging and right-click visibility run in
 * scaled-logical coordinates through [HudEditorState]; panel clicks/settings and setting dialogs
 * are routed to Compose, and HUD config is saved on drag release, visibility toggles, setting edits
 * and close.
 */
class HudEditorScreen(val state: HudEditorState = HudEditorState()) :
    ComposeScreen({ HudEditorContent(state) }, drawBackdrop = false) {

    /** Set by the mode-switch glider after its slide settles; consumed on the next drawScreen. */
    var queuedClickGuiSwitch: Boolean = false

    private var savedControllerRevision: Int = Int.MIN_VALUE

    override fun initGui() {
        HudManager.editorOpen = true
        savedControllerRevision = state.controller.revision
        super.initGui()
    }

    override fun onGuiClosed() {
        state.controller.closeDialogs()
        HudManager.editorOpen = false
        HudManager.save()
        super.onGuiClosed()
    }

    override fun doesGuiPauseGame(): Boolean = false

    override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
        if (queuedClickGuiSwitch) {
            queuedClickGuiSwitch = false
            mc.displayGuiScreen(ClickGui.gui)
            return
        }
        drawDefaultBackground()
        val sr = ScaledResolution(mc)
        HudManager.renderAll(sr)
        if (isOverUi(mouseX, mouseY)) state.clearHover() else state.updateHover(mouseX.toFloat(), mouseY.toFloat())
        super.drawScreen(mouseX, mouseY, partialTicks)
    }

    private fun hitsTag(vx: Float, vy: Float, tag: String, pad: Float = 2f): Boolean {
        val node = findTag(tag) ?: return false
        return vx >= node.x - pad && vx <= node.x + node.w + pad &&
            vy >= node.y - pad && vy <= node.y + node.h + pad
    }

    /** True when the scaled-logical pointer is over the configuration panel, dialogs or mode switch. */
    private fun isOverUi(mouseX: Int, mouseY: Int): Boolean {
        if (state.controller.hasOpenDialog()) return true
        val sr = ScaledResolution(mc)
        val vx = VirtualCanvas.toVirtualX(mouseX.toFloat(), sr)
        val vy = VirtualCanvas.toVirtualY(mouseY.toFloat(), sr)
        for (tag in UI_TAGS) {
            if (hitsTag(vx, vy, tag)) return true
        }
        return false
    }

    override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
        val mx = mouseX.toFloat()
        val my = mouseY.toFloat()
        if (isOverUi(mouseX, mouseY)) {
            super.mouseClicked(mouseX, mouseY, mouseButton)
            return
        }
        if (mouseButton == 0) {
            val hit = state.elementAt(mx, my)
            if (hit != null) {
                clearFocus()
                state.select(hit)
                if (state.startDrag(mx, my)) return
                return
            }
        } else if (mouseButton == 1) {
            if (state.toggleVisibleAt(mx, my, ScaledResolution(mc))) return
        }
        super.mouseClicked(mouseX, mouseY, mouseButton)
    }

    override fun mouseClickMove(mouseX: Int, mouseY: Int, clickedMouseButton: Int, timeSinceLastClick: Long) {
        if (state.dragging != null) {
            state.dragTo(mouseX.toFloat(), mouseY.toFloat(), ScaledResolution(mc))
            return
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick)
    }

    override fun mouseReleased(mouseX: Int, mouseY: Int, state: Int) {
        if (this.state.dragging != null) {
            this.state.endDrag()
            HudManager.save()
        }
        super.mouseReleased(mouseX, mouseY, state)
        if (this.state.controller.revision != savedControllerRevision) {
            savedControllerRevision = this.state.controller.revision
            HudManager.save()
        }
    }

    override fun keyTyped(typedChar: Char, keyCode: Int) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (state.controller.hasOpenDialog()) {
                state.controller.closeDialogs()
                return
            }
            mc.displayGuiScreen(null)
            return
        }
        super.keyTyped(typedChar, keyCode)
    }

    companion object {
        private val UI_TAGS = arrayOf(
            "hud:panel",
            "hud:mode:clickgui",
            "hud:mode:hud"
        )
    }
}

@Composable
fun HudEditorContent(state: HudEditorState) {
    Box(modifier = Modifier.fillMaxSize(), align = Align.TOP_START) {
        Canvas(
            modifier = Modifier.width(1920f).height(1080f).tag("hud:overlay")
        ) { canvas: Canvas2D, _ -> drawHudOverlay(canvas, state) }
        Box(
            modifier = Modifier.width(1920f).height(40f).offset(y = 18f).tag("hud:title"),
            align = Align.TOP_CENTER
        ) {
            Text(Lang.tr("oxygenui.hud.editor.title"), 26, 0xFFFFFFFF.toInt())
        }
        Box(
            modifier = Modifier.width(1920f).height(24f).offset(y = 1036f).tag("hud:hint"),
            align = Align.TOP_CENTER
        ) {
            Text(Lang.tr("oxygenui.hud.editor.hint"), 14, 0xCCFFFFFF.toInt())
        }
        HudEditorPanel(state)
        HudModeSwitch()
        SettingsDialogs(state.controller)
    }
}

/**
 * Paints selection outlines/markers, hidden-element markers, element labels and the snap guides.
 * HUD element coordinates are scaled-logical pixels; convert them into the virtual canvas using
 * the same [VirtualCanvas.transform] as the host so overlays line up at any GUI scale.
 */
private fun drawHudOverlay(canvas: Canvas2D, state: HudEditorState) {
    val mc = Minecraft.getMinecraft() ?: return
    val sr = ScaledResolution(mc)
    val t = VirtualCanvas.transform(sr)
    if (t.scale <= 0f) return
    fun vx(x: Float) = (x - t.originX) / t.scale
    fun vy(y: Float) = (y - t.originY) / t.scale
    fun vw(w: Float) = w / t.scale
    fun vh(h: Float) = h / t.scale
    val stroke = 1f / t.scale
    val radius = 3f / t.scale
    val azure = ColorUtils.AZURE.color

    for (element in HudManager.elements) {
        val selected = state.isSelected(element)
        val active = selected || element === state.hovered || element === state.dragging
        val x = element.x
        val y = element.y
        val w = element.width
        val h = element.height
        if (w <= 0f || h <= 0f) continue
        val edgeColor = when {
            element === state.dragging || selected -> azure
            active -> 0xBFFFFFFF.toInt()
            else -> 0x99A7ADBA.toInt()
        }
        if (element.visible) {
            if (active) {
                canvas.roundRect(vx(x - 3f), vy(y - 3f), vw(w + 6f), vh(h + 6f), radius, 0x0FFFFFFF)
            }
            if (active || element.layoutEditable) {
                canvas.outline(
                    vx(x - 3f), vy(y - 3f), vw(w + 6f), vh(h + 6f), radius,
                    if (active) edgeColor else 0x55A7ADBA, stroke
                )
            }
            if (active) {
                canvas.text(vx(x), vy(y) - 11f, element.displayName, 14, 0xFFFFFFFF.toInt())
            }
        } else {
            canvas.roundRect(vx(x - 3f), vy(y - 3f), vw(w + 6f), vh(h + 6f), radius, 0x59000000)
            canvas.outline(
                vx(x - 3f), vy(y - 3f), vw(w + 6f), vh(h + 6f), radius,
                edgeColor, stroke
            )
            canvas.text(vx(x), vy(y) - 11f, element.displayName, 14, 0xE6A7ADBA.toInt())
        }
    }

    if (state.dragging != null) {
        if (!state.snapLineX.isNaN()) {
            val gx = vx(state.snapLineX)
            canvas.roundRect(gx - stroke * 0.5f, vy(0f), stroke, vh(sr.scaledHeight.toFloat()), 0f, azure)
        }
        if (!state.snapLineY.isNaN()) {
            val gy = vy(state.snapLineY)
            canvas.roundRect(vx(0f), gy - stroke * 0.5f, vw(sr.scaledWidth.toFloat()), stroke, 0f, azure)
        }
    }
}

@Composable
private fun HudModeSwitch() {
    val m = ClickGuiMetrics
    var target by remember { mutableStateOf(1) }
    ModeSwitch(
        labels = listOf(
            Lang.tr("oxygenui.clickgui.mode_clickgui"),
            Lang.tr("oxygenui.clickgui.mode_hud")
        ),
        selected = target,
        tags = listOf("hud:mode:clickgui", "hud:mode:hud"),
        widths = listOf(124f, 140f),
        onSelected = { idx -> target = idx },
        onSlideSettled = {
            if (target == 0) {
                (Minecraft.getMinecraft().currentScreen as? HudEditorScreen)?.let { it.queuedClickGuiSwitch = true }
            }
        },
        modifier = Modifier.offset(x = (1920f - m.MODE_SWITCH_W) * 0.5f, y = m.MODE_SWITCH_Y)
            .width(m.MODE_SWITCH_W).height(m.MODE_SWITCH_H)
    )
}
