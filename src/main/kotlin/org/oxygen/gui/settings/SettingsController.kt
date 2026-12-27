package org.oxygen.gui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.oxygen.module.setting.settings.ColorSetting
import org.oxygen.module.setting.settings.ItemSetting
import org.oxygen.module.setting.settings.ListSetting
import org.oxygen.module.setting.settings.ModeSetting
import org.oxygen.module.setting.Setting

/** Last laid-out bounds (virtual units) of an anchored setting chip. */
data class PopupAnchor(val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * Hoisted state for a settings panel: Compose snapshot [revision] (bumped whenever any bound
 * [org.oxygen.module.setting.Setting] value is written through UI) plus the currently open
 * picker dialog target. Rows read `controller.revision` so plain-field Setting mutations trigger
 * recomposition; dialogs are rendered at the screen root via [SettingsDialogs].
 */
class SettingsController {

    var revision: Int by mutableStateOf(0)
        private set
    var openMode: ModeSetting? by mutableStateOf(null)
        private set
    var openList: ListSetting? by mutableStateOf(null)
        private set
    var openColor: ColorSetting? by mutableStateOf(null)
        private set
    var openItem: ItemSetting? by mutableStateOf(null)
        private set

    /** Bumped when an open anchored popup's chip moves (settings scroll / resize). */
    var anchorRevision: Int by mutableStateOf(0)
        private set

    private val anchors = HashMap<Setting<*>, PopupAnchor>()

    /** Records a row chip's laid-out virtual bounds (called from the chip's onMeasured). */
    fun updateAnchor(setting: Setting<*>, x: Float, y: Float, width: Float, height: Float) {
        val next = PopupAnchor(x, y, width, height)
        val old = anchors.put(setting, next)
        if (old != next && (openMode === setting || openList === setting)) anchorRevision++
    }

    fun anchorOf(setting: Setting<*>): PopupAnchor? = anchors[setting]

    /** Call after mutating any setting through the UI (value write + visibility refresh). */
    fun changed() {
        revision++
    }

    fun openModeDialog(setting: ModeSetting) {
        closeDialogs()
        openMode = setting
        anchorRevision++
    }

    fun openListDialog(setting: ListSetting) {
        closeDialogs()
        openList = setting
        anchorRevision++
    }

    fun openColorDialog(setting: ColorSetting) {
        closeDialogs()
        openColor = setting
    }

    fun openItemDialog(setting: ItemSetting) {
        closeDialogs()
        openItem = setting
    }

    fun closeMode() {
        openMode = null
    }

    fun closeList() {
        openList = null
    }

    fun closeColor() {
        openColor = null
    }

    fun closeItem() {
        openItem = null
    }

    fun closeDialogs() {
        openMode = null
        openList = null
        openColor = null
        openItem = null
    }

    /** Closes only chip-anchored Mode/List pickers (e.g. when the underlying settings list scrolls). */
    fun closeAnchoredDialogs() {
        openMode = null
        openList = null
    }

    fun hasOpenDialog(): Boolean =
        openMode != null || openList != null || openColor != null || openItem != null
}
