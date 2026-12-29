package org.oxygen.gui.hud.elements

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import org.oxygen.Oxygen
import org.oxygen.gui.hud.HudElement
import org.oxygen.gui.hud.HudSpace
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.managers.HudManager
import java.awt.Color
import kotlin.math.roundToInt

fun withAlpha(color: Color, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    return (color.rgb and 0xFFFFFF) or (a shl 24)
}

object LogoHudElement : HudElement("logo", "Watermark", 6f, 7f, defaultVisible = false) {

    val showCoords by booleanSetting("ShowCoords", true)

    val showFps by booleanSetting("ShowFPS", true)

    private val canvas = Canvas2D()

    override fun render(sr: ScaledResolution): Boolean {
        setSize(if (showCoords || showFps) 98f else 70f, 66f)
        if (!placed) {
            placeDefault(6f, 7f, sr)
        }

        val useBlur = HudManager.blur && BlurEngine.isAvailable()
        val blurred = useBlur && BlurEngine.panel(x, y, 98f, 60f)
            .tint(withAlpha(Color(0x25, 0x22, 0x29), 0.62f))
            .round(3f)
            .draw()

        val logoColor = if (blurred) 0xBFFFFFFF.toInt() else 0xBF000000.toInt()
        val space = HudSpace(sr)

        canvas.begin(sr)
        try {
            if (!blurred) {
                canvas.roundRect(space.vx(x), space.vy(y), space.vs(98f), space.vs(60f), space.vs(3f), 0x78FFFFFF)
            }
            canvas.rect(space.vx(x + 1f), space.vy(y + 32f), space.vs(96f), space.vs(1f), logoColor)

            space.drawText(canvas, Oxygen.NAME.uppercase(), x + 7f, y + 2f, 40f, logoColor)
            if (showCoords) {
                val player = mc.thePlayer
                val pos = if (player != null) {
                    "X:" + String.format("%.0f", player.posX) +
                            " Y:" + String.format("%.0f", player.posY) +
                            " Z:" + String.format("%.0f", player.posZ)
                } else {
                    "X:0 Y:0 Z:0"
                }
                space.drawText(canvas, pos, x + 2.5f, y + 34f, 20f, logoColor)
            }
            if (showFps) {
                space.drawText(canvas, "FPS:" + Minecraft.getDebugFPS(), x + 2.5f, y + 46f, 20f, logoColor)
            }
            canvas.flush()
        } finally {
            canvas.end()
        }
        return true
    }
}
