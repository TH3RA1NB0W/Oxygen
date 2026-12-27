package org.oxygen.file.files

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import net.minecraft.item.ItemStack
import org.oxygen.module.setting.Setting
import org.oxygen.module.setting.settings.ItemSetting

/** Shared JSON codec for [Setting] values used by module configs and HUD component configs. */
internal object SettingJson {

    fun read(setting: Setting<*>, element: JsonElement): Boolean {
        if (element.isJsonNull) return false
        setting.getBooleanSetting()?.let {
            if (!element.isJsonPrimitive) return false
            it.value = element.asBoolean
            return true
        }
        setting.getNumberSetting()?.let {
            if (!element.isJsonPrimitive) return false
            val v = element.asDouble
            if (v.isNaN() || v.isInfinite()) return false
            it.setFromConfig(v)
            return true
        }
        setting.getModeSetting()?.let {
            if (!element.isJsonPrimitive) return false
            it.value = element.asString
            return true
        }
        setting.getTextSetting()?.let {
            if (!element.isJsonPrimitive) return false
            it.value = element.asString
            return true
        }
        setting.getColorSetting()?.let {
            val color = parseColor(element) ?: return false
            it.value = color
            return true
        }
        setting.getListSetting()?.let {
            if (!element.isJsonArray) return false
            val values = ArrayList<String>()
            for (entry in element.asJsonArray) {
                if (entry != null && entry.isJsonPrimitive) values.add(entry.asString)
            }
            it.value = values
            return true
        }
        setting.getItemSetting()?.let {
            if (!element.isJsonArray) return false
            val stacks = ArrayList<ItemStack>()
            for (entry in element.asJsonArray) {
                if (entry != null && entry.isJsonPrimitive) {
                    val stack = ItemSetting.byId(entry.asString, it.type) ?: continue
                    stacks.add(stack)
                }
            }
            it.value = stacks
            return true
        }
        return false
    }

    fun write(jsonObject: JsonObject, setting: Setting<*>) {
        when {
            setting.getBooleanSetting() != null -> jsonObject.addProperty(setting.name, setting.getBooleanSetting()!!.value)
            setting.getNumberSetting() != null -> jsonObject.addProperty(setting.name, setting.getNumberSetting()!!.value)
            setting.getModeSetting() != null -> jsonObject.addProperty(setting.name, setting.getModeSetting()!!.value)
            setting.getTextSetting() != null -> jsonObject.addProperty(setting.name, setting.getTextSetting()!!.value)
            setting.getColorSetting() != null -> {
                val color = setting.getColorSetting()!!.value
                jsonObject.addProperty(setting.name, String.format("#%08X", color))
            }
            setting.getListSetting() != null -> {
                val array = JsonArray()
                for (item in setting.getListSetting()!!.value) array.add(JsonPrimitive(item))
                jsonObject.add(setting.name, array)
            }
            setting.getItemSetting() != null -> {
                val array = JsonArray()
                for (stack in setting.getItemSetting()!!.value) {
                    val id = ItemSetting.idOf(stack) ?: continue
                    array.add(JsonPrimitive(id))
                }
                jsonObject.add(setting.name, array)
            }
        }
    }

    private fun parseColor(element: JsonElement): Int? {
        if (!element.isJsonPrimitive) return null
        val primitive: JsonPrimitive = element.asJsonPrimitive
        if (!primitive.isString) {
            return runCatching { primitive.asLong.toInt() }.getOrNull()
        }
        var text = primitive.asString.trim()
        if (text.startsWith("#")) text = text.substring(1)
        if (text.startsWith("0x", ignoreCase = true)) text = text.substring(2)
        return try {
            when (text.length) {
                6 -> 0xFF000000.toInt() or text.toLong(16).toInt()
                8 -> text.toLong(16).toInt()
                else -> null
            }
        } catch (_: NumberFormatException) {
            null
        }
    }
}
