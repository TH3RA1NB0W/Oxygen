package org.oxygen.gui.hud.elements

import org.oxygen.utils.MinecraftWrapper

import org.oxygen.Oxygen
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.effects.BlurEngine
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.scoreboard.ScorePlayerTeam
import org.oxygen.gui.hud.HudElement
import java.awt.Color
import kotlin.math.max
import kotlin.math.roundToInt

object ScoreboardHudElement : HudElement("scoreboard", "Scoreboard", 0f, 0f, defaultVisible = false) {

    val scale by numberSetting("Scale", 0.7, 0.5, 2.0, 0.05)
    val backgroundColor by colorSetting("BackgroundColor", Color(15, 15, 15, 145).rgb, true)
    val cornerRadius by numberSetting("CornerRadius", 6.0, 0.0, 20.0, 0.5)
    val backgroundBlur by booleanSetting("BackgroundBlur", true)
    val blurStrength by numberSetting("BlurStrength", 15.0, 1.0, 30.0, 1.0, { backgroundBlur })
    val dropShadow by booleanSetting("DropShadow", true)
    val shadowBlur by numberSetting("ShadowBlur", 8.0, 1.0, 30.0, 1.0, { dropShadow })
    val shadowColor by colorSetting("ShadowColor", Color(0, 0, 0, 80).rgb, true, { dropShadow })

    val replaceFrom by textSetting("ReplaceFrom", "", 128)
    val replaceTo by textSetting("ReplaceTo", "", 128)

    fun replaceText(text: String): String {
        val from = replaceFrom
        if (from.isEmpty()) return text
        return text.replace(from, replaceTo)
    }

    @JvmStatic
    fun shouldReplaceVanilla(): Boolean = visible

    private const val TITLE_FONT_SIZE = 22
        const val ENTRY_FONT_SIZE = 18

        const val PADDING_X = 10f
        const val PADDING_Y = 8f
        const val HEADER_GAP = 15f
        const val ENTRY_GAP = 2f
        const val SCORE_GAP = 8f

        const val HEADER_OVERLAY = 0x32000000
    private const val SCORE_COLOR = 0xE6FF5555.toInt()

    private data class Row(
        val name: String,
        val score: String,
        val nameWidth: Float,
        val scoreWidth: Float
    )

    private data class Frame(
        val scale: Float,
        val width: Float,
        val height: Float,
        val headerHeight: Float,
        val title: String,
        val titleWidth: Float,
        val titleHeight: Float,
        val titleFontSize: Int,
        val entryFontSize: Int,
        val rows: List<Row>,
        val entryHeight: Float
    )

    private val canvas = Canvas2D()

    override fun render(sr: ScaledResolution): Boolean {
        val frame = buildFrame() ?: return placeholder(sr)

        val w = frame.width
        val h = frame.height
        setSize(w, h)
        if (!placed) {
            placeDefault(sr.scaledWidth - w - 6f, (sr.scaledHeight - h) / 2f, sr)
        }

        drawPanel(sr, frame, w, h)
        drawTexts(frame)
        return true
    }

    private fun placeholder(sr: ScaledResolution): Boolean {
        val s = scale.toFloat().coerceIn(0.5f, 2f)
        val w = 140f * s
        val h = 80f * s
        setSize(w, h)
        if (!placed) {
            placeDefault(sr.scaledWidth - w - 6f, (sr.scaledHeight - h) / 2f, sr)
        }
        return false
    }

    private fun buildFrame(): Frame? {
        val world = MinecraftWrapper.world ?: return null
        val scoreboard = world.scoreboard ?: return null
        val objective = scoreboard.getObjectiveInDisplaySlot(1) ?: return null

        val title = replaceText(objective.displayName ?: "")
        val entries = scoreboard.getSortedScores(objective)
            .filter { it.playerName != null && !it.playerName.startsWith("#") }
            .sortedByDescending { it.scorePoints }
            .take(15)
        if (entries.isEmpty()) return null

        val s = scale.toFloat().coerceIn(0.5f, 2f)
        val titleSize = (TITLE_FONT_SIZE * s).roundToInt().coerceAtLeast(1)
        val entrySize = (ENTRY_FONT_SIZE * s).roundToInt().coerceAtLeast(1)
        val titleFont = Oxygen.fontmanager.font(titleSize)
        val entryFont = Oxygen.fontmanager.font(entrySize)

        val padX = PADDING_X * s
        val padY = PADDING_Y * s
        val headerGap = HEADER_GAP * s
        val entryGap = ENTRY_GAP * s
        val scoreGap = SCORE_GAP * s

        val titleWidth = titleFont.getStringWidth(title).toFloat()
        val titleHeight = titleFont.getHeight().toFloat()

        val rows = entries.map { score ->
            val name = score.playerName
            val team = scoreboard.getPlayersTeam(name)
            val formatted = replaceText(ScorePlayerTeam.formatPlayerName(team, name) ?: name)
            val scoreText = score.scorePoints.toString()
            Row(
                formatted,
                scoreText,
                entryFont.getStringWidth(formatted).toFloat(),
                entryFont.getStringWidth(scoreText).toFloat()
            )
        }

        var maxWidth = titleWidth
        for (row in rows) {
            maxWidth = max(maxWidth, row.nameWidth + row.scoreWidth + scoreGap)
        }
        val entryHeight = entryFont.getHeight().toFloat()
        val totalWidth = maxWidth + padX * 2f
        val totalHeight = padY * 2f + titleHeight + headerGap +
                rows.size * (entryHeight + entryGap) - entryGap

        return Frame(
            scale = s,
            width = totalWidth,
            height = totalHeight,
            headerHeight = titleHeight + padY * 2f,
            title = title,
            titleWidth = titleWidth,
            titleHeight = titleHeight,
            titleFontSize = titleSize,
            entryFontSize = entrySize,
            rows = rows,
            entryHeight = entryHeight
        )
    }

