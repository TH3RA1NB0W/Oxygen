package org.oxygen.module.setting.settings

import org.oxygen.module.setting.Setting

class ModeSetting @JvmOverloads constructor(
    name: String,
    initialValue: String,
    options: Array<String> = emptyArray(),
    visible: Visibility? = null,
    onChanged: ((String) -> Unit)? = null
) : Setting<String>(name, initialValue, visible, onChanged) {

    private val modes = ArrayList<String>()

    init {
        modes.addAll(options)
    }

    var value: String = checkedValue(initialValue)
        set(v) {
            val next = canonicalize(checkedValue(v))
            if (field == next) {
                return
            }
            field = next
            fireChanged(next)
        }

    override fun readValue(): String {
        return value
    }

    override fun writeValue(value: String) {
        this.value = value
    }

    override fun isValid(value: String): Boolean {
        if (modes.isEmpty()) {
            return value.equals(defaultValue, ignoreCase = true)
        }
        return modes.any { it.equals(value, ignoreCase = true) }
    }

    private fun canonicalize(value: String): String {
        return modes.firstOrNull { it.equals(value, ignoreCase = true) } ?: value
    }

    fun getOptions(): ArrayList<String> {
        return ArrayList(modes)
    }

    fun addValue(value: String) {
        modes.add(value)
    }

    fun addAllValue(value: ArrayList<String>) {
        modes.addAll(value)
    }

    fun getCurrentModeIndex(): Int {
        var index = 0
        for (s in modes) {
            if (s.equals(value, ignoreCase = true)) {
                return index
            }
            index++
        }
        return index
    }

    fun setMode(name: String): Boolean {
        val matched = modes.firstOrNull { it.equals(name, ignoreCase = true) }
        value = matched ?: name
        return matched != null
    }
}
