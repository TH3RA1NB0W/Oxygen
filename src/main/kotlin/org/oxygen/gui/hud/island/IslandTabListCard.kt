package org.oxygen.gui.hud.island

import net.minecraft.client.gui.GuiPlayerTabOverlay
import net.minecraft.client.network.NetworkPlayerInfo
import net.minecraft.scoreboard.IScoreObjectiveCriteria
import net.minecraft.scoreboard.ScoreObjective
import net.minecraft.util.IChatComponent
import net.minecraft.world.WorldSettings
import org.oxygen.gui.hud.HudSpace
import org.oxygen.injection.interfaces.IMixinGuiPlayerTabOverlay
import org.oxygen.utils.Lang
import org.oxygen.utils.MinecraftWrapper
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Epsilon Island player-list card, shown while the player-list key (Tab) is held. Ported to the
 * 1.8.9 APIs: vanilla tab-list sorting/name formatting, header/footer components, scoreboard list
 * objective, ping bars and skin heads, rendered as a morphing card inside the island container.
 */
class IslandTabListCard : IslandCard(5) {

    private data class Segment(val text: String, val color: Int, val width: Float)
    private data class TabEntry(
        val display: List<Segment>,
        val skin: net.minecraft.util.ResourceLocation?,
        val latency: Int,
        val scoreText: String?,
        val scoreWidth: Float
    )

    private val entries = ArrayList<TabEntry>()
    private val headerLines = ArrayList<List<Segment>>()
    private val footerLines = ArrayList<List<Segment>>()
    private val columnWidths = FloatArray(MAX_COLS)

    private var columns = 1
    private var rows = 0
    private var maxNameWidth = 0f
    private var maxScoreWidth = 0f
    private var listWidth = 0f
    private var listHeight = 0f
    private var headerBoxHeight = 0f
    private var footerBoxHeight = 0f
    private var showScore = false

    fun prepare(space: HudSpace, deltaMs: Float, screenWidth: Float, screenHeight: Float) {
        entries.clear()
        headerLines.clear()
        footerLines.clear()
        maxNameWidth = 0f
        maxScoreWidth = 0f
        columns = 1
        rows = 0

        val net = MinecraftWrapper.mc.netHandler
        val infos = if (net == null) emptyList() else {
            GuiPlayerTabOverlay.field_175252_a.sortedCopy(net.playerInfoMap)
        }

        val world = MinecraftWrapper.world
        val scoreboard = world?.scoreboard
        val objective: ScoreObjective? = scoreboard?.getObjectiveInDisplaySlot(0)
        showScore = objective != null && objective.renderType != IScoreObjectiveCriteria.EnumRenderType.HEARTS

        val tabOverlay = MinecraftWrapper.mc.ingameGUI.tabList
        for (info in infos) {
            val spectator = info.gameType == WorldSettings.GameType.SPECTATOR
            val defaultColor = if (spectator) IslandPalette.TEXT_MUTED else IslandPalette.TEXT_PRIMARY
            val rawName = tabOverlay.getPlayerName(info) ?: info.gameProfile.name
            val display = parseFormatted(rawName, defaultColor, space)
            val displayWidth = segmentsWidth(display)
            var scoreText: String? = null
            var scoreWidth = 0f
            if (showScore && objective != null && scoreboard != null && !spectator) {
                val score = runCatching {
                    scoreboard.getValueFromObjective(info.gameProfile.name, objective)?.scorePoints
                }.getOrNull()
                if (score != null) {
                    scoreText = score.toString()
                    scoreWidth = space.textWidth(scoreText, ROW_FONT)
                }
            }
            entries.add(TabEntry(display, info.locationSkin, info.responseTime, scoreText, scoreWidth))
            maxNameWidth = max(maxNameWidth, displayWidth)
            maxScoreWidth = max(maxScoreWidth, scoreWidth)
        }

        val maxRows = ((screenHeight - 80f) / ROW_HEIGHT).toInt().coerceIn(3, MAX_ROWS_PER_COL)
        val total = min(entries.size, MAX_COLS * maxRows)
        while (entries.size > total) entries.removeAt(entries.size - 1)

        var computedColumns = 1
        while (computedColumns < MAX_COLS && ceil(total / computedColumns.toDouble()) > maxRows) {
            computedColumns++
        }
        columns = computedColumns
        rows = if (total == 0) 0 else ceil(total.toDouble() / columns.toDouble()).toInt()

        val gapsWidth = COL_GAP * max(0, columns - 1)
        val screenMaxWidth = max(1f, screenWidth - 50f)
        val maxColumnWidth = max(1f, (screenMaxWidth - gapsWidth) / columns)
        val baseRowWidth = INNER_PAD_X * 2f + HEAD_SIZE + HEAD_GAP + maxNameWidth +
                (if (showScore) SCORE_GAP + maxScoreWidth else 0f) + PING_GAP + PING_ICON_WIDTH
        val columnWidth = min(baseRowWidth, maxColumnWidth)
        for (i in 0 until MAX_COLS) columnWidths[i] = columnWidth
        var contentWidth = columnWidth * columns + gapsWidth

        val accessor = tabOverlay as? IMixinGuiPlayerTabOverlay
        parseHeaderFooter(accessor?.getOxygenHeader(), headerLines, space)
        parseHeaderFooter(accessor?.getOxygenFooter(), footerLines, space)

        headerBoxHeight = if (headerLines.isEmpty()) 0f else headerLines.size * HEADER_LINE_HEIGHT + HEADER_PAD_Y * 2f
        footerBoxHeight = if (footerLines.isEmpty()) 0f else footerLines.size * HEADER_LINE_HEIGHT + HEADER_PAD_Y * 2f

        var maxLineWidth = 0f
        for (line in headerLines) maxLineWidth = max(maxLineWidth, segmentsWidth(line))
        for (line in footerLines) maxLineWidth = max(maxLineWidth, segmentsWidth(line))

        listWidth = max(contentWidth, maxLineWidth + INNER_PAD_X * 2f)
        if (listWidth > contentWidth && columns > 0) {
            val extraPerColumn = (listWidth - contentWidth) / columns
            for (i in 0 until columns) columnWidths[i] += extraPerColumn
            contentWidth = listWidth
        }
        listHeight = max(1, rows) * ROW_HEIGHT + LIST_PAD_Y * 2f

        val headerBlock = if (headerLines.isEmpty()) 0f else headerBoxHeight + LINE_GAP
        val footerBlock = if (footerLines.isEmpty()) 0f else footerBoxHeight + LINE_GAP
        targetRadius = CONTAINER_RADIUS
        targetWidth = OUTER_PAD * 2f + listWidth
        targetHeight = OUTER_PAD * 2f + headerBlock + listHeight + footerBlock
    }

