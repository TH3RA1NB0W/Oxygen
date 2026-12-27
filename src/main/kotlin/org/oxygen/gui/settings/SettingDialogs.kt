package org.oxygen.gui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.item.ItemStack
import org.oxygen.graphics.core.ColorUtil
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render2d.IconBridge
import org.oxygen.graphics.text.TextBridge
import org.oxygen.module.setting.settings.ColorSetting
import org.oxygen.module.setting.settings.ItemSetting
import org.oxygen.module.setting.settings.ItemType
import org.oxygen.module.setting.settings.ListSelectionMode
import org.oxygen.module.setting.settings.ListSetting
import org.oxygen.module.setting.settings.ModeSetting
import org.oxygen.gui.components.Dialog
import org.oxygen.gui.components.LazyColumn
import org.oxygen.gui.components.ScrollColumn
import org.oxygen.gui.components.Slider
import org.oxygen.gui.components.TextField
import org.oxygen.gui.icons.OxygenIcons
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Arrange
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.Canvas
import org.oxygen.graphics.compose.Column
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.Node
import org.oxygen.graphics.compose.Row
import org.oxygen.graphics.compose.ScrollState
import org.oxygen.graphics.compose.Spacer
import org.oxygen.graphics.compose.SpringValue
import org.oxygen.graphics.compose.Text
import org.oxygen.graphics.compose.TextFieldState
import org.oxygen.graphics.compose.UiModifier
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.gui.theme.ClickGuiMetrics
import org.oxygen.gui.theme.OxygenTheme
import org.oxygen.utils.Lang
import java.awt.Color
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Root-level overlay host for setting pickers. Mode/List pickers are chip-anchored glass menus with
 * spring arc-morph open/close; Color/Item use floating glass dialogs. Closed targets remain composed
 * briefly as non-interactive ghosts (input-disabled, no tags, no backdrop handler) so exit fades never
 * block subsequent clicks or automation assertions.
 */
@Composable
fun SettingsDialogs(controller: SettingsController) {
    RetainedTarget(controller.openMode, exitMs = 150L) { setting, alpha, interactive ->
        ModeSettingPopup(setting, controller, interactive, alpha)
    }
    RetainedTarget(controller.openList, exitMs = 150L) { setting, alpha, interactive ->
        ListSettingPopup(setting, controller, interactive, alpha)
    }
    RetainedTarget(controller.openColor, exitMs = 130L) { setting, alpha, interactive ->
        ColorSettingDialog(setting, controller, alpha, interactive)
    }
    RetainedTarget(controller.openItem, exitMs = 140L) { setting, alpha, interactive ->
        ItemSettingDialog(setting, controller, alpha, interactive)
    }
}

private class RetainState<T> {
    var last: T? = null
    var closing: Boolean = false
    var closeStartMs: Long = 0L
    var clearTick by mutableStateOf(0)
}

@Composable
private fun <T> RetainedTarget(
    target: T?,
    exitMs: Long,
    content: @Composable (T, Float, Boolean) -> Unit
) {
    val state = remember { RetainState<T>() }
    if (target != null) {
        state.last = target
        state.closing = false
    } else if (state.last != null && !state.closing) {
        state.closing = true
        state.closeStartMs = System.currentTimeMillis()
    }
    val cur = state.last ?: return
    val fade = remember(cur) { SpringValue(0f, 1f, 0.10f, 0.003f) }
    fade.to(if (target != null) 1f else 0f, 1f, if (target != null) 0.10f else 0.09f)
    val alpha = fade.value
    val elapsed = if (state.closing) System.currentTimeMillis() - state.closeStartMs else 0L
    val done = state.closing && (elapsed >= exitMs || (alpha < 0.012f && !fade.isRunning))
    val tick = state.clearTick
    SideEffect {
        if (done && state.last === cur) {
            state.last = null
            state.clearTick = tick + 1
        }
    }
    if (!done) content(cur, alpha.coerceIn(0f, 1f), target != null)
}

// ---------------------------------------------------------------- Anchored Mode / List popups

private fun popupScale(): Float =
    VirtualCanvas.transform(ScaledResolution(Minecraft.getMinecraft())).scale

private fun popupTextWidth(text: String, size: Int, scale: Float): Float =
    TextBridge.measureWidth(text, size, 0f, scale)

private data class PopupPlacement(val x: Float, val y: Float, val pivotBottom: Boolean)

/**
 * Right-aligns a popup under its chip inside the ClickGui window safe bounds (12px inner margin),
 * flipping above the chip when there is not enough room below.
 */
private fun placePopup(anchor: PopupAnchor?, width: Float, height: Float): PopupPlacement {
    val ax = anchor?.x ?: 640f
    val ay = anchor?.y ?: 300f
    val aw = anchor?.width ?: 0f
    val ah = anchor?.height ?: 30f
    val m = ClickGuiMetrics
    val inWindow = ax >= m.WINDOW_X && ax <= m.WINDOW_RIGHT && ay >= m.WINDOW_Y && ay <= m.WINDOW_BOTTOM
    val minX = if (inWindow) m.WINDOW_X + 12f else 12f
    val maxX = if (inWindow) m.WINDOW_RIGHT - 12f else 1908f
    val minY = if (inWindow) m.WINDOW_Y + 12f else 12f
    val maxY = if (inWindow) m.WINDOW_BOTTOM - 12f else 1068f
    val x = (ax + aw - width).coerceIn(minX, (maxX - width).coerceAtLeast(minX))
    val belowY = ay + ah + 6f
    var y = belowY
    var pivotBottom = false
    if (y + height > maxY) {
        val aboveY = ay - height - 6f
        if (aboveY >= minY) {
            y = aboveY
            pivotBottom = true
        } else {
            y = (maxY - height).coerceAtLeast(minY)
        }
    }
    return PopupPlacement(x, y, pivotBottom)
}

