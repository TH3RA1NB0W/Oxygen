package org.oxygen.module.modules.client

import org.oxygen.Oxygen
import org.oxygen.accounts.AccountExecutor
import org.oxygen.annotations.ModuleInfo
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.setting.settings.ListSelectionMode
import org.oxygen.module.setting.settings.ListSetting

@ModuleInfo(name = "Client", category = Category.ClientSetting, noSetEnable = true)
class Client : Module() {

    val customFontSetting: ListSetting = listSetting(
            "CustomFont",
            arrayOf(DEFAULT_FONT_OPTION),
            ListSelectionMode.SINGLE,
            arrayOf(DEFAULT_FONT_OPTION),
            onChanged = { Oxygen.fontmanager.reload() }
        )

    val targetEntitySetting: ListSetting = listSetting(
            "TargetEntity",
            arrayOf("Players", "Mobs", "Animals", "Invisibles", "Dead"),
            ListSelectionMode.MULTIPLE,
            arrayOf("Players")
        )

    val notification by booleanSetting("Notification", true)

    val customFontName: String
        get() = customFontSetting.selected() ?: DEFAULT_FONT_OPTION

    init {
        updateFontOptions(Oxygen.fontmanager.scanCustomFonts())
        refreshFontsAsync()
    }

    fun targetEnabled(option: String): Boolean = targetEntitySetting.isSelected(option)

    fun refreshFontsAsync() {
        AccountExecutor.execute {
            val names = Oxygen.fontmanager.scanCustomFonts()
            mc.addScheduledTask {
                updateFontOptions(names)
            }
        }
    }

    private fun updateFontOptions(names: List<String>) {
        val options = ArrayList<String>(names.size + 1)
        options.add(DEFAULT_FONT_OPTION)
        options.addAll(names)
        customFontSetting.setOptions(options)
    }

    companion object {
        const val DEFAULT_FONT_OPTION = "Default"
    }
}