    override fun onDeactivated() {
        entries.clear()
        headerLines.clear()
        footerLines.clear()
    }

    override fun draw(draw: IslandDraw, width: Float, height: Float, alpha: Float) {
        val left = (width - listWidth) * 0.5f
        var y = OUTER_PAD

        if (headerLines.isNotEmpty()) {
            draw.roundRect(left, y, listWidth, headerBoxHeight, blockRadius(listWidth, headerBoxHeight), islandAlpha(0x10FFFFFF, alpha))
            drawCenteredLines(draw, headerLines, left, y, headerBoxHeight, alpha)
            y += headerBoxHeight + LINE_GAP
        }

        val listRadius = blockRadius(listWidth, listHeight)
        if (entries.isEmpty()) {
            draw.roundRect(left, y, listWidth, listHeight, listRadius, islandAlpha(ROW_EVEN, alpha))
            val text = Lang.tr("hud.island.tablist.empty")
            val textW = draw.textWidth(ROW_FONT, text)
            val textH = draw.textHeight(ROW_FONT)
            draw.text(
                ROW_FONT, text, left + (listWidth - textW) * 0.5f,
                y + (listHeight - textH) * 0.5f,
                islandAlpha(IslandPalette.TEXT_PRIMARY, alpha)
            )
            y += listHeight + LINE_GAP
        } else {
            val baseColor = if (rows % 2 == 0) ROW_ODD else ROW_EVEN
            draw.roundRect(left, y, listWidth, listHeight, listRadius, islandAlpha(baseColor, alpha))
            draw.withClip(left, y, listWidth, listHeight) {
                var columnX = left
                for (column in 0 until columns) {
                    drawColumn(draw, column, columnX, y + LIST_PAD_Y, columnWidths[column], alpha)
                    columnX += columnWidths[column] + COL_GAP
                }
            }
            y += listHeight + LINE_GAP
        }

        if (footerLines.isNotEmpty()) {
            draw.roundRect(left, y, listWidth, footerBoxHeight, blockRadius(listWidth, footerBoxHeight), islandAlpha(0x10FFFFFF, alpha))
            drawCenteredLines(draw, footerLines, left, y, footerBoxHeight, alpha)
        }
    }

