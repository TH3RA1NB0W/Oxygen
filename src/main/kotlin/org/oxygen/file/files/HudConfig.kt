package org.oxygen.file.files

import com.google.gson.JsonObject
import org.oxygen.Oxygen
import org.oxygen.file.FileConfig
import org.oxygen.gui.hud.HudElement
import org.oxygen.managers.HudManager
import org.oxygen.module.setting.Setting
import java.io.File

class HudConfig : FileConfig("HUD") {

    override fun applyFromDir(dir: File): Boolean = applyFromFile(File(dir, fileName))

    override fun applyFromFile(file: File): Boolean {
        val jsonObject = readJsonFile(file)?.takeIf { it.isJsonObject }?.asJsonObject
        if (jsonObject == null && file.isFile) {
            Oxygen.logger.warn("[HudConfig] ${file.name} 不是有效 JSON，HUD 配置内存回退默认（保留原文件）")
        }
        applySettings(HudManager.settings(), jsonObject?.get("Global")?.takeIf { it.isJsonObject }?.asJsonObject)
        HudManager.syncGlobalSettings()

        HudManager.elements.forEach { element ->
            runCatching {
                val jsonValue = jsonObject?.get(element.id)?.takeIf { it.isJsonObject }?.asJsonObject
                applySettings(element.settings(), jsonValue)
                if (element.layoutEditable) {
                    val anchorX = readFloat(jsonValue?.get("AnchorX"))
                    val anchorY = readFloat(jsonValue?.get("AnchorY"))
                    if (jsonValue != null && anchorX != null && anchorY != null) {
                        val anchorH = safeEnum(jsonValue.get("AnchorH"), HudElement.AnchorH.Left)
                        val anchorV = safeEnum(jsonValue.get("AnchorV"), HudElement.AnchorV.Top)
                        element.applyLayout(anchorH, anchorV, anchorX, anchorY)
                    } else {
                        element.resetLayoutToDefault()
                    }
                }
                val visEl = jsonValue?.get("Visible")
                element.visible = if (visEl != null && visEl.isJsonPrimitive) {
                    runCatching { visEl.asBoolean }.getOrDefault(element.defaultVisible)
                } else {
                    element.defaultVisible
                }
            }.onFailure {
                Oxygen.logger.warn("[HudConfig] 读取 HUD 元素 ${element.id} 配置失败: ${it.message}")
                element.resetConfigToDefaults()
            }
        }
        return jsonObject != null || !file.isFile
    }

    private fun applySettings(settings: List<Setting<*>>, jsonObject: JsonObject?) {
        for (setting in settings) {
            val element = jsonObject?.get(setting.name)
            val applied = element != null && runCatching {
                SettingJson.read(setting, element)
            }.getOrDefault(false)
            if (!applied) {
                runCatching { setting.reset() }
                    .onFailure { Oxygen.logger.warn("[HudConfig] 重置 HUD 设置 ${setting.name} 失败: ${it.message}") }
            }
        }
    }

    private fun readFloat(el: com.google.gson.JsonElement?): Float? {
        if (el == null || !el.isJsonPrimitive) return null
        return runCatching { el.asFloat.takeIf { f -> f.isFinite() } }.getOrNull()
    }

    override fun saveToFile(file: File): Boolean {
        val jsonObject = JsonObject()
        val globalObject = JsonObject()
        for (setting in HudManager.settings()) {
            runCatching { SettingJson.write(globalObject, setting) }
        }
        jsonObject.add("Global", globalObject)

        HudManager.elements.forEach { element ->
            val jsonValue = JsonObject()
            if (element.layoutEditable && element.placed) {
                jsonValue.addProperty("AnchorH", element.horizontalAnchor.name)
                jsonValue.addProperty("AnchorV", element.verticalAnchor.name)
                jsonValue.addProperty("AnchorX", element.anchorX)
                jsonValue.addProperty("AnchorY", element.anchorY)
            }
            for (setting in element.settings()) {
                runCatching { SettingJson.write(jsonValue, setting) }
            }
            jsonValue.addProperty("Visible", element.visible)
            jsonObject.add(element.id, jsonValue)
        }
        return writeTo(file, jsonObject)
    }

    private inline fun <reified T : Enum<T>> safeEnum(el: com.google.gson.JsonElement?, fallback: T): T {
        if (el == null || !el.isJsonPrimitive) return fallback
        return runCatching { enumValueOf<T>(el.asString) }.getOrDefault(fallback)
    }
}
