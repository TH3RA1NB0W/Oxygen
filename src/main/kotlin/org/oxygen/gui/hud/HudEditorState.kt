package org.oxygen.gui.hud

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.minecraft.client.gui.ScaledResolution
import org.oxygen.graphics.compose.ScrollState
import org.oxygen.gui.settings.SettingsController
import org.oxygen.managers.HudManager
import kotlin.math.abs

/**
 * State for the Compose HUD editor: canvas drag/hover/snap state plus the configuration panel
 * selection, settings dialog controller and scroll position. HUD elements keep rendering through
 * `HudManager.renderAll`; the panel mutates element visibility/settings directly and the screen
 * saves HUD.json when interactions finish.
 */
class HudEditorState {

    var activeKey by mutableStateOf(GLOBAL_KEY)
        private set
    var panelCollapsed by mutableStateOf(false)
        private set
    var panelX by mutableStateOf(HudEditorMetrics.PANEL_X)
        private set
    var panelY by mutableStateOf(HudEditorMetrics.PANEL_Y)
        private set
    var revision by mutableStateOf(0)
        private set
    val controller = SettingsController()
    val panelScroll = ScrollState(0f)

    private var panelDragging = false
    private var panelGrabX = 0f
    private var panelGrabY = 0f

    var hovered: HudElement? = null
    var dragging: HudElement? = null
    var dragOffsetX = 0f
    var dragOffsetY = 0f
    var snapX = false
    var snapY = false
    var snapLineX = Float.NaN
    var snapLineY = Float.NaN

    fun select(key: String) {
        if (activeKey == key) return
        activeKey = key
        controller.closeDialogs()
        revision++
    }

    fun select(element: HudElement) = select(element.id)

    fun selectGlobal() = select(GLOBAL_KEY)

    fun togglePanelCollapsed() {
        panelCollapsed = !panelCollapsed
        clampPanelPosition()
        controller.closeDialogs()
        revision++
    }

    /** Starts/continues dragging the floating panel window by its header drag handle. */
    fun dragPanel(pointerX: Float, pointerY: Float) {
        if (!panelDragging) {
            panelDragging = true
            panelGrabX = pointerX - panelX
            panelGrabY = pointerY - panelY
        }
        panelX = pointerX - panelGrabX
        panelY = pointerY - panelGrabY
        clampPanelPosition()
    }

    fun endPanelDrag() {
        panelDragging = false
    }

    private fun clampPanelPosition() {
        val panelH = if (panelCollapsed) HudEditorMetrics.COLLAPSED_H else HudEditorMetrics.PANEL_H
        panelX = panelX.coerceIn(0f, (HudEditorMetrics.STAGE_W - HudEditorMetrics.PANEL_W).coerceAtLeast(0f))
        panelY = panelY.coerceIn(0f, (HudEditorMetrics.STAGE_H - panelH).coerceAtLeast(0f))
    }

    fun isSelected(element: HudElement): Boolean = activeKey == element.id

    fun selectedElement(): HudElement? = if (activeKey == GLOBAL_KEY) null else HudManager.get(activeKey)

    fun elementAt(mx: Float, my: Float): HudElement? {
        var found: HudElement? = null
        for (element in HudManager.elements) {
            if (element.width > 0f && element.contains(mx, my)) found = element
        }
        return found
    }

    /** Recomputes the hovered element for the current scaled-logical pointer position. */
    fun updateHover(mx: Float, my: Float) {
        hovered = elementAt(mx, my)
    }

    fun clearHover() {
        hovered = null
    }

    fun startDrag(mx: Float, my: Float): Boolean {
        val element = elementAt(mx, my) ?: return false
        if (!element.layoutEditable) return false
        dragging = element
        hovered = element
        dragOffsetX = element.x - mx
        dragOffsetY = element.y - my
        snapX = false
        snapY = false
        snapLineX = Float.NaN
        snapLineY = Float.NaN
        return true
    }

    /** Moves the dragged element in scaled-logical coordinates, snapping to screen edges and center lines. */
    fun dragTo(mx: Float, my: Float, sr: ScaledResolution) {
        val element = dragging ?: return
        val nx = mx + dragOffsetX
        val ny = my + dragOffsetY
        val screenW = sr.scaledWidth.toFloat()
        val screenH = sr.scaledHeight.toFloat()

        var sx = nx
        var sy = ny
        var bestX = SNAP_THRESHOLD + 1f
        val xTargets = floatArrayOf(0f, screenW / 2f - element.width / 2f, screenW - element.width)
        val xLines = floatArrayOf(0f, screenW / 2f, screenW)
        snapX = false
        snapLineX = Float.NaN
        for (i in xTargets.indices) {
            val delta = abs(nx - xTargets[i])
            if (delta <= SNAP_THRESHOLD && delta < bestX) {
                bestX = delta
                sx = xTargets[i]
                snapX = true
                snapLineX = xLines[i]
            }
        }

        var bestY = SNAP_THRESHOLD + 1f
        val yTargets = floatArrayOf(0f, screenH / 2f - element.height / 2f, screenH - element.height)
        val yLines = floatArrayOf(0f, screenH / 2f, screenH)
        snapY = false
        snapLineY = Float.NaN
        for (i in yTargets.indices) {
            val delta = abs(ny - yTargets[i])
            if (delta <= SNAP_THRESHOLD && delta < bestY) {
                bestY = delta
                sy = yTargets[i]
                snapY = true
                snapLineY = yLines[i]
            }
        }
        element.moveTo(sx, sy, screenW, screenH)
    }

    fun endDrag() {
        dragging = null
        snapX = false
        snapY = false
        snapLineX = Float.NaN
        snapLineY = Float.NaN
    }

    fun setVisible(element: HudElement, visible: Boolean) {
        if (element.visible == visible) return
        element.visible = visible
        revision++
        HudManager.save()
    }

    /** Right-click behavior: toggles visibility (placing the element first if it never was). */
    fun toggleVisibleAt(mx: Float, my: Float, sr: ScaledResolution): Boolean {
        val element = elementAt(mx, my) ?: return false
        if (element.layoutEditable && !element.placed) {
            element.placeDefault(element.x, element.y, sr)
        }
        setVisible(element, !element.visible)
        return true
    }

    companion object {
        const val GLOBAL_KEY = "global"
        private const val SNAP_THRESHOLD = 4f
    }
}