    private fun drawColumn(draw: IslandDraw, column: Int, columnX: Float, top: Float, columnWidth: Float, alpha: Float) {
        for (row in 0 until rows) {
            val index = row + column * rows
            if (index >= entries.size) break
            drawEntry(draw, entries[index], columnX, top + row * ROW_HEIGHT, columnWidth, alpha)
        }
    }

    private fun drawEntry(draw: IslandDraw, entry: TabEntry, cellX: Float, cellY: Float, cellWidth: Float, alpha: Float) {
        val centerY = cellY + ROW_HEIGHT * 0.5f
        var x = cellX + INNER_PAD_X
        val headY = centerY - HEAD_SIZE * 0.5f

        val skin = entry.skin
        val headTex = if (skin != null) textureId(skin) else 0
        if (headTex != 0) {
            draw.texture(
                headTex, x, headY, HEAD_SIZE, HEAD_SIZE, HEAD_RADIUS,
                8f / 64f, 8f / 64f, 16f / 64f, 16f / 64f,
                islandAlpha(0xFFFFFFFF.toInt(), alpha)
            )
            // Hat overlay layer (only visible when the player enables HAT) is ignored for simplicity;
            // the base face already reads clearly at this size.
        } else {
            draw.roundRect(x, headY, HEAD_SIZE, HEAD_SIZE, HEAD_RADIUS, islandAlpha(IslandPalette.SURFACE_SUBTLE, alpha))
        }
        draw.outline(x, headY, HEAD_SIZE, HEAD_SIZE, HEAD_RADIUS, 0.5f, islandAlpha(IslandPalette.OUTLINE, alpha))
        x += HEAD_SIZE + HEAD_GAP

        val textH = draw.textHeight(ROW_FONT)
        val textTop = centerY - textH * 0.5f
        for (segment in entry.display) {
            draw.text(ROW_FONT, segment.text, x, textTop, islandAlpha(segment.color, alpha))
            x += segment.width
        }

        val right = cellX + cellWidth - INNER_PAD_X
        val pingX = right - PING_ICON_WIDTH
        drawPing(draw, pingX, centerY, entry.latency, alpha)

        val scoreText = entry.scoreText
        if (scoreText != null) {
            val scoreX = pingX - SCORE_GAP - entry.scoreWidth
            draw.text(ROW_FONT, scoreText, scoreX, textTop, islandAlpha(IslandPalette.SCORE, alpha))
        }
    }

    private fun drawPing(draw: IslandDraw, x: Float, centerY: Float, latency: Int, alpha: Float) {
        val strength = when {
            latency < 0 -> 0
            latency < 150 -> 5
            latency < 300 -> 4
            latency < 600 -> 3
            latency < 1000 -> 2
            else -> 1
        }
        val active = when {
            strength >= 4 -> IslandPalette.SUCCESS
            strength >= 2 -> IslandPalette.WARNING
            else -> IslandPalette.DANGER
        }
        val bottom = centerY + PING_MAX_HEIGHT * 0.5f
        for (i in 1..5) {
            val barHeight = PING_MAX_HEIGHT / 5f * i
            val barX = x + (i - 1) * (PING_BAR_WIDTH + PING_BAR_GAP)
            val color = if (i <= strength) active else IslandPalette.TRACK
            draw.roundRect(barX, bottom - barHeight, PING_BAR_WIDTH, barHeight, 0.5f, islandAlpha(color, alpha))
        }
    }

    private fun drawCenteredLines(
        draw: IslandDraw, lines: List<List<Segment>>, left: Float, top: Float, boxHeight: Float, alpha: Float
    ) {
        val contentHeight = lines.size * HEADER_LINE_HEIGHT
        val contentTop = top + (boxHeight - contentHeight) * 0.5f
        val textH = draw.textHeight(HEADER_FONT)
        for (i in lines.indices) {
            val line = lines[i]
            var x = (left + (listWidth - segmentsWidth(line)) * 0.5f).roundToInt().toFloat()
            val textTop = contentTop + i * HEADER_LINE_HEIGHT + (HEADER_LINE_HEIGHT - textH) * 0.5f
            for (segment in line) {
                draw.text(HEADER_FONT, segment.text, x, textTop, islandAlpha(segment.color, alpha))
                x += segment.width
            }
        }
    }

    private fun blockRadius(width: Float, height: Float): Float = min(INNER_RADIUS, min(width, height) * 0.5f)

