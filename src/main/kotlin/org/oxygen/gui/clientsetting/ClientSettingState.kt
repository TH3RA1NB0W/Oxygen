package org.oxygen.gui.clientsetting

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.oxygen.Oxygen
import org.oxygen.managers.ConfigManager
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.graphics.compose.ScrollState
import org.oxygen.graphics.compose.TextFieldState
import org.oxygen.utils.Lang
import java.awt.Desktop
import java.io.File
import java.net.URI

/** Tabs of the Compose ClientSetting page (same order/labels as the legacy FlatClientSettingPage). */
enum class ClientSettingTab(val titleKey: String) {
    CLIENT("clickgui.clientsetting.tab.client"),
    CONFIG("clickgui.clientsetting.tab.config"),
    ABOUT("clickgui.clientsetting.tab.about")
}

/** Legacy sidebar order: Client, ClickGui, Rotations, NoCommand, Demo, then any other module. */
private val CLIENT_MODULE_ORDER = listOf("Client", "ClickGui", "Rotations", "NoCommand", "Demo")

/**
 * State holder for the Compose ClientSetting page: active tab, client module selection, profile
 * list / selection / creation status, and scroll positions. Plain-field Module/Setting mutations
 * are bridged through snapshot [revision] (plus the shared SettingsController.revision).
 */
class ClientSettingState {

    var tab: ClientSettingTab by mutableStateOf(ClientSettingTab.CLIENT)
        private set
    var selectedModule: Module? by mutableStateOf(null)
        private set
    var selectedProfile: String by mutableStateOf(ConfigManager.activeProfile)
        private set
    var profiles: List<String> by mutableStateOf(emptyList())
        private set
    var profileStats: Map<String, ConfigManager.ProfileStats> by mutableStateOf(emptyMap())
        private set
    var creatingProfile: Boolean by mutableStateOf(false)
        private set
    var statusText: String? by mutableStateOf(null)
        private set
    var statusError: Boolean by mutableStateOf(false)
        private set
    var revision: Int by mutableStateOf(0)
        private set

    /** Invoked after a config profile is loaded so the hosting screen can refresh settings/fonts. */
    var onConfigReloaded: (() -> Unit)? = null

    /** Invoked before switching tabs so the host can drop keyboard focus held by removed fields. */
    var onClearFocus: (() -> Unit)? = null

    val newName = TextFieldState("", 24)
    val moduleScroll = ScrollState(0f)
    val settingsScroll = ScrollState(0f)
    val configScroll = ScrollState(0f)

    fun changed() {
        revision++
    }

    fun clientModules(): List<Module> = Oxygen.moduleManager.modules
        .filter { it.category == Category.ClientSetting }
        .sortedBy { module ->
            val index = CLIENT_MODULE_ORDER.indexOf(module.name)
            if (index < 0) CLIENT_MODULE_ORDER.size else index
        }

    /** Resets the page whenever a fresh ClickGui screen opens (tab returns to Client). */
    fun onScreenInit(rememberedModule: Module?) {
        tab = ClientSettingTab.CLIENT
        onOpen(rememberedModule)
    }

    /** Prepares the page when ClientSetting is toggled open, restoring the remembered module. */
    fun onOpen(rememberedModule: Module?) {
        creatingProfile = false
        newName.clear()
        statusText = null
        statusError = false
        moduleScroll.value = 0f
        settingsScroll.value = 0f
        configScroll.value = 0f
        selectedProfile = ConfigManager.activeProfile
        refreshProfiles()
        val modules = clientModules()
        val preferred = rememberedModule ?: selectedModule
        selectedModule = preferred?.takeIf { modules.contains(it) }
            ?: modules.firstOrNull { it.name == "Client" }
            ?: modules.firstOrNull()
        changed()
    }

    fun selectTab(next: ClientSettingTab) {
        if (tab == next) return
        onClearFocus?.invoke()
        tab = next
        creatingProfile = false
        newName.clear()
        statusText = null
        statusError = false
        if (next == ClientSettingTab.CONFIG) refreshProfiles()
        changed()
    }

    fun selectModule(module: Module) {
        if (selectedModule === module) return
        selectedModule = module
        settingsScroll.value = 0f
        changed()
    }

