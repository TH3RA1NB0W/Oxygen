package org.oxygen.gui.hud.island

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import org.oxygen.Oxygen
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.gui.hud.HudSpace
import org.oxygen.gui.hud.elements.IslandHudElement
import org.oxygen.managers.HudManager
import org.oxygen.module.modules.world.Scaffold
import org.oxygen.utils.Lang
import org.oxygen.utils.MinecraftWrapper
import kotlin.math.max
import kotlin.math.min

/**
 * Epsilon-style "Dynamic Island" container: one frosted capsule that morphs its width, height and
 * corner radius between the idle watermark, the scaffold block ring, the player list and the music
 * now-playing card (priority Tab List > Scaffold Blocks > Music, like Epsilon's LandController).
 */
class IslandHudRenderer(private val hud: IslandHudElement) {

    private data class WmPart(val text: String, val color: Int, val width: Float, val glow: Boolean = false)

    private val canvas = Canvas2D()

    private val widthAnim = IslandAnim(0f)
    private val heightAnim = IslandAnim(0f)
    private val radiusAnim = IslandAnim(0f)
    private val watermarkAlpha = IslandAnim(0f)
    private val contentAlpha = IslandAnim(0f)

    private val scaffoldCard = IslandScaffoldCard()
    private val tabListCard = IslandTabListCard()
    private val musicCard = IslandMusicCard()
    private var previousCard: IslandCard? = null
    private var initialized = false
    private var lastNanos = 0L

    private var watermarkGroups: List<List<WmPart>> = emptyList()
    private var watermarkContentWidth = 0f

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    fun render(sr: ScaledResolution): Boolean {
        val player = MinecraftWrapper.player ?: return false
        val nowNs = System.nanoTime()
        val delta = if (lastNanos == 0L) 16f else min((nowNs - lastNanos) / 1_000_000f, 100f)
        lastNanos = nowNs
        val space = HudSpace(sr)

        // ---- pick the active card by Epsilon priority ----
        val scaffold = Oxygen.moduleManager.getModule("Scaffold") as? Scaffold
        val scaffoldStack = if (hud.scaffoldBlocks && scaffold?.toggle == true) scaffold.currentBlock else null
        val tabActive = hud.tabList &&
                !HudManager.editorOpen &&
                mc.currentScreen == null &&
                mc.gameSettings.keyBindPlayerList.isKeyDown()
        val track = if (hud.music) {
            IslandMusicService.ensureStarted()
            IslandMusicService.current
        } else {
            null
        }

        val card: IslandCard? = when {
            tabActive -> tabListCard
            scaffoldStack != null -> scaffoldCard
            track != null -> musicCard
            else -> null
        }
        if (card !== previousCard) {
            previousCard?.onDeactivated()
            card?.onActivated()
            previousCard = card
        }

        // ---- update watermark data (needed during its fade-out too) ----
        buildWatermark(space, player.name)

        // ---- target dimensions ----
        var targetW = WM_PAD_L + watermarkContentWidth + WM_PAD_R
        var targetH = WM_HEIGHT
        var targetR = WM_HEIGHT * 0.5f
        when (card) {
            tabListCard -> {
                tabListCard.prepare(space, delta, sr.scaledWidth.toFloat(), sr.scaledHeight.toFloat())
                targetW = tabListCard.targetWidth
                targetH = tabListCard.targetHeight
                targetR = tabListCard.targetRadius
            }
            scaffoldCard -> {
                scaffoldCard.prepare(space, delta, scaffoldStack!!)
                targetW = scaffoldCard.targetWidth
                targetH = scaffoldCard.targetHeight
                targetR = scaffoldCard.targetRadius
            }
            musicCard -> {
                musicCard.prepare(space, delta, track!!, sr.scaledWidth.toFloat())
                targetW = musicCard.targetWidth
                targetH = musicCard.targetHeight
                targetR = musicCard.targetRadius
            }
        }

        val hasContent = card != null
        if (!initialized) {
            initialized = true
            widthAnim.set(targetW)
            heightAnim.set(targetH)
            radiusAnim.set(targetR)
            watermarkAlpha.set(if (hasContent) 0f else 1f)
            contentAlpha.set(if (hasContent) 1f else 0f)
        } else {
            widthAnim.to(targetW, 240f, ::easeOutBack)
            heightAnim.to(targetH, 240f, ::easeOutBack)
            radiusAnim.to(targetR, 200f, ::easeOutCubic)
            watermarkAlpha.to(if (hasContent) 0f else 1f, 110f, ::easeOutCubic)
            contentAlpha.to(if (hasContent) 1f else 0f, 110f, ::easeOutCubic)
        }
        widthAnim.update(delta)
        heightAnim.update(delta)
        radiusAnim.update(delta)
        watermarkAlpha.update(delta)
        contentAlpha.update(delta)

        val curW = max(1f, widthAnim.value())
        val curH = max(1f, heightAnim.value())
        val curR = radiusAnim.value().coerceIn(0f, min(curW, curH) * 0.5f)

        hud.applyIslandLayout(sr, curW, curH)
        val x = hud.x
        val y = hud.y

        val blurred = HudManager.blur && BlurEngine.isAvailable() && try {
            BlurEngine.panel(x, y, curW, curH)
                .round(curR)
                .smooth()
                .tint(islandAlpha(SURFACE_HIGH, 0.70f))
                .noGlow()
                .draw()
        } catch (_: Throwable) {
            false
        }

        canvas.begin(sr)
        try {
            val draw = IslandDraw(canvas, space, x, y)
            if (!blurred) {
                draw.roundRect(0f, 0f, curW, curH, curR, islandAlpha(SURFACE_HIGH, 0.93f))
            }
            draw.outline(0f, 0f, curW, curH, curR, 1f, islandAlpha(0xFFFFFFFF.toInt(), 0.10f))

            val wmAlpha = watermarkAlpha.value()
            if (wmAlpha > 0.001f) {
                draw.withClip(0f, 0f, curW, curH) {
                    drawWatermark(draw, curW, curH, wmAlpha)
                }
            }
            val cAlpha = contentAlpha.value()
            val activeCard = card
            if (activeCard != null && cAlpha > 0.001f) {
                draw.withClip(0f, 0f, curW, curH) {
                    activeCard.draw(draw, curW, curH, cAlpha)
                }
            }
            canvas.flush()
        } finally {
            canvas.end()
        }
        return true
    }

