package org.oxygen.module.setting.settings

import org.oxygen.module.setting.Setting

class NumberSetting @JvmOverloads constructor(
    name: String,
    initialValue: Double,
    val minValue: Double,
    val maxValue: Double,
    val step: Double,
    visible: Visibility? = null,
    onChanged: ((Double) -> Unit)? = null
) : Setting<Double>(name, initialValue, visible, onChanged) {

    var value: Double = checkedValue(initialValue)
        set(v) {
            val next = checkedValue(v)
            if (field == next) {
                return
            }
            field = next
            fireChanged(next)
        }

    override fun readValue(): Double {
        return value
    }

    override fun writeValue(value: Double) {
        this.value = value
    }

    /** Config-load setter: clamps finite values into [min, max] instead of resetting out-of-range values to default. */
    internal fun setFromConfig(v: Double) {
        if (v.isNaN() || v.isInfinite()) {
            value = defaultValue
            return
        }
        value = if (minValue <= maxValue) v.coerceIn(minValue, maxValue) else v
    }

    override fun isValid(value: Double): Boolean {
        if (value.isNaN() || value.isInfinite()) {
            return false
        }
        if (minValue > maxValue) {
            return true
        }
        return value in minValue..maxValue
    }
}
