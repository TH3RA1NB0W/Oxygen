package org.oxygen.module.modules.client

import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo
import org.oxygen.gui.theme.OxygenTheme
import org.oxygen.module.setting.settings.ModeSetting
import org.oxygen.gui.clickgui.ClickGuiScreen
import org.lwjgl.input.Keyboard

@ModuleInfo(name = "ClickGui", category = Category.ClientSetting, keyCode = Keyboard.KEY_RSHIFT)
object ClickGui: Module() {

    val mode by modeSetting("Color", "Light", arrayOf("Light", "Dark")) {
        OxygenTheme.applyPalette(it == "Light")
    }

    init {
        // Apply the declared default before config load; the ModeSetting callback re-applies on change.
        OxygenTheme.applyPalette(mode == "Light")
    }

    var gui = ClickGuiScreen()

    override fun onEnable() {
        if (!Module.applyingConfig && mc.currentScreen !== gui) {
            mc.displayGuiScreen(gui)
        }
        this.toggle = false
    }

    override fun onDisable() {}
}