    private fun textureId(texture: net.minecraft.util.ResourceLocation): Int {
        return try {
            MinecraftWrapper.mc.textureManager.bindTexture(texture)
            MinecraftWrapper.mc.textureManager.getTexture(texture)?.glTextureId ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun parseHeaderFooter(
        component: IChatComponent?,
        output: MutableList<List<Segment>>,
        space: HudSpace
    ) {
        if (component == null) return
        val raw = runCatching { component.formattedText }.getOrNull() ?: return
        for (line in raw.split('\n')) {
            val segments = parseFormatted(line.trimEnd('\r'), 0xFFFFFFFF.toInt(), space)
            if (segments.isNotEmpty() && segments.any { it.text.isNotBlank() }) {
                output.add(segments)
            }
        }
    }

    private fun parseFormatted(text: String, defaultColor: Int, space: HudSpace): List<Segment> {
        val out = ArrayList<Segment>()
        val builder = StringBuilder()
        var color = defaultColor

        fun flush() {
            if (builder.isEmpty()) return
            val s = builder.toString()
            builder.setLength(0)
            out.add(Segment(s, color, space.textWidth(s, ROW_FONT)))
        }

        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\u00a7' && i + 1 < text.length) {
                val code = text[i + 1].lowercaseChar()
                if (code == 'x' && i + 13 < text.length) {
                    var hex = 0
                    var ok = true
                    var j = i + 2
                    for (k in 0 until 6) {
                        if (j + 1 >= text.length || text[j] != '\u00a7') {
                            ok = false
                            break
                        }
                        val digit = Character.digit(text[j + 1], 16)
                        if (digit < 0) {
                            ok = false
                            break
                        }
                        hex = hex * 16 + digit
                        j += 2
                    }
                    if (ok) {
                        flush()
                        color = 0xFF000000.toInt() or hex
                        i += 14
                        continue
                    }
                }
                val mapped = legacyColor(code)
                if (mapped != 0) {
                    flush()
                    color = mapped
                } else if (code == 'r') {
                    flush()
                    color = defaultColor
                } else if (code in 'k'..'o') {
                    flush()
                }
                i += 2
                continue
            }
            builder.append(c)
            i++
        }
        flush()
        return out
    }

    private fun segmentsWidth(segments: List<Segment>): Float {
        var width = 0f
        for (segment in segments) width += segment.width
        return width
    }

    private fun legacyColor(code: Char): Int = when (code) {
        '0' -> 0xFF000000.toInt()
        '1' -> 0xFF0000AA.toInt()
        '2' -> 0xFF00AA00.toInt()
        '3' -> 0xFF00AAAA.toInt()
        '4' -> 0xFFAA0000.toInt()
        '5' -> 0xFFAA00AA.toInt()
        '6' -> 0xFFFFAA00.toInt()
        '7' -> 0xFFAAAAAA.toInt()
        '8' -> 0xFF555555.toInt()
        '9' -> 0xFF5555FF.toInt()
        'a' -> 0xFF55FF55.toInt()
        'b' -> 0xFF55FFFF.toInt()
        'c' -> 0xFFFF5555.toInt()
        'd' -> 0xFFFF55FF.toInt()
        'e' -> 0xFFFFFF55.toInt()
        'f' -> 0xFFFFFFFF.toInt()
        else -> 0
    }

    private companion object {
        /** Epsilon TabListInstance: ROW_SCALE = 10.6 * UI_SCALE(0.7) = 7.42 em px. */
        private val ROW_FONT = islandFont(7.42f)
        /** Epsilon TabListInstance: HEADER_SCALE = 12.2 * UI_SCALE(0.7) = 8.54 em px. */
        private val HEADER_FONT = islandFont(8.54f)
        private const val OUTER_PAD = 8f
        private const val CONTAINER_RADIUS = 15f
        private const val INNER_RADIUS = 8f
        private const val INNER_PAD_X = 7f
        private const val LIST_PAD_Y = 5f
        private const val HEADER_PAD_Y = 5f
        private const val ROW_HEIGHT = 19f
        private const val HEADER_LINE_HEIGHT = 16.5f
        private const val COL_GAP = 7f
        private const val LINE_GAP = 5f
        private const val MAX_ROWS_PER_COL = 20
        private const val MAX_COLS = 4
        private const val HEAD_SIZE = 12f
        private const val HEAD_RADIUS = 2.5f
        private const val HEAD_GAP = 5.5f
        private const val PING_GAP = 7f
        private const val PING_ICON_WIDTH = 13.5f
        private const val PING_BAR_WIDTH = 2.1f
        private const val PING_BAR_GAP = 1.1f
        private const val PING_MAX_HEIGHT = 9.5f
        private const val SCORE_GAP = 7f

        private const val ROW_EVEN = 0x14FFFFFF
        private const val ROW_ODD = 0x0EFFFFFF
    }
}