private data class MorphSprings(
    val w: SpringValue,
    val h: SpringValue,
    val cx: SpringValue,
    val cy: SpringValue
)

@Composable
private fun rememberMorphSprings(keyObj: Any, endW: Float, endH: Float, anchor: PopupAnchor?): MorphSprings {
    val startW = endW * 0.62f
    val startH = 32f
    val startCx = (anchor?.x ?: 640f) + (anchor?.width ?: endW) - startW * 0.5f
    val startCy = (anchor?.y ?: 300f) + (anchor?.height ?: 30f) * 0.5f
    val w = remember(keyObj) { SpringValue(startW, 0.82f, 0.33f, 0.06f) }
    val h = remember(keyObj) { SpringValue(startH, 0.82f, 0.33f, 0.06f) }
    val cx = remember(keyObj) { SpringValue(startCx, 0.80f, 0.24f, 0.06f) }
    val cy = remember(keyObj) { SpringValue(startCy, 0.80f, 0.24f, 0.06f) }
    return MorphSprings(w, h, cx, cy)
}

@Composable
private fun ModeSettingPopup(set: ModeSetting, controller: SettingsController, interactive: Boolean, alphaFactor: Float) {
    val options = set.getOptions()
    val scale = popupScale()
    val anchorRevision = controller.anchorRevision
    val anchor = controller.anchorOf(set)
    val maxTextW = options.maxOfOrNull { popupTextWidth(it, 14, scale) } ?: 0f
    val width = max(max(anchor?.width ?: 0f, maxTextW + 56f), 164f)
    val itemH = 34f
    val gap = 2f
    val contentH = options.size * itemH + (options.size - 1).coerceAtLeast(0) * gap
    val listH = if (options.isEmpty()) 36f else min(contentH, 244f).toFloat()
    val height = 12f + listH
    val place = placePopup(anchor, width, height)
    if (anchorRevision == Int.MIN_VALUE) return

    val endCx = place.x + width * 0.5f
    val endCy = place.y + height * 0.5f
    val springs = rememberMorphSprings(set, width, height, anchor)
    val zSize = if (interactive) 0.82f else 0.95f
    val rSize = if (interactive) 0.33f else 0.16f
    val zPos = if (interactive) 0.80f else 0.95f
    val rPos = if (interactive) 0.24f else 0.18f
    springs.w.to(if (interactive) width else width * 0.62f, zSize, rSize)
    springs.h.to(if (interactive) height else 28f, zSize, rSize)
    springs.cx.to(if (interactive) endCx else springs.startCxOverride(anchor, width), zPos, rPos)
    springs.cy.to(if (interactive) endCy else (anchor?.let { it.y + it.height * 0.5f } ?: endCy), zPos, rPos)

    val curW = springs.w.value.coerceAtLeast(10f)
    val curH = springs.h.value.coerceAtLeast(8f)
    val curCx = springs.cx.value
    val curCy = springs.cy.value
    val curR = (14f + 6f * (curW / width).coerceIn(0f, 1.2f)).coerceIn(10f, 24f)

    var rootMod: UiModifier = Modifier.fillMaxSize().suppressHover().disableInput(!interactive)
    if (interactive) {
        rootMod = rootMod.tag("dialog:backdrop").scrollableNode { _, _ -> }.onTap { controller.closeMode() }
    }

    Box(modifier = rootMod, align = Align.TOP_START) {
        var cardMod = Modifier.offset(x = curCx - curW * 0.5f, y = curCy - curH * 0.5f)
            .width(curW).height(curH)
            .cornerRadius(curR)
            .glass(OxygenTheme.popupGlass)
            .alpha(alphaFactor)
            .clip(true)
            .suppressHover()
        cardMod = if (interactive) cardMod.onTap { } else cardMod.disableInput()

        Box(modifier = cardMod, align = Align.TOP_START) {
            val innerOffsetX = curW - width
            val innerOffsetY = if (place.pivotBottom) curH - height else 0f
            Box(
                modifier = Modifier.offset(x = innerOffsetX, y = innerOffsetY).width(width).height(height),
                align = Align.TOP_START
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().height(height).padding(6f),
                    spacing = 2f
                ) {
                    if (options.isEmpty()) {
                        Text(
                            Lang.tr("clickgui.list.empty"), 14, OxygenTheme.textMuted,
                            modifier = Modifier.padding(horizontal = 10f, vertical = 6f)
                        )
                    }
                    for (option in options) {
                        key(option) {
                            ModeOptionRow(option, set, controller, interactive)
                        }
                    }
                }
            }
        }
    }
}

private fun MorphSprings.startCxOverride(anchor: PopupAnchor?, endW: Float): Float {
    val startW = endW * 0.62f
    return (anchor?.x ?: 640f) + (anchor?.width ?: endW) - startW * 0.5f
}

