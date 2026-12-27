package org.oxygen.gui.hud.elements

import net.minecraft.client.gui.ScaledResolution
import org.lwjgl.input.Mouse
import org.oxygen.event.events.ClickMouseEvent
import org.oxygen.gui.hud.HudElement
import org.oxygen.utils.keystrokes.Key
import org.oxygen.utils.keystrokes.MouseButton
import org.oxygen.utils.keystrokes.RainbowUtils
import java.awt.Color
import kotlin.math.roundToInt

object KeyStrokesHudElement : HudElement("keystrokes", "KeyStrokes", 0f, 0f, defaultVisible = false) {

    var mode by modeSetting("Mode", "Low", arrayOf("Low", "Click"))
    var backgroundRainbow by booleanSetting("BackGroundRainbow", false)
    var rectRainbow by booleanSetting("RectRainbow", true)
    var rect by booleanSetting("Rect", true)
    var saturation by numberSetting("Saturation", 0.5, 0.1, 1.0, 0.1)
    var brightness by numberSetting("Brightness", 0.9, 0.1, 1.0, 0.1)
    var RainbowValue by numberSetting("RainbowValue", 10.0, 1.0, 50.0, 1.0)
    var rainbowSpeed by numberSetting("RainbowSpeed", 5.0, 1.0, 50.0, 1.0)

    var Rainbow: RainbowUtils = RainbowUtils()

    private val movementKeys: Array<Key> = arrayOf(
        Key(mc.gameSettings.keyBindForward, 26, 2),
        Key(mc.gameSettings.keyBindLeft, 2, 26),
        Key(mc.gameSettings.keyBindBack, 26, 26),
        Key(mc.gameSettings.keyBindRight, 50, 26),
        Key(mc.gameSettings.keyBindJump, 2, 74)
    )
    private val mouseButtons: Array<MouseButton> = arrayOf(
        MouseButton(0, 2, 50),
        MouseButton(1, 38, 50)
    )

    override fun onClickMouse(event: ClickMouseEvent) {
        if (!Mouse.getEventButtonState()) {
            return
        }
        this.mouseButtons.getOrNull(event.button)?.addClick()
    }

    override fun render(sr: ScaledResolution): Boolean {
        setSize(boundsWidth().toFloat(), boundsHeight().toFloat())
        if (!placed) {
            placeDefault(15f, 170f, sr)
        } else {
            updatePosition(sr)
        }
        drawAt(x.roundToInt(), y.roundToInt())
        return true
    }

    fun drawAt(x: Int, y: Int) {
        val textColor = Color.WHITE.rgb

        val rainbow = Rainbow
            .getColorValue(saturation.toFloat(), brightness.toFloat(), RainbowValue.toFloat())
            .rgb or OPAQUE_ALPHA

        draw(x, y, textColor, rainbow)
        Rainbow.addValue(0.2f * rainbowSpeed.toFloat())
    }

    fun boundsWidth(): Int {
        var w = 0
        for (key in movementKeys) w = maxOf(w, key.offsetX + key.boxWidth)
        for (button in mouseButtons) w = maxOf(w, button.offsetX + button.boxWidth)
        return w
    }

    fun boundsHeight(): Int {
        var h = 0
        for (key in movementKeys) h = maxOf(h, key.offsetY + key.boxHeight)
        for (button in mouseButtons) h = maxOf(h, button.offsetY + button.boxHeight)
        return h
    }

    private fun draw(x: Int, y: Int, textColor: Int, rainbow: Int) {
        this.movementKeys[0].render(x, y, textColor, rainbow)
        this.movementKeys[1].render(x, y, textColor, rainbow)
        this.movementKeys[2].render(x, y, textColor, rainbow)
        this.movementKeys[3].render(x, y, textColor, rainbow)
        this.mouseButtons[0].render(x, y, textColor, rainbow)
        this.mouseButtons[1].render(x, y, textColor, rainbow)
        this.movementKeys[4].render(x, y, textColor, rainbow)
    }

    private const val OPAQUE_ALPHA = -0x1000000
}
