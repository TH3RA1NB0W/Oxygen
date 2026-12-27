package org.oxygen.gui.mainmenu

import androidx.compose.runtime.Composable
import net.minecraft.client.audio.PositionedSoundRecord
import net.minecraft.client.gui.GuiMultiplayer
import net.minecraft.client.gui.GuiOptions
import net.minecraft.client.gui.GuiSelectWorld
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.client.GuiModList
import org.oxygen.Oxygen
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.text.TextBridge
import org.oxygen.gui.accounts.AccountsScreen
import org.oxygen.module.modules.client.ClickGui
import org.oxygen.gui.icons.OxygenIcons
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.Canvas
import org.oxygen.graphics.compose.ComposeScreen
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.Node
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.utils.Assets
import org.oxygen.utils.Lang
import org.oxygen.utils.render.RenderUtil
import kotlin.math.roundToInt

/**
 * Compose migration of the legacy MainMenu (Phase 3.4): the same light-glass layout on top of
 * `mainmenu_flat_bg.jpg`, redrawn through the OxygenGraphics Canvas2D pipeline (SDF shadows /
 * rounded rects / SLUG text / `icons.ttf` glyphs via [OxygenIcons]). All legacy 960x540 geometry is
 * doubled into the 1920x1080 virtual canvas so fonts keep their base sizes and the pipeline maps
 * virtual units to pixels exactly like the old view transform.
 */
class MainMenu(val state: MainMenuState = MainMenuState()) :
    ComposeScreen({ MainMenuContent(state) }, drawBackdrop = false) {

    override fun initGui() {
        state.reset()
        super.initGui()
    }

    override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
        val sr = ScaledResolution(mc)
        RenderUtil.renderImage(Resource.getFlatBackground(), 0, 0, sr.scaledWidth, sr.scaledHeight)
        state.update(sr, mouseX, mouseY)
        super.drawScreen(mouseX, mouseY, partialTicks)
    }

    override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
        if (mouseButton == 0) {
            val sr = ScaledResolution(mc)
            val vx = VirtualCanvas.toVirtualX(mouseX.toFloat(), sr)
            val vy = VirtualCanvas.toVirtualY(mouseY.toFloat(), sr)
            if (clickAtVirtual(vx, vy)) return
        }
        super.mouseClicked(mouseX, mouseY, mouseButton)
    }

    /**
     * Handles a left click at virtual coordinates: exit circle (shutdown) or nav card action.
     * Returns true when the click was consumed.
     */
    fun clickAtVirtual(vx: Float, vy: Float): Boolean {
        if (MainMenuMetrics.isInCircle(vx, vy, MainMenuMetrics.EXIT_CX, MainMenuMetrics.EXIT_CY, MainMenuMetrics.EXIT_HIT_RADIUS)) {
            playClick()
            mc.shutdown()
            return true
        }
        for (item in NAV_ITEMS) {
            val bx = MainMenuMetrics.navLeft(item.index)
            if (vx >= bx && vx <= bx + MainMenuMetrics.NAV_W &&
                vy >= MainMenuMetrics.NAV_TOP - 8f && vy <= MainMenuMetrics.NAV_TOP + MainMenuMetrics.NAV_H
            ) {
                playClick()
                handleAction(item.action)
                return true
            }
        }
        return false
    }

    private fun handleAction(action: MenuAction) {
        when (action) {
            MenuAction.SINGLEPLAYER -> mc.displayGuiScreen(GuiSelectWorld(this))
            MenuAction.MULTIPLAYER -> mc.displayGuiScreen(GuiMultiplayer(this))
            MenuAction.SETTINGS -> mc.displayGuiScreen(GuiOptions(this, mc.gameSettings))
            MenuAction.MODLIST -> mc.displayGuiScreen(GuiModList(this))
            MenuAction.ACCOUNT -> mc.displayGuiScreen(AccountsScreen(this))
            MenuAction.CLICKGUI -> mc.displayGuiScreen(ClickGui.gui)
            MenuAction.EXIT -> mc.shutdown()
        }
    }

    private fun playClick() {
        mc.soundHandler.playSound(
            PositionedSoundRecord.create(ResourceLocation("gui.button.press"), 1.0f)
        )
    }

    object Resource {
        private const val MAIN_PATH = "mainmenu/mainmenu.jpg"
        private const val FLAT_PATH = "mainmenu/mainmenu_flat_bg.jpg"

        @JvmStatic
        fun getMainMenu(): ResourceLocation = Assets.texture(MAIN_PATH)

        @JvmStatic
        fun getFlatBackground(): ResourceLocation = Assets.texture(FLAT_PATH)
    }

    companion object {
        internal val NAV_ITEMS = listOf(
            NavItem(0, MenuAction.SINGLEPLAYER, "menu.singleplayer", OxygenIcons.PERSON),
            NavItem(1, MenuAction.MULTIPLAYER, "menu.multiplayer", OxygenIcons.GROUPS),
            NavItem(2, MenuAction.SETTINGS, "menu.options", OxygenIcons.TUNE),
            NavItem(3, MenuAction.MODLIST, "menu.mods", OxygenIcons.EXTENSION),
            NavItem(4, MenuAction.ACCOUNT, "menu.account", OxygenIcons.ACCOUNT),
            NavItem(5, MenuAction.CLICKGUI, "menu.clickgui", OxygenIcons.CLICKGUI)
        )
    }
}