    // ---- idle watermark ----

    private fun latencyMs(): Int {
        if (mc.isSingleplayer) return 0
        return try {
            val info = mc.netHandler?.getPlayerInfo(mc.thePlayer?.uniqueID)
            info?.responseTime ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun buildWatermark(space: HudSpace, playerName: String) {
        val ping = latencyMs()
        val pingColor = when {
            ping < 0 -> IslandPalette.TEXT_MUTED
            ping < 150 -> IslandPalette.SUCCESS
            ping < 300 -> IslandPalette.WARNING
            else -> IslandPalette.DANGER
        }
        val pingText = if (ping < 0) "--ms" else "${ping}ms"
        val server = if (mc.isSingleplayer) {
            Lang.tr("hud.island.singleplayer")
        } else {
            mc.currentServerData?.serverIP?.takeIf { it.isNotBlank() }
                ?: Lang.tr("hud.island.unknown_server")
        }
        val fps = Minecraft.getDebugFPS()

        fun part(text: String, color: Int, glow: Boolean = false) =
            WmPart(text, color, space.textWidth(text, WM_FONT), glow)

        val groups = ArrayList<List<WmPart>>(4)
        // Brand wordmark: pure white with a white outer glow (drawn by drawGlowText).
        groups.add(listOf(part("Oxygen", 0xFFFFFFFF.toInt(), glow = true)))
        groups.add(listOf(part(playerName, IslandPalette.TEXT_PRIMARY)))
        groups.add(listOf(part(pingText, pingColor), part(" to $server", IslandPalette.TEXT_PRIMARY)))
        groups.add(listOf(part("$fps fps", IslandPalette.TEXT_PRIMARY)))
        watermarkGroups = groups

        var width = 0f
        for (group in groups) {
            for (p in group) width += p.width
        }
        if (groups.size > 1) width += (groups.size - 1) * (WM_DOT_GAP * 2f + WM_DOT_SIZE)
        watermarkContentWidth = width
    }

    private fun drawWatermark(draw: IslandDraw, width: Float, height: Float, alpha: Float) {
        val groups = watermarkGroups
        if (groups.isEmpty()) return
        val centerY = height * 0.5f
        var cursorX = (width - watermarkContentWidth) * 0.5f + (WM_PAD_L - WM_PAD_R) * 0.5f
        val textH = draw.textHeight(WM_FONT)
        val textTop = centerY - textH * 0.5f

        for (i in groups.indices) {
            for (part in groups[i]) {
                if (part.glow) {
                    draw.text(
                        WM_FONT, part.text, cursorX, textTop, islandAlpha(part.color, alpha),
                        glowRadius = WM_GLOW_RADIUS, glowPasses = WM_GLOW_PASSES
                    )
                } else {
                    draw.text(WM_FONT, part.text, cursorX, textTop, islandAlpha(part.color, alpha))
                }
                cursorX += part.width
            }
            if (i + 1 < groups.size) {
                cursorX += WM_DOT_GAP
                draw.roundRect(
                    cursorX, centerY - WM_DOT_SIZE * 0.5f, WM_DOT_SIZE, WM_DOT_SIZE,
                    WM_DOT_SIZE * 0.5f, islandAlpha(0x6EFFFFFF, alpha)
                )
                cursorX += WM_DOT_SIZE + WM_DOT_GAP
            }
        }
    }

    private companion object {
        private const val SURFACE_HIGH = 0xFF252229.toInt()
        private const val WM_HEIGHT = 29f
        private const val WM_PAD_L = 11f
        private const val WM_PAD_R = 13f
        /** Epsilon LandRenderer.TEXT_SCALE = 9.2 em px. */
        private val WM_FONT = islandFont(9.2f)
        private const val WM_DOT_SIZE = 2.5f
        private const val WM_DOT_GAP = 6f
        // Brand outer glow: SLUG blur-pass radius (logical px) and stacked passes, Epsilon BlurText style.
        private const val WM_GLOW_RADIUS = 2.6f
        private const val WM_GLOW_PASSES = 2
    }
}
