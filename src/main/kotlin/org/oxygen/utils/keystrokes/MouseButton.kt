package org.oxygen.utils.keystrokes

import org.lwjgl.input.Mouse

class MouseButton(
    private val button: Int,
    xOffset: Int,
    yOffset: Int
) : KeyStrokeButton(xOffset, yOffset) {

    private val clicks = ArrayList<Long>(16)

    override val name: String
        get() = BUTTON_NAMES.getOrElse(button) { "M$button" }

    override val pressed: Boolean
        get() = button in BUTTON_NAMES.indices && Mouse.isButtonDown(button)

    override val width: Int get() = 34
    override val height: Int get() = 22

    fun addClick() {
        val now = System.currentTimeMillis()
        clicks.add(now)
        prune(now)
    }

    fun currentCps(): Int {
        prune(System.currentTimeMillis())
        return clicks.size
    }

    private fun prune(now: Long) {
        clicks.removeAll { now - it >= CPS_WINDOW_MS }
    }

    private companion object {
        val BUTTON_NAMES = arrayOf("LMB", "RMB")
        const val CPS_WINDOW_MS = 1000L
    }
}
