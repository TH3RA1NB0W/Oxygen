package org.oxygen.utils.keystrokes

import net.minecraft.client.settings.KeyBinding
import org.lwjgl.input.Keyboard

class Key(
    private val key: KeyBinding,
    xOffset: Int,
    yOffset: Int
) : KeyStrokeButton(xOffset, yOffset) {

    override val name: String
        get() = Keyboard.getKeyName(key.keyCode) ?: ""

    override val pressed: Boolean
        get() = key.isKeyDown

    val isSpace: Boolean
        get() = name == SPACE_NAME

    override val width: Int
        get() = if (isSpace) SPACE_WIDTH else 22

    override val height: Int
        get() = if (isSpace) SPACE_HEIGHT else 22

    companion object {
        const val SPACE_NAME = "SPACE"
        const val SPACE_WIDTH = 70
        const val SPACE_HEIGHT = 11
        const val SPACE_LINE_INSET = 18
    }
}