internal enum class MenuAction {
    SINGLEPLAYER, MULTIPLAYER, SETTINGS, MODLIST, ACCOUNT, CLICKGUI, EXIT
}

internal data class NavItem(
    val index: Int,
    val action: MenuAction,
    val labelKey: String,
    val icon: String
) {
    val label: String get() = Lang.tr(labelKey)
}

private const val WHITE = 0xFFFFFFFF.toInt()
private const val CARD_FILL = 0xE6F8FBFF.toInt()
private const val CARD_BORDER = 0xD1FFFFFF.toInt()
private const val CARD_SHADOW_RGB = 0x2C447A
private const val HOVER_SHADOW_RGB = 0x506EE8

private const val ACCENT = 0xFF6B8AF6.toInt()
private const val ICON_CHIP = 0xFFE7EFFF.toInt()
private const val ICON_COLOR = 0xFF4F6FE8.toInt()
private const val HOVER_ICON_CHIP = 0x38FFFFFF.toInt()
private const val LABEL_COLOR = 0xFF3C4B6D.toInt()

private const val TITLE_COLOR = 0xFF34425F.toInt()
private const val SUBTITLE_COLOR = 0xFF7B89A8.toInt()
private const val LOGO_FRAME_COLOR = 0x3D6C8AF7

private const val PILL_TEXT = 0xFF657795.toInt()
private const val FOOTER_COLOR = 0x853E4F71.toInt()

private const val EXIT_ICON = 0xFF50628A.toInt()
private const val EXIT_HOVER_FILL = 0xFFF58272.toInt()
private const val EXIT_HOVER_SHADOW_RGB = 0xC6685C

/** Tracking args are the legacy values doubled (TextBridge scales tracking by canvasScale). */
private const val PILL_TRACKING = 2.72f
private const val TITLE_TRACKING = 14.04f
private const val SUBTITLE_TRACKING = 6.08f
private const val FOOTER_TRACKING = 3.6f

private fun argb(rgb: Int, alpha: Float): Int =
    ((alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255) shl 24) or (rgb and 0xFFFFFF)

private fun lerpColor(from: Int, to: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    fun ch(a: Int, b: Int) = (a + ((b - a) * k).roundToInt()).coerceIn(0, 255)
    return (ch((from ushr 24) and 0xFF, (to ushr 24) and 0xFF) shl 24) or
        (ch((from shr 16) and 0xFF, (to shr 16) and 0xFF) shl 16) or
        (ch((from shr 8) and 0xFF, (to shr 8) and 0xFF) shl 8) or
        ch(from and 0xFF, to and 0xFF)
}

