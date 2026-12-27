package org.oxygen.module.setting

import org.apache.logging.log4j.LogManager
import org.oxygen.module.setting.settings.BooleanSetting
import org.oxygen.module.setting.settings.ColorSetting
import org.oxygen.module.setting.settings.ItemSetting
import org.oxygen.module.setting.settings.ListSetting
import org.oxygen.module.setting.settings.ModeSetting
import org.oxygen.module.setting.settings.NumberSetting
import org.oxygen.module.setting.settings.TextSetting
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

abstract class Setting<V>(
    val name: String,
    protected var defaultValue: V,
    val visible: Visibility? = null,
    var onChanged: ((V) -> Unit)? = null
) : ReadWriteProperty<Any?, V> {

    @FunctionalInterface
    fun interface Visibility {
        fun check(): Boolean
    }

    private val extraVisible = CopyOnWriteArrayList<Visibility>()

    fun addVisibility(visibility: Visibility) {
        extraVisible.add(visibility)
    }

    protected abstract fun readValue(): V

    protected abstract fun writeValue(value: V)

    protected open fun isValid(value: V): Boolean {
        return true
    }

    fun accepts(value: V): Boolean {
        return isValid(value)
    }

    protected fun checkedValue(value: V): V {
        if (isValid(value)) {
            return value
        }
        LOGGER.warn("[Setting] $name 收到非法值 '$value'，已重置为默认值 '$defaultValue'")
        return defaultValue
    }

    protected fun fireChanged(value: V) {
        onChanged?.invoke(value)
    }

    fun isVisible(): Boolean {
        if (visible != null && !visible.check()) return false
        for (extra in extraVisible) {
            if (!extra.check()) return false
        }
        return true
    }

    fun reset() {
        writeValue(defaultValue)
    }

    override fun getValue(thisRef: Any?, property: KProperty<*>): V {
        return readValue()
    }

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: V) {
        writeValue(value)
    }

    fun getBooleanSetting(): BooleanSetting? {
        return this as? BooleanSetting
    }

    fun getNumberSetting(): NumberSetting? {
        return this as? NumberSetting
    }

    fun getModeSetting(): ModeSetting? {
        return if (this is ModeSetting) {
            this
        } else null
    }

    fun getTextSetting(): TextSetting? = this as? TextSetting

    fun getColorSetting(): ColorSetting? = this as? ColorSetting

    fun getItemSetting(): ItemSetting? = this as? ItemSetting

    fun getListSetting(): ListSetting? = this as? ListSetting

    private companion object {
        val LOGGER = LogManager.getLogger("Oxygen")
    }
}
