package org.oxygen.module.setting.settings

import org.oxygen.module.setting.Setting
import java.awt.Color

class ColorSetting @JvmOverloads constructor(
    name: String,
    initialValue: Int,
    val allowAlpha: Boolean = true,
    visible: Visibility? = null,
    onChanged: ((Int) -> Unit)? = null
) : Setting<Int>(name, initialValue, visible, onChanged) {

    var value: Int = normalize(initialValue)
        set(v) {
            val next = checkedValue(normalize(v))
            if (field == next) {
                return
            }
            field = next
            fireChanged(next)
        }

    override fun readValue(): Int = value

    override fun writeValue(value: Int) {
        this.value = value
    }

    private fun normalize(color: Int): Int =
        if (allowAlpha) color else (color or 0xFF000000.toInt())

    val alpha: Int get() = (value ushr 24) and 0xFF
    val red: Int get() = (value shr 16) and 0xFF
    val green: Int get() = (value shr 8) and 0xFF
    val blue: Int get() = value and 0xFF
    val rgb: Int get() = value and 0xFFFFFF

    fun toAwtColor(): Color = Color(red, green, blue, alpha)
}