private fun lerpRgb(from: Int, to: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    fun ch(a: Int, b: Int) = (a + ((b - a) * k).roundToInt()).coerceIn(0, 255)
    return (ch((from shr 16) and 0xFF, (to shr 16) and 0xFF) shl 16) or
        (ch((from shr 8) and 0xFF, (to shr 8) and 0xFF) shl 8) or
        ch(from and 0xFF, to and 0xFF)
}

@Composable
fun MainMenuContent(state: MainMenuState) {
    Box(modifier = Modifier.fillMaxSize(), align = Align.TOP_START) {
        Canvas(modifier = Modifier.width(1920f).height(1080f).tag("mainmenu:canvas")) { canvas: Canvas2D, node: Node ->
            drawMainMenu(canvas, node, state)
        }
    }
}

private fun drawMainMenu(canvas: Canvas2D, node: Node, state: MainMenuState) {
    val scale = node.canvasScale
    drawTopPill(canvas, scale)
    drawExitButton(canvas, scale, state.exitHover)
    drawLogo(canvas)
    for (item in MainMenu.NAV_ITEMS) {
        drawNavButton(canvas, scale, item, mainMenuEase(state.navHover[item.index]))
    }
    drawFooter(canvas)
}

private fun drawTopPill(canvas: Canvas2D, scale: Float) {
    val text = "MINECRAFT 1.8.9 · FORGE"
    val textWidth = TextBridge.measureWidth(text, 17, PILL_TRACKING, scale)

    val x = 42f
    val y = 36f
    val height = 52f
    val radius = height / 2f
    val dotRadius = 4.5f
    val dotGap = 12f
    val padding = 24f
    val width = padding + dotRadius * 2f + dotGap + textWidth + padding

    canvas.shadow(x, y, width, height, radius, argb(CARD_SHADOW_RGB, 0.08f), 12f, 5f)
    canvas.roundRect(x, y, width, height, radius, CARD_FILL)
    canvas.outline(x, y, width, height, radius, CARD_BORDER, 1f)

    val centerY = y + height / 2f
    canvas.circle(x + padding + dotRadius, centerY, dotRadius, ACCENT)

    val textX = x + padding + dotRadius * 2f + dotGap
    canvas.text(textX, centerY, text, 17, PILL_TEXT, tracking = PILL_TRACKING)
}

private fun drawExitButton(canvas: Canvas2D, scale: Float, hover: Float) {
    val e = mainMenuEase(hover)
    val cx = MainMenuMetrics.EXIT_CX
    val cy = MainMenuMetrics.EXIT_CY - 3f * e
    val radius = MainMenuMetrics.EXIT_RADIUS

    val fill = lerpColor(CARD_FILL, EXIT_HOVER_FILL, e)
    val border = lerpColor(CARD_BORDER, EXIT_HOVER_FILL, e)
    val iconColor = lerpColor(EXIT_ICON, WHITE, e)
    val shadowColor = lerpRgb(CARD_SHADOW_RGB, EXIT_HOVER_SHADOW_RGB, e)

    canvas.shadow(
        cx - radius, cy - radius, radius * 2f, radius * 2f, radius,
        argb(shadowColor, 0.10f + 0.22f * e), 14f + 12f * e, 5f + 10f * e
    )
    canvas.circle(cx, cy, radius, fill)
    canvas.circleOutline(cx, cy, radius, border, 1f)
    drawIconCentered(canvas, scale, 42, OxygenIcons.POWER, cx, cy, iconColor)
}