@Composable
private fun ModeOptionRow(option: String, set: ModeSetting, controller: SettingsController, interactive: Boolean) {
    val selected = option.equals(set.value, ignoreCase = true)
    val selS = remember { SpringValue(if (selected) 1f else 0f, 0.62f, 0.28f, 0.002f) }
    selS.to(if (selected) 1f else 0f, 0.62f, 0.28f)
    val selT = selS.value.coerceIn(0f, 1.1f)
    val rowBg = ColorUtil.lerp(0x00000000, 0x2E7B98FF, selT.coerceIn(0f, 1f))
    val fg = ColorUtil.lerp(OxygenTheme.text, OxygenTheme.accentInk, selT.coerceIn(0f, 1f))

    var mod = Modifier.fillMaxWidth().height(34f)
        .background(rowBg, 13f)
        .cornerRadius(13f)
        .padding(horizontal = 10f)
    if (interactive) {
        mod = mod.tag("mode:$option").onTap {
            set.value = option
            controller.changed()
            controller.closeMode()
        }
    }
    Row(modifier = mod, align = Align.CENTER_START, arrange = Arrange.SPACE_BETWEEN) {
        Text(option, 14, fg)
        Canvas(modifier = Modifier.size(18f, 18f)) { canvas: Canvas2D, n ->
            if (selT > 0.01f) {
                canvas.text(
                    n.x + n.w * 0.5f, n.y + n.h * 0.5f + 14f * OxygenIcons.ICON_DY_FACTOR,
                    OxygenIcons.CHECK, 15,
                    ColorUtil.scaleAlpha(OxygenTheme.accentInk, selT.coerceIn(0f, 1f) * n.composedAlpha),
                    centered = true, font = OxygenIcons.FONT
                )
            }
        }
    }
}

private fun drawListIndicator(canvas: Canvas2D, n: Node, mode: ListSelectionMode, t: Float) {
    val a = n.composedAlpha
    val st = t.coerceIn(0f, 1f)
    val cx = n.x + n.w * 0.5f
    val cy = n.y + n.h * 0.5f
    if (mode == ListSelectionMode.SINGLE) {
        canvas.circleOutline(cx, cy, 7.5f, ColorUtil.scaleAlpha(ColorUtil.lerp(0x4DFFFFFF, OxygenTheme.accent, st), a), 1.5f)
        if (st > 0.01f) canvas.circle(cx, cy, 4.4f * t, ColorUtil.scaleAlpha(OxygenTheme.accent, a))
        return
    }
    val size = 16f
    val bx = cx - size * 0.5f
    val by = cy - size * 0.5f
    canvas.roundRect(bx, by, size, size, 5f, ColorUtil.scaleAlpha(0x14FFFFFF, a))
    if (st > 0.01f) {
        canvas.roundRect(bx, by, size, size, 5f, ColorUtil.scaleAlpha(OxygenTheme.accentStrong, st * a))
    }
    canvas.outline(bx, by, size, size, 5f, ColorUtil.scaleAlpha(ColorUtil.lerp(0x45FFFFFF, OxygenTheme.accent, st), a), 1.3f)
    if (st > 0.02f) {
        canvas.text(
            cx, cy + 12.5f * OxygenIcons.ICON_DY_FACTOR, OxygenIcons.CHECK, 13,
            ColorUtil.scaleAlpha(0xFFFFFFFF.toInt(), st.coerceIn(0f, 1f) * a),
            centered = true, font = OxygenIcons.FONT
        )
    }
}

