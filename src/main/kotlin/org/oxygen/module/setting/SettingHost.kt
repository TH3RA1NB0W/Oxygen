package org.oxygen.module.setting

import net.minecraft.item.ItemStack
import org.oxygen.module.setting.settings.BooleanSetting
import org.oxygen.module.setting.settings.ColorSetting
import org.oxygen.module.setting.settings.ItemSetting
import org.oxygen.module.setting.settings.ItemType
import org.oxygen.module.setting.settings.ListSelectionMode
import org.oxygen.module.setting.settings.ListSetting
import org.oxygen.module.setting.settings.ModeSetting
import org.oxygen.module.setting.settings.NumberSetting
import org.oxygen.module.setting.settings.TextSetting

interface SettingHost {

    fun settings(): MutableList<Setting<*>>

    fun <T : Setting<*>> addSetting(setting: T): T {
        settings().add(setting)
        return setting
    }

    @Deprecated("Use the typed setting builders instead")
    fun <T : Setting<*>> setting(value: T): T {
        return addSetting(value)
    }

    fun booleanSetting(
        name: String,
        initialValue: Boolean,
        visible: Setting.Visibility? = null,
        onChanged: ((Boolean) -> Unit)? = null
    ): BooleanSetting = addSetting(BooleanSetting(name, initialValue, visible, onChanged))

    fun numberSetting(
        name: String,
        initialValue: Double,
        minValue: Double,
        maxValue: Double,
        step: Double,
        visible: Setting.Visibility? = null,
        onChanged: ((Double) -> Unit)? = null
    ): NumberSetting = addSetting(NumberSetting(name, initialValue, minValue, maxValue, step, visible, onChanged))

    fun modeSetting(
        name: String,
        initialValue: String,
        options: Array<String> = emptyArray(),
        visible: Setting.Visibility? = null,
        onChanged: ((String) -> Unit)? = null
    ): ModeSetting = addSetting(ModeSetting(name, initialValue, options, visible, onChanged))

    fun listSetting(
        name: String,
        options: Array<String>,
        mode: ListSelectionMode = ListSelectionMode.SINGLE,
        defaultSelected: Array<String> = emptyArray(),
        visible: Setting.Visibility? = null,
        onChanged: ((List<String>) -> Unit)? = null
    ): ListSetting = addSetting(ListSetting(name, options, mode, defaultSelected, visible, onChanged))

    fun textSetting(
        name: String,
        initialValue: String,
        maxLength: Int = 256,
        visible: Setting.Visibility? = null,
        onChanged: ((String) -> Unit)? = null
    ): TextSetting = addSetting(TextSetting(name, initialValue, maxLength, visible, onChanged))

    fun colorSetting(
        name: String,
        initialValue: Int,
        allowAlpha: Boolean = true,
        visible: Setting.Visibility? = null,
        onChanged: ((Int) -> Unit)? = null
    ): ColorSetting = addSetting(ColorSetting(name, initialValue, allowAlpha, visible, onChanged))

    fun itemSetting(
        name: String,
        type: ItemType,
        defaultValue: List<ItemStack> = emptyList(),
        visible: Setting.Visibility? = null,
        onChanged: ((List<ItemStack>) -> Unit)? = null
    ): ItemSetting = addSetting(ItemSetting(name, type, defaultValue, visible, onChanged))
}