    fun toggleModule(module: Module) {
        if (module.noSetToggle) return
        module.toggle = !module.toggle
        changed()
    }

    fun refreshProfiles() {
        val next = ConfigManager.profiles()
        profiles = next
        profileStats = next.associateWith { name -> ConfigManager.profileStats(name) }
        if (selectedProfile !in next) {
            val active = ConfigManager.activeProfile
            selectedProfile = if (active in next) active else ConfigManager.DEFAULT_PROFILE
        }
    }

    fun startCreatingProfile() {
        creatingProfile = true
        newName.clear()
        statusText = null
        statusError = false
        changed()
    }

    fun cancelCreatingProfile() {
        if (!creatingProfile) return
        creatingProfile = false
        newName.clear()
        changed()
    }

    fun confirmNewProfile() {
        val name = newName.value.trim()
        if (!ConfigManager.isValidName(name)) {
            setStatus(Lang.tr("clickgui.clientsetting.config.invalid_name"), true)
            return
        }
        if (profiles.any { it.equals(name, ignoreCase = true) }) {
            setStatus(Lang.tr("clickgui.clientsetting.config.name_exists"), true)
            return
        }
        if (ConfigManager.createProfile(name)) {
            refreshProfiles()
            selectedProfile = profiles.firstOrNull { it.equals(name, ignoreCase = true) } ?: ConfigManager.DEFAULT_PROFILE
            creatingProfile = false
            newName.clear()
            setStatus(Lang.tr("clickgui.clientsetting.config.created", name), false)
        } else {
            setStatus(Lang.tr("clickgui.clientsetting.config.error"), true)
        }
    }

    fun selectProfile(name: String) {
        if (selectedProfile == name) return
        selectedProfile = name
        statusText = null
        statusError = false
        changed()
    }

    fun configAction(id: String) {
        val profile = selectedProfile
        when (id) {
            "save" -> {
                val ok = ConfigManager.saveProfile(profile)
                refreshProfiles()
                setStatus(
                    if (ok) Lang.tr("clickgui.clientsetting.config.saved", profile)
                    else Lang.tr("clickgui.clientsetting.config.error"),
                    !ok
                )
            }
            "load" -> {
                val ok = ConfigManager.loadProfile(profile)
                refreshProfiles()
                if (ok) onConfigReloaded?.invoke()
                setStatus(
                    if (ok) Lang.tr("clickgui.clientsetting.config.loaded", profile)
                    else Lang.tr("clickgui.clientsetting.config.error"),
                    !ok
                )
            }
            "duplicate" -> {
                val candidate = ConfigManager.uniqueDuplicateName(profile)
                val ok = ConfigManager.duplicateProfile(profile, candidate)
                refreshProfiles()
                if (ok) selectedProfile = candidate
                setStatus(
                    if (ok) Lang.tr("clickgui.clientsetting.config.duplicated", candidate)
                    else Lang.tr("clickgui.clientsetting.config.error"),
                    !ok
                )
            }
            "delete" -> {
                if (profile == ConfigManager.DEFAULT_PROFILE || profile == ConfigManager.activeProfile) {
                    setStatus(Lang.tr("clickgui.clientsetting.config.cannot_delete"), true)
                    return
                }
                val ok = ConfigManager.deleteProfile(profile)
                if (ok) {
                    refreshProfiles()
                    val active = ConfigManager.activeProfile
                    selectedProfile = if (profiles.contains(active)) active else ConfigManager.DEFAULT_PROFILE
                    setStatus(Lang.tr("clickgui.clientsetting.config.deleted", profile), false)
                } else {
                    setStatus(Lang.tr("clickgui.clientsetting.config.cannot_delete"), true)
                }
            }
        }
        changed()
    }

    private fun setStatus(text: String, error: Boolean) {
        statusText = text
        statusError = error
        changed()
    }

    fun openProfilesFolder() = ConfigManager.openProfilesFolder()

    fun openUrl(url: String) {
        Thread {
            try {
                if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(url))
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }
    }

    fun openFile(file: File) {
        try {
            if (file.isFile && Desktop.isDesktopSupported()) Desktop.getDesktop().open(file)
        } catch (_: Exception) {
        }
    }
}