private fun drawLogo(canvas: Canvas2D) {
    val x = MainMenuMetrics.LOGO_X
    val y = MainMenuMetrics.LOGO_Y
    val w = MainMenuMetrics.LOGO_W
    val h = MainMenuMetrics.LOGO_H

    canvas.shadow(x, y, w, h, MainMenuMetrics.LOGO_R, argb(CARD_SHADOW_RGB, 0.10f), 20f, 8f)
    canvas.roundRect(x, y, w, h, MainMenuMetrics.LOGO_R, CARD_FILL)
    canvas.outline(x, y, w, h, MainMenuMetrics.LOGO_R, CARD_BORDER, 1f)
    canvas.outline(
        x + MainMenuMetrics.FRAME_INSET, y + MainMenuMetrics.FRAME_INSET,
        w - MainMenuMetrics.FRAME_INSET * 2f, h - MainMenuMetrics.FRAME_INSET * 2f,
        MainMenuMetrics.FRAME_RADIUS, LOGO_FRAME_COLOR, 2f
    )

    val centerX = x + w / 2f
    val centerY = y + h / 2f
    canvas.textCentered(centerX, centerY - 21f, "OXYGEN", 108, TITLE_COLOR, tracking = TITLE_TRACKING)
    canvas.textCentered(centerX, centerY + 64f, "MINECRAFT 1.8.9 · BY TH3RA1NB0W", 19, SUBTITLE_COLOR, tracking = SUBTITLE_TRACKING)
}

private fun drawNavButton(canvas: Canvas2D, scale: Float, item: NavItem, hover: Float) {
    val e = hover
    val bx = MainMenuMetrics.navLeft(item.index)
    val by = MainMenuMetrics.NAV_TOP - 6f * e

    val fill = lerpColor(CARD_FILL, ACCENT, e)
    val border = lerpColor(CARD_BORDER, ACCENT, e)
    val shadowColor = lerpRgb(CARD_SHADOW_RGB, HOVER_SHADOW_RGB, e)

    canvas.shadow(
        bx, by, MainMenuMetrics.NAV_W, MainMenuMetrics.NAV_H, MainMenuMetrics.NAV_R,
        argb(shadowColor, 0.10f + 0.20f * e), 20f + 8f * e, 6f + 10f * e
    )
    canvas.roundRect(bx, by, MainMenuMetrics.NAV_W, MainMenuMetrics.NAV_H, MainMenuMetrics.NAV_R, fill)
    canvas.outline(bx, by, MainMenuMetrics.NAV_W, MainMenuMetrics.NAV_H, MainMenuMetrics.NAV_R, border, 1f)

    val cx = bx + MainMenuMetrics.NAV_W / 2f
    val iconCy = by + 54.5f
    val chipColor = lerpColor(ICON_CHIP, HOVER_ICON_CHIP, e)
    val iconColor = lerpColor(ICON_COLOR, WHITE, e)
    val labelColor = lerpColor(LABEL_COLOR, WHITE, e)

    canvas.circle(cx, iconCy, 32f, chipColor)
    drawIconCentered(canvas, scale, 50, item.icon, cx, iconCy, iconColor)
    canvas.textCentered(cx, by + 112f, item.label, 26, labelColor)
}

private fun drawFooter(canvas: Canvas2D) {
    canvas.textCentered(
        MainMenuMetrics.BASE_W / 2f, MainMenuMetrics.BASE_H - 39f,
        "OXYGEN CLIENT · v" + Oxygen.VERSION, 15, FOOTER_COLOR, tracking = FOOTER_TRACKING
    )
}

/**
 * Legacy `MainMenu.drawIconCentered` equivalent: horizontally centered on [vcx], vertically placed
 * via the TextBridge line-center convention with a small glyph correction ([OxygenIcons.ICON_DY_FACTOR]).
 */
private fun drawIconCentered(canvas: Canvas2D, scale: Float, baseSize: Int, glyph: String, vcx: Float, vcy: Float, color: Int) {
    val width = TextBridge.measureWidth(glyph, baseSize, 0f, scale, OxygenIcons.FONT)
    val y = vcy + baseSize * OxygenIcons.ICON_DY_FACTOR
    canvas.text(vcx - width * 0.5f, y, glyph, baseSize, color, font = OxygenIcons.FONT)
}