@Composable
private fun ListSettingPopup(set: ListSetting, controller: SettingsController, interactive: Boolean, alphaFactor: Float) {
    val options = set.getOptions()
    val revision = controller.revision
    val anchorRevision = controller.anchorRevision
    if (revision == Int.MIN_VALUE || anchorRevision == Int.MIN_VALUE) return
    val scale = popupScale()
    val anchor = controller.anchorOf(set)
    val maxOptionW = options.maxOfOrNull { popupTextWidth(it, 14, scale) } ?: 0f
    val width = max(max(anchor?.width ?: 0f, 198f), maxOptionW + 74f)
    val itemH = 34f
    val gap = 2f
    val contentH = options.size * itemH + (options.size - 1).coerceAtLeast(0) * gap
    val maxListH = 204f
    val listH = if (options.isEmpty()) 44f else min(contentH, maxListH).toFloat()
    val headH = if (set.mode == ListSelectionMode.MULTIPLE) 26f else 0f
    val height = 12f + headH + listH
    val place = placePopup(anchor, width, height)
    val scroll = remember(set) { ScrollState(0f) }
    val innerW = width - 12f

    val endCx = place.x + width * 0.5f
    val endCy = place.y + height * 0.5f
    val springs = rememberMorphSprings(set, width, height, anchor)
    val zSize = if (interactive) 0.82f else 0.95f
    val rSize = if (interactive) 0.33f else 0.16f
    val zPos = if (interactive) 0.80f else 0.95f
    val rPos = if (interactive) 0.24f else 0.18f
    springs.w.to(if (interactive) width else width * 0.62f, zSize, rSize)
    springs.h.to(if (interactive) height else 30f, zSize, rSize)
    springs.cx.to(if (interactive) endCx else springs.startCxOverride(anchor, width), zPos, rPos)
    springs.cy.to(if (interactive) endCy else (anchor?.let { it.y + it.height * 0.5f } ?: endCy), zPos, rPos)

    val curW = springs.w.value.coerceAtLeast(10f)
    val curH = springs.h.value.coerceAtLeast(8f)
    val curCx = springs.cx.value
    val curCy = springs.cy.value
    val curR = (14f + 6f * (curW / width).coerceIn(0f, 1.2f)).coerceIn(10f, 24f)

    var rootMod: UiModifier = Modifier.fillMaxSize().suppressHover().disableInput(!interactive)
    if (interactive) {
        rootMod = rootMod.tag("dialog:backdrop").scrollableNode { _, _ -> }.onTap { controller.closeList() }
    }

    Box(modifier = rootMod, align = Align.TOP_START) {
        var cardMod = Modifier.offset(x = curCx - curW * 0.5f, y = curCy - curH * 0.5f)
            .width(curW).height(curH)
            .cornerRadius(curR)
            .glass(OxygenTheme.popupGlass)
            .alpha(alphaFactor)
            .clip(true)
            .suppressHover()
        cardMod = if (interactive) cardMod.onTap { } else cardMod.disableInput()

        Box(modifier = cardMod, align = Align.TOP_START) {
            val innerOffsetX = curW - width
            val innerOffsetY = if (place.pivotBottom) curH - height else 0f
            Box(
                modifier = Modifier.offset(x = innerOffsetX, y = innerOffsetY).width(width).height(height),
                align = Align.TOP_START
            ) {
                Column(
                    modifier = Modifier.width(width).padding(horizontal = 6f, vertical = 6f),
                    spacing = 0f
                ) {
                    if (headH > 0f) {
                        Row(
                            modifier = Modifier.width(innerW).height(headH).padding(horizontal = 10f),
                            align = Align.CENTER_START,
                            arrange = Arrange.SPACE_BETWEEN
                        ) {
                            Text(Lang.tr("oxygenui.clickgui.list_multi"), 11, OxygenTheme.textMuted)
                            Text(Lang.tr("clickgui.list.selected_count", set.value.size), 11, OxygenTheme.accentInk)
                        }
                    }
                    if (options.isEmpty()) {
                        Box(modifier = Modifier.width(innerW).height(listH), align = Align.CENTER) {
                            Text(Lang.tr("clickgui.list.empty"), 14, OxygenTheme.textMuted)
                        }
                    } else {
                        ScrollColumn(
                            scroll = scroll,
                            modifier = Modifier.width(innerW).height(listH),
                            spacing = gap
                        ) {
                            for (option in options) {
                                key(option) {
                                    val selected = if (revision >= 0) set.isSelected(option) else false
                                    ListOptionRow(option, set, selected, interactive, controller)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListOptionRow(
    option: String,
    set: ListSetting,
    selected: Boolean,
    interactive: Boolean,
    controller: SettingsController
) {
    val selS = remember { SpringValue(if (selected) 1f else 0f, 0.62f, 0.28f, 0.002f) }
    selS.to(if (selected) 1f else 0f, 0.62f, 0.28f)
    val selT = selS.value
    val rowBg = ColorUtil.lerp(0x00000000, 0x267B98FF, selT.coerceIn(0f, 1f))
    var mod = Modifier.fillMaxWidth().height(34f)
        .background(rowBg, 13f)
        .cornerRadius(13f)
        .padding(horizontal = 10f)
    if (interactive) {
        mod = mod.tag("list:$option").onTap {
            set.select(option)
            controller.changed()
            if (set.mode == ListSelectionMode.SINGLE) controller.closeList()
        }
    }
    Row(modifier = mod, align = Align.CENTER_START, spacing = 9f) {
        Canvas(modifier = Modifier.size(16f, 16f)) { canvas, n ->
            drawListIndicator(canvas, n, set.mode, selS.raw)
        }
        Text(option, 14, ColorUtil.lerp(OxygenTheme.text, OxygenTheme.accentInk, selT.coerceIn(0f, 1f)))
    }
}

// ---------------------------------------------------------------- Color picker

@Composable
private fun ColorSettingDialog(set: ColorSetting, controller: SettingsController, alphaFactor: Float, interactive: Boolean) {
    val allowAlpha = set.allowAlpha
    val initial = remember(set) {
        val hsb = Color.RGBtoHSB(set.red, set.green, set.blue, null)
        floatArrayOf(hsb[0], hsb[1], hsb[2], (if (allowAlpha) set.alpha else 255).toFloat())
    }
    var hue by remember(set) { mutableStateOf(initial[0]) }
    var sat by remember(set) { mutableStateOf(initial[1]) }
    var bri by remember(set) { mutableStateOf(initial[2]) }
    var alpha by remember(set) { mutableStateOf(initial[3].roundToInt()) }

    fun applyColor(a: Int) {
        val rgb = Color.HSBtoRGB(hue, sat, bri) and 0xFFFFFF
        val outA = if (allowAlpha) a.coerceIn(0, 255) else 255
        set.value = (outA shl 24) or rgb
        controller.changed()
    }

    fun applyRgb(nextRgb: Int) {
        val hsb = Color.RGBtoHSB(
            (nextRgb shr 16) and 0xFF,
            (nextRgb shr 8) and 0xFF,
            nextRgb and 0xFF,
            null
        )
        hue = hsb[0]
        sat = hsb[1]
        bri = hsb[2]
        set.value = ((if (allowAlpha) alpha.coerceIn(0, 255) else 255) shl 24) or (nextRgb and 0xFFFFFF)
        controller.changed()
    }

    val rgb = Color.HSBtoRGB(hue, sat, bri) and 0xFFFFFF
    val r = (rgb shr 16) and 0xFF
    val g = (rgb shr 8) and 0xFF
    val b = rgb and 0xFF
    val alphaPercent = (alpha / 255f * 100f).roundToInt()

    Dialog(
        title = set.name,
        onClose = { controller.closeColor() },
        modifier = Modifier.width(660f),
        alphaFactor = alphaFactor,
        interactive = interactive,
        showCloseButton = false
    ) {
        Row(align = Align.TOP_START, spacing = 20f) {
            Canvas(
                modifier = Modifier.size(240f, 240f).draggable { node ->
                    if (node.w > 0f && node.h > 0f) {
                        sat = ((node.pointerX - node.x) / node.w).coerceIn(0f, 1f)
                        bri = (1f - (node.pointerY - node.y) / node.h).coerceIn(0f, 1f)
                        applyColor(alpha)
                    }
                }.tag("color:sb")
            ) { canvas: Canvas2D, n ->
                val a = n.composedAlpha
                canvas.roundRect(n.x, n.y, n.w, n.h, 14f, ColorUtil.scaleAlpha(Color.HSBtoRGB(hue, 1f, 1f), a))
                canvas.horizontalGradient(
                    n.x, n.y, n.w, n.h, 14f,
                    ColorUtil.scaleAlpha(0xFFFFFFFF.toInt(), a), ColorUtil.scaleAlpha(0x00FFFFFF, a)
                )
                canvas.verticalGradient(
                    n.x, n.y, n.w, n.h, 14f,
                    ColorUtil.scaleAlpha(0x00000000, a), ColorUtil.scaleAlpha(0xFF000000.toInt(), a)
                )
                val px = n.x + sat * n.w
                val py = n.y + (1f - bri) * n.h
                canvas.circle(px, py + 1.4f, 11.5f, ColorUtil.scaleAlpha(0x80000000.toInt(), a))
                canvas.circleOutline(px, py, 10f, ColorUtil.scaleAlpha(0xFFFFFFFF.toInt(), a), 2.5f)
            }

            Column(modifier = Modifier.width(348f), spacing = 10f) {
                Row(align = Align.CENTER_START, spacing = 14f) {
                    Canvas(modifier = Modifier.size(48f, 48f)) { canvas: Canvas2D, n ->
                        val a = n.composedAlpha
                        canvas.roundRect(n.x, n.y, n.w, n.h, 12f, ColorUtil.scaleAlpha(0x26FFFFFF, a))
                        canvas.roundRect(n.x, n.y, n.w, n.h, 12f, ColorUtil.scaleAlpha((0xFF shl 24) or rgb, a))
                        if (allowAlpha) {
                            canvas.roundRect(
                                n.x, n.y, n.w, n.h, 12f,
                                ColorUtil.scaleAlpha((alpha.coerceIn(0, 255) shl 24) or rgb, a)
                            )
                        }
                        canvas.outline(n.x, n.y, n.w, n.h, 12f, ColorUtil.scaleAlpha(0xFFFFFFFF.toInt(), a), 2f)
                    }
                    Column(spacing = 2f) {
                        Text(SettingFormat.hexColor(rgb), 22, OxygenTheme.text)
                        Text(
                            if (allowAlpha) Lang.tr("clickgui.color.rgba", alphaPercent)
                            else Lang.tr("clickgui.color.rgb"),
                            13,
                            OxygenTheme.textMuted
                        )
                    }
                }

                Row(
                    modifier = Modifier.width(348f),
                    align = Align.CENTER_START,
                    arrange = Arrange.SPACE_BETWEEN
                ) {
                    Text(Lang.tr("oxygenui.color.hue"), 13, OxygenTheme.textMuted)
                    Text("${(hue * 360f).roundToInt()}°", 12, OxygenTheme.textMuted)
                }
                Canvas(
                    modifier = Modifier.width(348f).height(24f).draggable { node ->
                        if (node.w > 0f) {
                            hue = ((node.pointerX - node.x) / node.w).coerceIn(0f, 0.9995f)
                            applyColor(alpha)
                        }
                    }.tag("color:hue")
                ) { canvas: Canvas2D, n ->
                    val a = n.composedAlpha
                    val segments = 12
                    val trackY = n.y + 6f
                    val trackH = 12f
                    val segW = n.w / segments
                    for (i in 0 until segments) {
                        val c0 = ColorUtil.scaleAlpha(Color.HSBtoRGB(i / segments.toFloat(), 1f, 1f), a)
                        val c1 = ColorUtil.scaleAlpha(Color.HSBtoRGB((i + 1) / segments.toFloat(), 1f, 1f), a)
                        canvas.horizontalGradient(n.x + i * segW, trackY, segW + 0.5f, trackH, 0f, c0, c1)
                    }
                    canvas.circle(n.x + 6f, trackY + trackH * 0.5f, 6f, ColorUtil.scaleAlpha(Color.HSBtoRGB(0f, 1f, 1f), a))
                    canvas.circle(n.x + n.w - 6f, trackY + trackH * 0.5f, 6f, ColorUtil.scaleAlpha(Color.HSBtoRGB(0.999f, 1f, 1f), a))
                    drawColorThumb(canvas, n.x + hue * n.w, trackY + trackH * 0.5f, a)
                }

                if (allowAlpha) {
                    Row(
                        modifier = Modifier.width(348f),
                        align = Align.CENTER_START,
                        arrange = Arrange.SPACE_BETWEEN
                    ) {
                        Text(Lang.tr("oxygenui.color.alpha"), 13, OxygenTheme.textMuted)
                        Text("$alphaPercent%", 12, OxygenTheme.textMuted)
                    }
                    Canvas(
                        modifier = Modifier.width(348f).height(24f).draggable { node ->
                            if (node.w > 0f) {
                                alpha = (((node.pointerX - node.x) / node.w).coerceIn(0f, 1f) * 255f)
                                    .roundToInt()
                                applyColor(alpha)
                            }
                        }.tag("color:alpha")
                    ) { canvas: Canvas2D, n ->
                        val a = n.composedAlpha
                        val trackY = n.y + 6f
                        val trackH = 12f
                        canvas.roundRect(n.x, trackY, n.w, trackH, 6f, ColorUtil.scaleAlpha(0x26FFFFFF, a))
                        canvas.horizontalGradient(
                            n.x, trackY, n.w, trackH, 6f,
                            ColorUtil.scaleAlpha((0x00 shl 24) or rgb, a),
                            ColorUtil.scaleAlpha((0xFF shl 24) or rgb, a)
                        )
                        drawColorThumb(canvas, n.x + (alpha / 255f) * n.w, trackY + trackH * 0.5f, a)
                    }
                }

                ChannelSlider("R", r, 0xFFE56B6B.toInt(), "color:r") { next ->
                    applyRgb((r and 0) or (next shl 16) or (g shl 8) or b)
                }
                ChannelSlider("G", g, 0xFF58B878.toInt(), "color:g") { next ->
                    applyRgb((r shl 16) or (next shl 8) or b)
                }
                ChannelSlider("B", b, 0xFF5A8FEA.toInt(), "color:b") { next ->
                    applyRgb((r shl 16) or (g shl 8) or next)
                }
                if (allowAlpha) {
                    ChannelSlider("A", alpha, OxygenTheme.accent, "color:a") { next ->
                        alpha = next
                        applyColor(next)
                    }
                }
            }
        }
    }
}

private fun drawColorThumb(canvas: Canvas2D, cx: Float, cy: Float, alpha: Float) {
    canvas.circle(cx, cy + 1.4f, 10.5f, ColorUtil.scaleAlpha(0x80000000.toInt(), alpha))
    canvas.circle(cx, cy, 9f, ColorUtil.scaleAlpha(0xFFFFFFFF.toInt(), alpha))
    canvas.circleOutline(cx, cy, 9f, ColorUtil.scaleAlpha(OxygenTheme.accent, alpha), 2f)
}

@Composable
private fun ChannelSlider(
    label: String,
    value: Int,
    accent: Int,
    tag: String,
    onChange: (Int) -> Unit
) {
    Row(modifier = Modifier.width(348f), align = Align.CENTER_START, spacing = 8f) {
        Text(label, 13, accent, modifier = Modifier.width(22f))
        Slider(
            value = value / 255f,
            onValueChange = { t -> onChange((t * 255f).roundToInt().coerceIn(0, 255)) },
            modifier = Modifier.width(276f).height(26f).tag(tag)
        )
        Text(value.toString(), 13, OxygenTheme.textMuted, modifier = Modifier.width(34f))
    }
}

// ---------------------------------------------------------------- Item picker (dual-column window)

private data class ItemEntry(val stack: ItemStack, val name: String, val id: String)

private fun itemPickerKey(stack: ItemStack): String {
    val damage = try {
        stack.itemDamage
    } catch (_: Throwable) {
        0
    }
    return (ItemSetting.idOf(stack) ?: "") + "#" + damage
}

private fun drawPickerGlyph(canvas: Canvas2D, cx: Float, cy: Float, glyph: String, size: Int, color: Int) {
    canvas.text(
        cx, cy + size * OxygenIcons.ICON_DY_FACTOR, glyph, size, color,
        centered = true, font = OxygenIcons.FONT
    )
}

/**
 * Legacy FlatItemPopup layout: centered 768x616 floating window with header (title + type chip +
 * selected/total), search field, dual columns (AVAILABLE / SELECTED, each a virtualized list with
 * icon tile + name/id + add/remove glyph) and a footer legend. Click outside closes; clicking a
 * row moves the item between the two columns.
 */
@Composable
private fun ItemSettingDialog(set: ItemSetting, controller: SettingsController, alphaFactor: Float, interactive: Boolean) {
    val revision = controller.revision
    if (revision == Int.MIN_VALUE) return
    val state = remember(set) { TextFieldState("", 40) }
    val query = state.value.trim().lowercase(Locale.ROOT)
    val allItems = remember(set.type) {
        ItemSetting.all(set.type).map { stack ->
            ItemEntry(stack, ItemSetting.displayName(stack), ItemSetting.idOf(stack) ?: "")
        }
    }
    val selectedStacks = if (revision >= 0) set.value else emptyList()
    val selectedKeys = HashSet<String>(selectedStacks.size * 2)
    for (stack in selectedStacks) selectedKeys.add(itemPickerKey(stack))
    val available = if (query.isEmpty()) {
        allItems.filter { itemPickerKey(it.stack) !in selectedKeys }
    } else {
        allItems.filter {
            itemPickerKey(it.stack) !in selectedKeys &&
                (it.name.lowercase(Locale.ROOT).contains(query) || it.id.lowercase(Locale.ROOT).contains(query))
        }
    }
    val selectedEntries = if (revision >= 0) {
        selectedStacks.mapNotNull { stack ->
            val id = ItemSetting.idOf(stack) ?: ""
            ItemEntry(stack, ItemSetting.displayName(stack), id)
        }
    } else emptyList()
    val availScroll = remember(query) { ScrollState(0f) }
    val selScroll = remember(set) { ScrollState(0f) }
    val typeLabel = Lang.tr(if (set.type == ItemType.BLOCK) "oxygenui.item.type_block" else "oxygenui.item.type_item")

    var itemRoot: UiModifier = Modifier.fillMaxSize().alpha(alphaFactor).suppressHover().disableInput(!interactive)
    if (interactive) itemRoot = itemRoot.tag("dialog:backdrop").scrollableNode { _, _ -> }.onTap { controller.closeItem() }
    Box(
        modifier = itemRoot,
        align = Align.TOP_START
    ) {
        var itemCard: UiModifier = Modifier.offset(x = 576f, y = 232f).width(768f).height(616f)
            .cornerRadius(26f)
            .glass(OxygenTheme.popupGlass)
            .suppressHover()
        itemCard = if (interactive) itemCard.clickable { } else itemCard.disableInput()
        Box(
            modifier = itemCard,
            align = Align.TOP_START
        ) {
            // Header: title + type chip on the left, selected / total on the right.
            Row(
                modifier = Modifier.offset(x = 26f, y = 27f).width(716f).height(26f),
                align = Align.CENTER_START,
                arrange = Arrange.SPACE_BETWEEN
            ) {
                Row(align = Align.CENTER_START, spacing = 12f) {
                    Text(set.name, 24, OxygenTheme.text)
                    Box(
                        modifier = Modifier.height(22f).padding(horizontal = 9f)
                            .background(OxygenTheme.accentSoft, 11f),
                        align = Align.CENTER
                    ) {
                        Text(typeLabel, 12, OxygenTheme.accent)
                    }
                }
                Row(align = Align.CENTER_START, spacing = 0f) {
                    Text(Lang.tr("clickgui.item.selected_count"), 13, OxygenTheme.textMuted)
                    Text(selectedEntries.size.toString(), 13, OxygenTheme.accent)
                    Text(" / ${allItems.size}", 13, OxygenTheme.textMuted)
                }
            }

            // Search field.
            TextField(
                state = state,
                modifier = Modifier.offset(x = 26f, y = 70f).width(716f).height(42f).tag("item:search"),
                placeholder = Lang.tr("clickgui.item.search"),
                textSize = 15
            )

            // Column headers with count pills.
            Row(
                modifier = Modifier.offset(x = 26f, y = 130f).width(348f).height(16f),
                align = Align.CENTER_START,
                arrange = Arrange.SPACE_BETWEEN
            ) {
                Row(align = Align.CENTER_START, spacing = 8f) {
                    Text("AVAILABLE", 11, OxygenTheme.textMuted)
                    Box(
                        modifier = Modifier.height(17f).padding(horizontal = 8f)
                            .background(OxygenTheme.slot, 8.5f)
                            .border(OxygenTheme.slotBorder, 1f),
                        align = Align.CENTER
                    ) {
                        Text(available.size.toString(), 11, OxygenTheme.textMuted)
                    }
                }
            }
            Row(
                modifier = Modifier.offset(x = 394f, y = 130f).width(348f).height(16f),
                align = Align.CENTER_START,
                arrange = Arrange.SPACE_BETWEEN
            ) {
                Row(align = Align.CENTER_START, spacing = 8f) {
                    Text("SELECTED", 11, OxygenTheme.textMuted)
                    Box(
                        modifier = Modifier.height(17f).padding(horizontal = 8f)
                            .background(OxygenTheme.slot, 8.5f)
                            .border(OxygenTheme.slotBorder, 1f),
                        align = Align.CENTER
                    ) {
                        Text(selectedEntries.size.toString(), 11, OxygenTheme.textMuted)
                    }
                }
            }

            Box(modifier = Modifier.offset(x = 384f, y = 130f).width(1f).height(438f).background(OxygenTheme.slotBorder)) {}

            // AVAILABLE column.
            if (available.isEmpty()) {
                Box(
                    modifier = Modifier.offset(x = 26f, y = 237f).width(348f).height(20f),
                    align = Align.CENTER
                ) {
                    Text(
                        Lang.tr(if (query.isEmpty()) "clickgui.item.empty" else "clickgui.item.no_match"),
                        14, OxygenTheme.textMuted
                    )
                }
            } else {
                LazyColumn(
                    scroll = availScroll,
                    itemCount = available.size,
                    itemHeight = 54f,
                    itemSpacing = 7f,
                    modifier = Modifier.offset(x = 26f, y = 157f).width(348f).height(411f)
                ) { index ->
                    val entry = available[index]
                    key(entry.id + "#" + index) {
                        ItemPickerRow(
                            entry, selected = false,
                            tag = "item:${entry.id}",
                            onToggle = {
                                set.add(entry.stack)
                                controller.changed()
                            }
                        )
                    }
                }
            }

            // SELECTED column.
            if (selectedEntries.isEmpty()) {
                Box(
                    modifier = Modifier.offset(x = 394f, y = 157f).width(348f).height(180f)
                        .background(OxygenTheme.slot, 13f)
                        .border(OxygenTheme.slotBorder, 1f),
                    align = Align.CENTER
                ) {
                    Column(align = Align.TOP_CENTER, spacing = 8f) {
                        Canvas(modifier = Modifier.size(28f, 28f)) { canvas, n ->
                            val a = n.composedAlpha
                            drawPickerGlyph(
                                canvas, n.x + n.w * 0.5f, n.y + n.h * 0.5f,
                                OxygenIcons.REMOVE, 22, ColorUtil.scaleAlpha(OxygenTheme.textMuted, a)
                            )
                        }
                        Text(Lang.tr("clickgui.item.none_selected"), 13, OxygenTheme.textMuted)
                    }
                }
            } else {
                LazyColumn(
                    scroll = selScroll,
                    itemCount = selectedEntries.size,
                    itemHeight = 54f,
                    itemSpacing = 7f,
                    modifier = Modifier.offset(x = 394f, y = 157f).width(348f).height(411f)
                ) { index ->
                    val entry = selectedEntries[index]
                    key("sel#" + entry.id + "#" + index) {
                        ItemPickerRow(
                            entry, selected = true,
                            tag = "item-selected:${entry.id}",
                            onToggle = {
                                set.remove(entry.stack)
                                controller.changed()
                            }
                        )
                    }
                }
            }

            // Footer legend.
            Row(
                modifier = Modifier.offset(x = 26f, y = 574f).width(716f).height(24f),
                align = Align.CENTER_START,
                arrange = Arrange.SPACE_BETWEEN
            ) {
                Row(align = Align.CENTER_START, spacing = 0f) {
                    Canvas(modifier = Modifier.size(20f, 20f)) { canvas, n ->
                        val a = n.composedAlpha
                        canvas.roundRect(n.x, n.y, n.w, n.h, 7f, ColorUtil.scaleAlpha(OxygenTheme.accentSoft, a))
                        drawPickerGlyph(
                            canvas, n.x + n.w * 0.5f, n.y + n.h * 0.5f,
                            OxygenIcons.ADD, 15, ColorUtil.scaleAlpha(OxygenTheme.accent, a)
                        )
                    }
                    Spacer(Modifier.width(5f))
                    Text(Lang.tr("clickgui.item.add_selected"), 12, OxygenTheme.textMuted)
                    Spacer(Modifier.width(14f))
                    Canvas(modifier = Modifier.size(20f, 20f)) { canvas, n ->
                        val a = n.composedAlpha
                        canvas.roundRect(n.x, n.y, n.w, n.h, 7f, ColorUtil.scaleAlpha(OxygenTheme.slot, a))
                        canvas.outline(n.x, n.y, n.w, n.h, 7f, ColorUtil.scaleAlpha(OxygenTheme.slotBorder, a), 1f)
                        drawPickerGlyph(
                            canvas, n.x + n.w * 0.5f, n.y + n.h * 0.5f,
                            OxygenIcons.REMOVE, 15, ColorUtil.scaleAlpha(OxygenTheme.textMuted, a)
                        )
                    }
                    Spacer(Modifier.width(5f))
                    Text(Lang.tr("clickgui.item.remove_selected"), 12, OxygenTheme.textMuted)
                }
                Text(Lang.tr("clickgui.item.footer_hint", typeLabel), 12, OxygenTheme.textMuted)
            }
        }
    }
}

@Composable
private fun ItemPickerRow(entry: ItemEntry, selected: Boolean, tag: String, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(54f).padding(horizontal = 9f)
            .background(if (selected) OxygenTheme.accentSoft else OxygenTheme.slot, 13f)
            .border(if (selected) OxygenTheme.accent else OxygenTheme.slotBorder, 1f)
            .tag(tag)
            .onTap { onToggle() },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Row(align = Align.CENTER_START, spacing = 11f) {
            Canvas(modifier = Modifier.size(34f, 34f)) { canvas, n ->
                val a = n.composedAlpha
                canvas.roundRect(n.x, n.y, n.w, n.h, 9f, ColorUtil.scaleAlpha(0x26FFFFFF, a))
                IconBridge.drawItem(canvas, entry.stack, n.x + 2f, n.y + 2f, n.w - 4f, n.h - 4f, ColorUtil.scaleAlpha(0xFFFFFFFF.toInt(), a))
                canvas.outline(n.x, n.y, n.w, n.h, 9f, ColorUtil.scaleAlpha(OxygenTheme.slotBorder, a), 1f)
            }
            Column(modifier = Modifier.width(249f), spacing = 0f) {
                Text(SettingFormat.fit(entry.name, 15, 249f), 15, OxygenTheme.text)
                Text(SettingFormat.fit(entry.id, 11, 249f), 11, OxygenTheme.textMuted)
            }
        }
        Canvas(modifier = Modifier.size(28f, 28f)) { canvas, n ->
            val a = n.composedAlpha
            if (selected) {
                canvas.roundRect(n.x, n.y, n.w, n.h, 9f, ColorUtil.scaleAlpha(OxygenTheme.slot, a))
                canvas.outline(n.x, n.y, n.w, n.h, 9f, ColorUtil.scaleAlpha(OxygenTheme.slotBorder, a), 1f)
                drawPickerGlyph(
                    canvas, n.x + n.w * 0.5f, n.y + n.h * 0.5f,
                    OxygenIcons.REMOVE, 18, ColorUtil.scaleAlpha(OxygenTheme.textMuted, a)
                )
            } else {
                canvas.roundRect(n.x, n.y, n.w, n.h, 9f, ColorUtil.scaleAlpha(OxygenTheme.accentSoft, a))
                drawPickerGlyph(
                    canvas, n.x + n.w * 0.5f, n.y + n.h * 0.5f,
                    OxygenIcons.ADD, 18, ColorUtil.scaleAlpha(OxygenTheme.accent, a)
                )
            }
        }
    }
}
