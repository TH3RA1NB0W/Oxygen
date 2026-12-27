package org.oxygen.gui.hud.elements

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import org.oxygen.Oxygen
import org.oxygen.gui.hud.HudElement
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.managers.HudManager
import org.oxygen.utils.render.ColorUtils
import org.oxygen.utils.render.RenderUtil
import java.awt.Color
import kotlin.math.roundToInt

fun withAlpha(color: Color, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    return (color.rgb and 0xFFFFFF) or (a shl 24)
}

object LogoHudElement : HudElement("logo", "Watermark", 6f, 7f) {

    val showCoords by booleanSetting("ShowCoords", true)

    val showFps by booleanSetting("ShowFPS", true)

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
        if (!blurred) {
            RenderUtil.drawRoundedRect2(
                x, y, x + 98f, y + 60f,
                Color(255, 255, 255, 120).rgb, Color(255, 255, 255, 120).rgb
            )
        }

        val logoColor = if (blurred)
            RenderUtil.reAlpha(ColorUtils.WHITE.color, 0.75f)
        else
            RenderUtil.reAlpha(ColorUtils.BLACK.color, 0.75f)

        val fontmanager = Oxygen.fontmanager
        fontmanager.font(40).drawString(Oxygen.NAME.uppercase(), x + 7f, y + 2f, logoColor)
        RenderUtil.drawRect(
            (x + 1f).toDouble(), (y + 33f).toDouble(),
            (x + 97f).toDouble(), (y + 32f).toDouble(), logoColor
        )

        if (showCoords) {
            val player = mc.thePlayer
            val pos = if (player != null) {
                "X:" + String.format("%.0f", player.posX) +
                        " Y:" + String.format("%.0f", player.posY) +
                        " Z:" + String.format("%.0f", player.posZ)
            } else {
                "X:0 Y:0 Z:0"
            }
            fontmanager.font(20).drawString(pos, x + 2.5f, y + 34f, logoColor)
        }
        if (showFps) {
            fontmanager.font(20).drawString("FPS:" + Minecraft.getDebugFPS(), x + 2.5f, y + 46f, logoColor)
        }
        return true
    }
}