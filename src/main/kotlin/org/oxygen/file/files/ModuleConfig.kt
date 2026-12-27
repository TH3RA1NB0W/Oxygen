package org.oxygen.file.files

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import org.oxygen.Oxygen
import org.oxygen.annotations.ModuleInfo
import org.oxygen.file.FileConfig
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.setting.Setting
import java.io.File

/**
 * Persists modules whose category is NOT [Category.ClientSetting] (`Module.json` inside a profile dir).
 * Loading is a two-phase Epsilon-style apply: turn off enabled modules, apply settings/keybinds, then
 * apply `toggle` last so `onEnable`/`onDisable` and submode sync always observe the loaded settings.
 * Missing or malformed settings reset to their defaults; files are never rewritten during load.
 */
open class ModuleConfig(
    fileName: String = "Module",
    private val filter: (Module) -> Boolean = { it.category != Category.ClientSetting }
) : FileConfig(fileName) {

    override fun applyFromDir(dir: File): Boolean {
        val target = File(dir, fileName)
        if (!target.isFile) {
            applyJson(JsonObject())
            return true
        }
        return applyFromFile(target)
    }

    override fun applyFromFile(file: File): Boolean {
        val parsed = readJsonFile(file)
        if (parsed == null || !parsed.isJsonObject) {
            Oxygen.logger.warn("[ModuleConfig] ${file.name} 缺失或不是有效 JSON，内存回退默认（保留原文件不覆盖）")
            applyJson(JsonObject())
            return false
        }
        applyJson(parsed.asJsonObject)
        return true
    }

    protected fun applyJson(jsonObject: JsonObject) {
        val previous = Module.applyingConfig
        Module.applyingConfig = true
        try {
            val targets = Oxygen.moduleManager.modules.filter { module -> runCatching { filter(module) }.getOrDefault(false) }
            // Phase 1: disable currently enabled target modules silently before touching settings.
            for (module in targets) {
                runCatching {
                    if (module.toggle) module.toggle = false
                }.onFailure {
                    Oxygen.logger.warn("[ModuleConfig] 预重置模块 ${module.name} 失败: ${it.message}")
                }
            }
            // Phase 2: settings + keybind first, toggle last per module.
            for (module in targets) {
                try {
                    val info = module.javaClass.getAnnotation(ModuleInfo::class.java)
                    val jsonValue = jsonObject.get(module.name)
                        ?.takeIf { it.isJsonObject }?.asJsonObject
                    val desiredToggle = if (jsonValue != null && jsonValue.get("Toggled")?.isJsonPrimitive == true) {
                        runCatching { jsonValue.get("Toggled").asBoolean }.getOrNull() ?: (info?.toggle ?: false)
                    } else {
                        info?.toggle ?: false
                    }
                    val desiredKey = if (jsonValue != null) safeInt(jsonValue.get("Key"), info?.keyCode ?: 0) else (info?.keyCode ?: 0)
                    val settingsObj = jsonValue?.let { extractSettingsObject(it.get("Settings")) }
                    for (setting in module.settings) {
                        val el = settingsObj?.get(setting.name)
                        val applied = if (el != null) {
                            try {
                                SettingJson.read(setting, el)
                            } catch (e: Exception) {
                                Oxygen.logger.warn("[ModuleConfig] 读取设置 ${module.name}.${setting.name} 失败: ${e.message}")
                                false
                            }
                        } else {
                            false
                        }
                        if (!applied) resetSetting(setting)
                    }
                    module.keyCode = desiredKey
                    module.toggle = desiredToggle
                    module.onConfigApplied()
                } catch (e: Exception) {
                    Oxygen.logger.warn("[ModuleConfig] 应用模块配置失败: ${e.message}")
                }
            }
        } finally {
            Module.applyingConfig = previous
        }
    }

    private fun extractSettingsObject(el: JsonElement?): JsonObject? {
        if (el == null) return null
        if (el.isJsonObject) return el.asJsonObject
        if (el.isJsonArray) return el.asJsonArray.firstOrNull { it.isJsonObject }?.asJsonObject
        return null
    }

    private fun safeInt(el: JsonElement?, fallback: Int): Int {
        if (el == null || !el.isJsonPrimitive) return fallback
        return runCatching { el.asInt }.getOrNull() ?: fallback
    }

    private fun resetSetting(setting: Setting<*>) {
        runCatching { setting.reset() }
            .onFailure { Oxygen.logger.warn("[ModuleConfig] 重置设置 ${setting.name} 失败: ${it.message}") }
    }

    override fun saveToFile(file: File): Boolean {
        val jsonObject = JsonObject()
        for (module in Oxygen.moduleManager.modules) {
            if (!runCatching { filter(module) }.getOrDefault(false)) continue
            val jsonModule = JsonObject()
            jsonModule.addProperty("Toggled", module.toggle)
            jsonModule.addProperty("Key", module.keyCode)
            if (module.settings.isNotEmpty()) {
                val jsonSetting = JsonObject()
                for (value in module.settings) {
                    runCatching { SettingJson.write(jsonSetting, value) }
                }
                val jsonArray = JsonArray()
                jsonArray.add(jsonSetting)
                jsonModule.add("Settings", jsonArray)
            }
            jsonObject.add(module.name, jsonModule)
        }
        return writeTo(file, jsonObject)
    }
}