    private fun drawPanel(sr: ScaledResolution, frame: Frame, w: Float, h: Float) {
        val s = frame.scale
        val radius = cornerRadius.toFloat() * s
        var blurred = false

        if (backgroundBlur && BlurEngine.isAvailable()) {
            val panel = BlurEngine.panel(x, y, w, h)
                .round(radius)
                .tint(backgroundColor)
            if (dropShadow) {
                val sc = shadowColor
                val opacity = (((sc ushr 24) and 0xFF) / 255f).coerceIn(0f, 1f)
                panel.glow(sc and 0xFFFFFF, shadowBlur.toFloat() * s, opacity)
            } else {
                panel.noGlow()
            }
            val prevStrength = BlurEngine.strength
            BlurEngine.strength = (blurStrength / 15.0).toFloat().coerceIn(0f, 1f)
            try {
                blurred = panel.draw()
            } finally {
                BlurEngine.strength = prevStrength
            }
        }

        drawFlatRounded(sr, frame, w, h, radius, headerOnly = blurred)
    }

    private fun drawFlatRounded(
        sr: ScaledResolution,
        frame: Frame,
        w: Float,
        h: Float,
        radius: Float,
        headerOnly: Boolean
    ) {
        val t = VirtualCanvas.transform(sr)
        val sc = t.scale
        if (sc <= 0f) return

        val vx = (x - t.originX) / sc
        val vy = (y - t.originY) / sc
        val vw = w / sc
        val vh = h / sc
        val vr = radius / sc

        canvas.begin(sr)
        try {
            if (!headerOnly) {
                if (dropShadow) {
                    val scColor = shadowColor
                    val rgb = scColor and 0xFFFFFF
                    val alpha = (((scColor ushr 24) and 0xFF) / 255f).coerceIn(0f, 1f)
                    val blurV = (shadowBlur.toFloat() * frame.scale / sc).coerceAtLeast(0.5f)
                    val aByte = ((alpha * 0.6f).coerceIn(0f, 1f) * 255f).toInt() shl 24
                    canvas.shadow(vx, vy, vw, vh, vr, aByte or rgb, blurV, 0f)
                }
                canvas.roundRect(vx, vy, vw, vh, vr, backgroundColor)
            }
            val headerH = frame.headerHeight
            if (headerH > 0f) {
                canvas.roundRect(vx, vy, vw, headerH / sc, vr, HEADER_OVERLAY)
            }
            canvas.flush()
        } finally {
            canvas.end()
        }
    }

    private fun drawTexts(frame: Frame) {
        val titleFont = Oxygen.fontmanager.font(frame.titleFontSize)
        val entryFont = Oxygen.fontmanager.font(frame.entryFontSize)
        val s = frame.scale
        val padX = PADDING_X * s
        val padY = PADDING_Y * s
        val headerGap = HEADER_GAP * s
        val entryGap = ENTRY_GAP * s

        GlStateManager.pushMatrix()
        try {
            GlStateManager.translate(x, y, 0f)

            val titleX = (frame.width - frame.titleWidth) / 2f
            titleFont.drawString(frame.title, titleX, padY, 0xFFFFFFFF.toInt())

            var rowY = padY + frame.titleHeight + headerGap
            for (row in frame.rows) {
                entryFont.drawString(row.name, padX, rowY, 0xFFFFFFFF.toInt())
                entryFont.drawString(
                    row.score,
                    frame.width - padX - row.scoreWidth,
                    rowY,
                    SCORE_COLOR
                )
                rowY += frame.entryHeight + entryGap
            }
        } finally {
            GlStateManager.popMatrix()
            GlStateManager.color(1f, 1f, 1f, 1f)
        }
    }
}
