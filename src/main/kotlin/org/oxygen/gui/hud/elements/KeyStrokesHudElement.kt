package org.oxygen.gui.hud.elements

import net.minecraft.client.gui.ScaledResolution
import org.lwjgl.input.Mouse
import org.oxygen.event.events.ClickMouseEvent
import org.oxygen.gui.hud.HudElement
import org.oxygen.gui.hud.HudSpace
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.utils.keystrokes.Key
import org.oxygen.utils.keystrokes.KeyStrokeButton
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

    private val canvas = Canvas2D()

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
        drawAt(sr, x.roundToInt(), y.roundToInt())
        return true
    }

    private fun drawAt(sr: ScaledResolution, x: Int, y: Int) {
        val textColor = Color.WHITE.rgb
        val rainbow = Rainbow
            .getColorValue(saturation.toFloat(), brightness.toFloat(), RainbowValue.toFloat())
            .rgb or OPAQUE_ALPHA

        val space = HudSpace(sr)
        canvas.begin(sr)
        try {
            for (i in 0..3) drawKey(canvas, space, movementKeys[i], x, y, textColor, rainbow)
            for (button in mouseButtons) drawMouseButton(canvas, space, button, x, y, textColor, rainbow)
            drawKey(canvas, space, movementKeys[4], x, y, textColor, rainbow)
            canvas.flush()
        } finally {
            canvas.end()
        }
        Rainbow.addValue(0.2f * rainbowSpeed.toFloat())
    }

    private fun drawBoxBase(
        canvas: Canvas2D,
        space: HudSpace,
        button: KeyStrokeButton,
        left: Int,
        top: Int,
        rainbow: Int
    ) {
        val vx = space.vx(left.toFloat())
        val vy = space.vy(top.toFloat())
        val vw = space.vs(button.boxWidth.toFloat())
        val vh = space.vs(button.boxHeight.toFloat())
        if (backgroundRainbow) {
            canvas.rect(vx, vy, vw, vh, rainbow)
        }
        val level = button.background
        canvas.rect(vx, vy, vw, vh, BG_ALPHA or (level shl 16) or (level shl 8) or level)
        if (!rect) return
        val color = if (rectRainbow) rainbow else OPAQUE_WHITE
        val thickness = space.vs(1f)
        canvas.rect(vx, vy, vw, thickness, color)
        canvas.rect(vx, vy + vh - thickness, vw, thickness, color)
        canvas.rect(vx, vy, thickness, vh, color)
        canvas.rect(vx + vw - thickness, vy, thickness, vh, color)
    }

    private fun drawKey(
        canvas: Canvas2D,
        space: HudSpace,
        key: Key,
        x: Int,
        y: Int,
        textColor: Int,
        rainbow: Int
    ) {
        key.updateAnimation()
        val left = x + key.offsetX
        val top = y + key.offsetY
        drawBoxBase(canvas, space, key, left, top, rainbow)

        val color = key.dimText(textColor)
        if (key.isSpace) {
            canvas.rect(
                space.vx((left + Key.SPACE_LINE_INSET).toFloat()),
                space.vy((top + 5).toFloat()),
                space.vs((Key.SPACE_WIDTH - Key.SPACE_LINE_INSET * 2).toFloat()),
                space.vs(1f),
                color
            )
            return
        }

        val label = key.name
        val textWidth = space.textWidth(label, 18f)
        space.drawText(canvas, label, left + 12f - textWidth / 2f, (top + 5).toFloat(), 18f, color)
    }

    private fun drawMouseButton(
        canvas: Canvas2D,
        space: HudSpace,
        button: MouseButton,
        x: Int,
        y: Int,
        textColor: Int,
        rainbow: Int
    ) {
        button.updateAnimation()
        val left = x + button.offsetX
        val top = y + button.offsetY
        drawBoxBase(canvas, space, button, left, top, rainbow)

        val cps = button.currentCps()
        if (mode.equals("Low", true)) {
            val label = button.name
            val labelWidth = space.textWidth(label, 18f)
            space.drawText(canvas, label, left + 18f - labelWidth / 2f, (top + 3).toFloat(), 18f, button.dimText(textColor))

            val cpsText = "$cps CPS"
            val cpsWidth = space.textWidth(cpsText, 12f)
            space.drawText(canvas, cpsText, left + 17f - cpsWidth / 2f, (top + 12).toFloat(), 12f, button.dimText(0xFFFFFF))
            return
        }

        val text = if (cps == 0) button.name else "$cps CPS"
        val textWidth = space.textWidth(text, 18f)
        space.drawText(
            canvas, text,
            left + (if (cps == 0) 18f else 17f) - textWidth / 2f,
            (top + if (cps == 0) 5 else 6).toFloat(),
            18f,
            button.dimText(textColor)
        )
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

    private const val OPAQUE_ALPHA = -0x1000000
    private const val OPAQUE_WHITE = 0xFFFFFFFF.toInt()
    private const val BG_ALPHA = 0x78000000
}
