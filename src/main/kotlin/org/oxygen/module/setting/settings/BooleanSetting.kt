package org.oxygen.module.setting.settings

import org.oxygen.module.setting.Setting

class BooleanSetting @JvmOverloads constructor(
    name: String,
    initialValue: Boolean,
    visible: Visibility? = null,
    onChanged: ((Boolean) -> Unit)? = null
) : Setting<Boolean>(name, initialValue, visible, onChanged) {

    var value: Boolean = initialValue
        set(v) {
            val next = checkedValue(v)
            if (field == next) {
                return
            }
            field = next
            fireChanged(next)
        }

    override fun readValue(): Boolean {
        return value
    }

    override fun writeValue(value: Boolean) {
        this.value = value
    }

    fun toggle() {
        value = !value
    }
}
