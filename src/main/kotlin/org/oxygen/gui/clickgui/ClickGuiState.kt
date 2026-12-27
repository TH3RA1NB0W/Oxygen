package org.oxygen.gui.clickgui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.oxygen.Oxygen
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.modules.client.Client
import org.oxygen.graphics.compose.ScrollState
import org.oxygen.graphics.compose.TextFieldState
import org.oxygen.gui.clientsetting.ClientSettingState
import org.oxygen.gui.settings.SettingsController
import org.oxygen.utils.Lang
import org.oxygen.utils.Message

/**
 * State holder for the Compose ClickGui screen. Plain-field Module/Setting mutations are bridged
 * through snapshot [revision] (and the shared [SettingsController.revision]); every interaction
 * that changes what is displayed must call [changed] (or controller.changed() for settings).
 */
class ClickGuiState(val controller: SettingsController = SettingsController()) {

    var category: Category by mutableStateOf(Category.Combat)
        private set
    var selectedModule: Module? by mutableStateOf(null)
        private set
    var bindingModule: Module? by mutableStateOf(null)
        private set
    var revision: Int by mutableStateOf(0)
        private set
    /** True while the sidebar's ClientSetting page replaces the module + settings columns. */
    var clientSettingOpen: Boolean by mutableStateOf(false)
        private set

    val clientSetting = ClientSettingState()
    val search = TextFieldState("", 40)
    val moduleScroll = ScrollState(0f)
    val settingsScroll = ScrollState(0f)
    private var rememberedClientModule: Module? = null

    init {
        clientSetting.onConfigReloaded = {
            controller.changed()
            (Oxygen.moduleManager.getModule("Client") as? Client)?.refreshFontsAsync()
            changed()
        }
    }

    fun changed() {
        revision++
    }

    fun modulesOf(category: Category): List<Module> =
        Oxygen.moduleManager.modules.filter { it.category == category }

    fun filteredModules(): List<Module> {
        val all = modulesOf(category)
        val query = search.value.trim()
        if (query.isEmpty()) return all
        return all.filter { it.name.contains(query, ignoreCase = true) }
    }

    private fun defaultModuleFor(category: Category): Module? {
        val mods = modulesOf(category)
        return mods.firstOrNull { it.toggle } ?: mods.firstOrNull()
    }

    /** Restores remembered category/module/client module (static across screen opens) and resets transient state. */
    fun initialize(rememberedCategory: Category?, rememberedModule: Module?, rememberedClientModule: Module? = null) {
        val cat = rememberedCategory?.takeIf { it != Category.ClientSetting } ?: Category.Combat
        category = cat
        val remembered = rememberedModule?.takeIf { it.category == cat && modulesOf(cat).contains(it) }
        selectedModule = remembered ?: defaultModuleFor(cat)
        bindingModule = null
        controller.closeDialogs()
        moduleScroll.value = 0f
        settingsScroll.value = 0f
        search.clear()
        clientSettingOpen = false
        this.rememberedClientModule = rememberedClientModule
        clientSetting.onScreenInit(rememberedClientModule)
        changed()
    }

    fun selectCategory(next: Category) {
        if (next == Category.ClientSetting) return
        val leavingClientSetting = clientSettingOpen
        if (!leavingClientSetting && next == category) return
        clientSettingOpen = false
        category = next
        bindingModule = null
        moduleScroll.value = 0f
        selectedModule = defaultModuleFor(next)
        controller.closeDialogs()
        settingsScroll.value = 0f
        changed()
    }

    /** Toggles the ClientSetting page in place of the module + settings columns (legacy sidebar button). */
    fun toggleClientSetting() {
        clientSettingOpen = !clientSettingOpen
        bindingModule = null
        controller.closeDialogs()
        if (clientSettingOpen) {
            clientSetting.onOpen(rememberedClientModule)
        } else {
            rememberedClientModule = clientSetting.selectedModule ?: rememberedClientModule
            selectedModule = defaultModuleFor(category)
            settingsScroll.value = 0f
        }
        changed()
    }

    fun selectModule(module: Module) {
        if (selectedModule === module) return
        bindingModule = null
        selectedModule = module
        controller.closeDialogs()
        settingsScroll.value = 0f
        changed()
    }

    fun toggleModule(module: Module) {
        if (module.noSetToggle) return
        module.toggle = !module.toggle
        changed()
    }

    fun startBinding(module: Module) {
        bindingModule = module
        changed()
    }

    fun cancelBinding() {
        if (bindingModule == null) return
        bindingModule = null
        changed()
    }

    /**
     * Consumes the next key for binding: Escape/Delete unbind, otherwise assigns the key code.
     * Returns true always (binding mode swallows input).
     */
    fun bindKey(keyCode: Int): Boolean {
        val target = bindingModule ?: return false
        if (keyCode == org.lwjgl.input.Keyboard.KEY_NONE) return true
        if (keyCode == org.lwjgl.input.Keyboard.KEY_ESCAPE || keyCode == org.lwjgl.input.Keyboard.KEY_DELETE) {
            target.keyCode = org.lwjgl.input.Keyboard.KEY_NONE
            Message.tellPlayer(Lang.tr("oxygenui.clickgui.bind_title"), Lang.tr("oxygenui.clickgui.unbound", target.name))
        } else {
            target.keyCode = keyCode
            Message.tellPlayer(
                Lang.tr("oxygenui.clickgui.bind_title"),
                Lang.tr("oxygenui.clickgui.bound", target.name, Keyboard.getKeyName(keyCode))
            )
        }
        bindingModule = null
        changed()
        return true
    }
}

private typealias Keyboard = org.lwjgl.input.Keyboard
