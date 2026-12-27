package org.oxygen.module.setting.settings

import org.oxygen.module.setting.Setting

class TextSetting @JvmOverloads constructor(
    name: String,
    initialValue: String,
    val maxLength: Int = 256,
    visible: Visibility? = null,
    onChanged: ((String) -> Unit)? = null
) : Setting<String>(name, initialValue, visible, onChanged) {

    var value: String = checkedValue(initialValue)
        set(v) {
            val next = checkedValue(v)
            if (field == next) {
                return
            }
            field = next
            fireChanged(next)
        }

    override fun readValue(): String = value

    override fun writeValue(value: String) {
        this.value = value
    }

    override fun isValid(value: String): Boolean = value.length <= maxLength
}
