package org.oxygen.gui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.gui.ScaledResolution
import org.lwjgl.input.Keyboard
import org.oxygen.graphics.core.ColorUtil
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.text.TextBridge
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Arrange
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.Canvas
import org.oxygen.graphics.compose.Column
import org.oxygen.graphics.compose.GlassSpec
import org.oxygen.graphics.compose.KeyInput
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
import org.oxygen.gui.theme.OxygenTheme
import org.oxygen.utils.Lang
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private fun UiModifier.heightOrDefault(default: Float): UiModifier =
    if (height == null) height(default) else this

private fun UiModifier.fillMaxWidthIfNeeded(): UiModifier =
    if (fillWidth) this else fillMaxWidth()



private fun currentCanvasScale(): Float =
    VirtualCanvas.transform(ScaledResolution(Minecraft.getMinecraft())).scale

/**
 * Right-side gutter (virtual px) reserved for the scrollbar thumb inside scroll viewports.
 * Scroll content is narrowed by this amount when the scrollbar is visible (matches the design
 * reference `right: 8px` in design/clickgui-glass-design.html), so the thumb never overlaps cards.
 */
internal const val SCROLLBAR_GUTTER = 8f

/** Shared scrollbar overlay: spring-driven breathing width/alpha, drag support, syncs with display offset. */
@Composable
internal fun ScrollBarOverlay(
    scroll: ScrollState,
    maxScroll: Float,
    viewportHeight: Float,
    modifier: UiModifier = Modifier.None
) {
    val activity = remember { SpringValue(0f, 1f, 0.25f, 0.01f) }
    val barModifier = modifier
        .width(12f)
        .height(viewportHeight)
        .suppressHover()
        .draggable { node ->
            val contentH = maxScroll + viewportHeight
            val trackH = (node.h - 6f).coerceAtLeast(1f)
            val thumbH = min(viewportHeight, max(28f, viewportHeight * viewportHeight / max(1f, contentH)))
            val travel = (trackH - thumbH).coerceAtLeast(1f)
            val localY = node.pointerY - (node.y + 3f) - thumbH * 0.5f
            val frac = (localY / travel).coerceIn(0f, 1f)
            scroll.jumpTo(frac * maxScroll, maxScroll)
        }
        .onDragEnd { }

    Canvas(modifier = barModifier) { canvas: Canvas2D, n: Node ->
        val active = n.hovered || n.pressed || System.currentTimeMillis() - scroll.lastScrollMs < 900L
        activity.to(if (active) 1f else 0f, 1f, if (active) 0.2f else 0.45f)
        val act = activity.raw
        val w = 3.5f + 2f * act
        val alphaF = (0.32f + 0.53f * act) * n.composedAlpha
        val contentH = maxScroll + viewportHeight
        val thumbH = min(n.h, max(28f, n.h * n.h / max(1f, contentH)))
        val trackH = (n.h - 6f).coerceAtLeast(1f)
        val travel = (trackH - thumbH).coerceAtLeast(0f)
        val frac = if (maxScroll > 0.01f) (scroll.displayRaw / maxScroll).coerceIn(-0.05f, 1.05f) else 0f
        val thumbY = n.y + 3f + frac.coerceIn(-0.05f, 1.05f) * travel
        val bx = n.x + n.w - w - 1f
        canvas.roundRect(bx, thumbY, w, thumbH, w * 0.5f, ColorUtil.scaleAlpha(OxygenTheme.scrollBar, alphaF))
    }
}

/** Glass panel surface. Uses real backdrop blur when requested and available, with glass rims on top. */
@Composable
fun GlassPanel(
    modifier: UiModifier = Modifier.None,
    blur: Boolean = true,
    content: @Composable () -> Unit
) {
    val base = if (modifier.cornerRadius == 0f) modifier.cornerRadius(OxygenTheme.panelRadius) else modifier
    val surface = if (blur) {
        base.backdropBlur(OxygenTheme.glassTint, fallback = OxygenTheme.glassSolid)
    } else base
    Box(modifier = surface.glass(OxygenTheme.shellGlass), content = content)
}

@Composable
fun Button(
    text: String,
    onClick: () -> Unit,
    modifier: UiModifier = Modifier.None,
    primary: Boolean = true,
    enabled: Boolean = true,
    textSize: Int = 23,
    danger: Boolean = false
) {
    val scale = currentCanvasScale()
    val textW = TextBridge.measureWidth(text, textSize, 0f, scale)
    val resolvedHeight = modifier.height ?: 54f
    val radius = if (modifier.cornerRadius > 0f) modifier.cornerRadius else OxygenTheme.controlRadius
    val press = remember { SpringValue(1f, 0.99f, 0.30f, 0.0005f) }
    val hover = remember { SpringValue(0f, 1f, 0.2f, 0.002f) }

    val baseBtn = modifier.height(resolvedHeight)
        .cornerRadius(radius)
        .suppressHover()
    val btnModifier = if (enabled) baseBtn.clickable { onClick() } else baseBtn

    Canvas(
        modifier = btnModifier,
        intrinsicWidth = textW + 48f,
        intrinsicHeight = resolvedHeight
    ) { canvas: Canvas2D, n: Node ->
        val a = n.composedAlpha
        val hovTarget = if (n.hovered && enabled) 1f else 0f
        hover.to(hovTarget, 1f, if (n.hovered) 0.16f else 0.24f)
        val shortSide = min(n.w, n.h).coerceAtLeast(1f)
        val targetScale = if (n.pressed && enabled) ((shortSide - 5f) / shortSide).coerceAtLeast(0.90f) else 1f
        press.to(targetScale, 0.99f, if (n.pressed && enabled) 0.15f else 0.30f)

        val s = press.raw
        val sw = n.w * s
        val sh = n.h * s
        val sx = n.x + (n.w - sw) * 0.5f
        val sy = n.y + (n.h - sh) * 0.5f
        val rr = min(radius, sh * 0.48f)

        val topC: Int
        val botC: Int
        val borderC: Int
        val fgC: Int
        when {
            !enabled -> {
                topC = ColorUtil.scaleAlpha(OxygenTheme.slot, a)
                botC = topC
                borderC = ColorUtil.scaleAlpha(OxygenTheme.slotBorder, a)
                fgC = ColorUtil.scaleAlpha(OxygenTheme.textDim, a)
            }
            primary -> {
                val lift = hover.raw * 0.35f
                val pressDim = if (n.pressed) 0.22f else 0f
                val base = ColorUtil.lerp(0xFF5B7CFA.toInt(), 0xFF7B98FF.toInt(), lift)
                val t0 = ColorUtil.lerp(base, 0xFF4364E0.toInt(), pressDim)
                topC = ColorUtil.scaleAlpha(t0, a)
                botC = topC
                borderC = ColorUtil.scaleAlpha(0x52FFFFFF, a)
                fgC = ColorUtil.scaleAlpha(0xFFFFFFFF.toInt(), a)
            }
            danger -> {
                topC = ColorUtil.scaleAlpha(ColorUtil.lerp(0x1FFF8585, 0x33FF8585, hover.raw), a)
                botC = ColorUtil.scaleAlpha(ColorUtil.lerp(0x17FF8585, 0x2BFF8585, hover.raw), a)
                borderC = ColorUtil.scaleAlpha(0x4DFF8585, a)
                fgC = ColorUtil.scaleAlpha(OxygenTheme.danger, a)
            }
            else -> {
                topC = ColorUtil.scaleAlpha(ColorUtil.lerp(0x18FFFFFF, 0x26FFFFFF, hover.raw), a)
                botC = ColorUtil.scaleAlpha(ColorUtil.lerp(0x10FFFFFF, 0x1CFFFFFF, hover.raw), a)
                borderC = ColorUtil.scaleAlpha(ColorUtil.lerp(OxygenTheme.cardBorder, 0x4D7B98FF, hover.raw * 0.5f), a)
                fgC = ColorUtil.scaleAlpha(OxygenTheme.text, a)
            }
        }

        if (primary && enabled) {
            canvas.shadow(sx, sy, sw, sh, rr, ColorUtil.scaleAlpha(0x595B7CFA, (0.7f + 0.5f * hover.raw) * a), 15f, 2f)
        }
        canvas.verticalGradient(sx, sy, sw, sh, rr, topC, botC)
        // Specular top hairline along flat span (never pokes past rounded corners).
        if (sh > 8f) {
            val rSafe = min(rr, sw * 0.3f)
            val x0 = sx + rSafe + 1f
            val x1 = sx + sw - rSafe - 1f
            val cx = sx + sw * 0.5f
            val bright = ColorUtil.scaleAlpha(if (primary) 0x6EFFFFFF else 0x3EFFFFFF, a)
            val clear = 0x00FFFFFF
            canvas.horizontalGradient(x0, sy + 0.6f, (cx - x0).coerceAtLeast(1f), 1.5f, 0.75f, clear, bright)
            canvas.horizontalGradient(cx, sy + 0.6f, (x1 - cx).coerceAtLeast(1f), 1.5f, 0.75f, bright, clear)
        }
        canvas.outline(sx, sy, sw, sh, rr, borderC, 1.2f)
        canvas.text(n.x + n.w * 0.5f, n.y + n.h * 0.5f, text, textSize, fgC, centered = true)
    }
}

@Composable
fun ToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: UiModifier = Modifier.None
) {
    val sizeModifier = if (modifier.width == null || modifier.height == null) {
        modifier.width(92f).height(50f)
    } else modifier
    val pos = remember { SpringValue(if (checked) 1f else 0f, 0.60f, 0.346f, 0.001f) }
    val scale = remember { SpringValue(1f, 0.60f, 0.20f, 0.001f) }
    val track = remember { SpringValue(if (checked) 1f else 0f, 0.99f, 0.30f, 0.001f) }
    val halo = remember { SpringValue(0f, 1f, 0.22f, 0.003f) }

    Canvas(modifier = sizeModifier.onTap { onCheckedChange(!checked) }.suppressHover()) { canvas: Canvas2D, n: Node ->
        pos.to(if (checked) 1f else 0f, 0.60f, 0.346f)
        scale.to(if (n.pressed || n.hovered) 1.12f else 1f, 0.60f, 0.20f)
        track.to(if (checked) 1f else 0f, 0.99f, 0.30f)
        halo.to(if (n.pressed || n.hovered) 1f else 0f, 1f, 0.22f)

        val a = n.composedAlpha
        val h = n.h
        val w = n.w
        val trackR = h * 0.5f
        val trackT = track.raw.coerceIn(0f, 1f)

        canvas.roundRect(n.x, n.y, w, h, trackR, ColorUtil.scaleAlpha(OxygenTheme.switchOff, a))
        if (trackT > 0.002f) {
            canvas.roundRect(n.x, n.y, w, h, trackR, ColorUtil.scaleAlpha(0xFF5B7CFA.toInt(), trackT * a))
        }

        val pt = pos.raw.coerceIn(-0.05f, 1.05f)
        val sOff = h * 0.60f
        val sOn = h * 0.77f
        val pClamped = pt.coerceIn(0f, 1f)
        val size = sOff + (sOn - sOff) * pClamped
        val inset = (h * 0.13f) + (h * 0.115f - h * 0.13f) * pClamped
        val c0 = n.x + inset + sOff * 0.5f
        val c1 = n.x + w - inset - sOn * 0.5f
        val cx = c0 + (c1 - c0) * pt
        val cy = n.y + h * 0.5f

        val haloF = halo.raw
        if (haloF > 0.01f) {
            canvas.shadow(n.x + n.w * 0.5f - w * 0.45f, cy - h * 0.4f, w * 0.9f, h * 0.8f, h * 0.4f, ColorUtil.scaleAlpha(0x507B98FF, haloF * a), 9f, 0f)
        }

        val stretch = (abs(pos.velocity) * 0.32f).coerceIn(0f, size * 0.24f)
        val baseSize = size * scale.raw
        val kw = baseSize + stretch
        val kh = ((baseSize * baseSize) / kw.coerceAtLeast(1f)).coerceIn(h * 0.48f, h - 3f)
        val kx = (cx - kw * 0.5f).coerceIn(n.x + 1.5f, n.x + w - kw - 1.5f)
        val ky = cy - kh * 0.5f
        val kr = min(kw, kh) * 0.5f

        canvas.shadow(kx, ky, kw, kh, kr, ColorUtil.scaleAlpha(0x520E1A36, a), 3.5f, 1.2f)
        canvas.roundRect(kx, ky, kw, kh, kr, ColorUtil.scaleAlpha(0xFFF5F8FF.toInt(), a))
        canvas.roundRect(kx + kw * 0.22f, ky + kh * 0.15f, kw * 0.56f, kh * 0.26f, kh * 0.13f, ColorUtil.scaleAlpha(0x99FFFFFF.toInt(), a))
        val borderColor = ColorUtil.lerp(0x1AFFFFFF, 0x38FFFFFF, trackT)
        canvas.outline(n.x, n.y, w, h, trackR, ColorUtil.scaleAlpha(borderColor, a), 1f)
    }
}

@Composable
fun ToggleRow(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: UiModifier = Modifier.None
) {
    val rowModifier = modifier.heightOrDefault(72f)
        .fillMaxWidthIfNeeded()
        .glass(OxygenTheme.cardGlass()).cornerRadius(OxygenTheme.cardRadius)
        .padding(horizontal = 22f)
        .clickable { onCheckedChange(!checked) }
    Row(modifier = rowModifier, align = Align.CENTER_START, arrange = Arrange.SPACE_BETWEEN) {
        Column(spacing = 3f) {
            Text(title, 23, OxygenTheme.text)
            if (!description.isNullOrEmpty()) {
                Text(description, 17, OxygenTheme.textMuted)
            }
        }
        ToggleSwitch(checked, onCheckedChange)
    }
}

/** Click-drag slider with spring-following progress, hover/press thumb scale and glass value bubble. */
@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: UiModifier = Modifier.None,
    min: Float = 0f,
    max: Float = 1f,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    var dragging by remember { mutableStateOf(false) }
    val isDragging = dragging
    val tInit = if (max > min) ((value - min) / (max - min)).coerceIn(0f, 1f) else 0f
    val progress = remember { SpringValue(tInit, 0.96f, 0.35f, 0.0004f) }
    val knobScale = remember { SpringValue(1f, 0.60f, 0.20f, 0.001f) }
    val halo = remember { SpringValue(0f, 0.85f, 0.25f, 0.004f) }
    val tipAlpha = remember { SpringValue(0f, 1f, 0.14f, 0.004f) }

    val sliderModifier = modifier.heightOrDefault(44f).suppressHover().draggable { node ->
        if (enabled && node.w > 0f) {
            dragging = true
            val t = ((node.pointerX - node.x) / node.w).coerceIn(0f, 1f)
            onValueChange(min + (max - min) * t)
        }
    }.onDragEnd { dragging = false }

    Canvas(modifier = sliderModifier) { canvas: Canvas2D, n: Node ->
        val a = n.composedAlpha
        val targetT = if (max > min) ((value - min) / (max - min)).coerceIn(0f, 1f) else 0f
        progress.to(targetT, if (isDragging) 0.90f else 0.96f, if (isDragging) 0.15f else 0.35f)
        knobScale.to(if (enabled && (isDragging || n.hovered)) 1.127f else 1f, 0.60f, 0.20f)
        halo.to(if (!enabled) 0f else if (isDragging) 1f else if (n.hovered) 0.38f else 0f, 0.85f, 0.25f)
        tipAlpha.to(if (isDragging && enabled) 1f else 0f, 1f, 0.14f)

        val trackH = if (compact) (n.h * 0.24f).coerceIn(3f, 4f) else (n.h * 0.28f).coerceIn(6f, 8f)
        val cy = n.y + n.h * 0.5f
        val trackY = cy - trackH * 0.5f
        val t = progress.raw.coerceIn(-0.04f, 1.04f)
        val fillW = (n.w * t).coerceIn(0f, n.w)

        canvas.roundRect(n.x, trackY, n.w, trackH, trackH * 0.5f, ColorUtil.scaleAlpha(OxygenTheme.track, a))
        canvas.outline(n.x, trackY, n.w, trackH, trackH * 0.5f, ColorUtil.scaleAlpha(0x12FFFFFF, a), 1f)
        if (fillW > 0.5f) {
            val wDraw = max(trackH, fillW)
            canvas.roundRect(
                n.x, trackY, wDraw, trackH, trackH * 0.5f,
                ColorUtil.scaleAlpha(if (enabled) OxygenTheme.accent else OxygenTheme.textMuted, a)
            )
        }

        val baseKnob = if (compact) 5.5f else 7.5f
        val knobX = (n.x + n.w * t).coerceIn(n.x + baseKnob, n.x + n.w - baseKnob)
        val kr = baseKnob * knobScale.raw
        val haloF = halo.raw
        if (haloF > 0.01f) {
            canvas.shadow(knobX - kr, cy - kr, kr * 2f, kr * 2f, kr, ColorUtil.scaleAlpha(OxygenTheme.accent, 0.47f * haloF * a), if (compact) 6f else 11f, 0f)
        }
        canvas.shadow(knobX - kr, cy - kr, kr * 2f, kr * 2f, kr, ColorUtil.scaleAlpha(0x550E1830, a), if (compact) 3f else 4f, if (compact) 1f else 1.4f)
        canvas.circle(knobX, cy, kr, ColorUtil.scaleAlpha(if (enabled) OxygenTheme.switchKnob else 0xFFB8C0D4.toInt(), a))
        canvas.circleOutline(knobX, cy, kr - (if (compact) 0.8f else 1f), ColorUtil.scaleAlpha(if (enabled) OxygenTheme.accent else OxygenTheme.textMuted, a), if (compact) 1.4f else 2f)

        val tipA = tipAlpha.raw * a
        if (tipA > 0.01f) {
            val tipText = if (compact) 9 else 12
            val label = "${(t.coerceIn(0f, 1f) * 100f).roundToInt()}%"
            val tw = TextBridge.measureWidth(label, tipText, 0f, n.canvasScale)
            val bh = if (compact) 17f else 23f
            val bw = tw + if (compact) 12f else 20f
            val tipRadius = if (compact) 6f else 8f
            val bx = (knobX - bw * 0.5f).coerceIn(n.x - 4f, n.x + n.w - bw + 4f)
            val by = trackY - (if (compact) 6f else 9f) - bh
            canvas.shadow(bx, by, bw, bh, tipRadius, ColorUtil.scaleAlpha(OxygenTheme.popupGlow, tipA), if (compact) 7f else 9f, 2f)
            canvas.verticalGradient(bx, by, bw, bh, tipRadius, ColorUtil.scaleAlpha(OxygenTheme.popupTop, tipA), ColorUtil.scaleAlpha(OxygenTheme.popupBottom, tipA))
            canvas.outline(bx, by, bw, bh, tipRadius, ColorUtil.scaleAlpha(OxygenTheme.popupBorder, tipA), 1f)
            canvas.text(bx + bw * 0.5f, by + bh * 0.5f, label, tipText, ColorUtil.scaleAlpha(OxygenTheme.text, tipA), centered = true)
        }
    }
}

private const val TEXT_FIELD_PAD = 18f

private fun measureUiText(text: String, size: Int, scale: Float): Float =
    TextBridge.measureWidth(text, size, 0f, scale)

/** Maps a pointer event on the field to the nearest text boundary index, honoring scroll. */
private fun textIndexAtX(node: Node, state: TextFieldState, textSize: Int, scroll: Float): Int {
    val text = state.value
    if (text.isEmpty()) return 0
    val localX = node.pointerX - (node.x + TEXT_FIELD_PAD) + scroll
    val scale = node.canvasScale
    var best = 0
    var bestDist = kotlin.math.abs(localX)
    var index = 0
    while (index < text.length) {
        val cp = text.codePointAt(index)
        index += Character.charCount(cp)
        val w = measureUiText(text.substring(0, index), textSize, scale)
        val dist = kotlin.math.abs(w - localX)
        if (dist <= bestDist) {
            best = index
            bestDist = dist
        }
    }
    return best
}

private fun readClipboard(): String = try {
    GuiScreen.getClipboardString() ?: ""
} catch (_: Throwable) {
    ""
}

private fun writeClipboard(text: String) {
    try {
        GuiScreen.setClipboardString(text)
    } catch (_: Throwable) {
    }
}

/** Shared single-line editing key map; used by the TextField component and canvas-based screens. */
internal fun handleTextKey(state: TextFieldState, input: KeyInput, onEdit: () -> Unit): Boolean {
    val shift = input.shift
    if (input.ctrl) {
        when (input.keyCode) {
            Keyboard.KEY_A -> {
                state.selectAll()
                return true
            }
            Keyboard.KEY_C -> {
                state.selectedText()?.let { writeClipboard(it) }
                return true
            }
            Keyboard.KEY_X -> {
                val selected = state.selectedText() ?: return true
                writeClipboard(selected)
                state.deleteSelection()
                onEdit()
                return true
            }
            Keyboard.KEY_V -> {
                val clip = readClipboard()
                if (clip.isNotEmpty()) {
                    state.insertText(clip)
                    onEdit()
                }
                return true
            }
            Keyboard.KEY_BACK -> {
                state.deleteWordBackward()
                onEdit()
                return true
            }
            Keyboard.KEY_DELETE -> {
                state.deleteWordForward()
                onEdit()
                return true
            }
            Keyboard.KEY_LEFT -> {
                state.moveLeft(shift, ctrl = true)
                onEdit()
                return true
            }
            Keyboard.KEY_RIGHT -> {
                state.moveRight(shift, ctrl = true)
                onEdit()
                return true
            }
            Keyboard.KEY_HOME -> {
                state.moveHome(shift)
                onEdit()
                return true
            }
            Keyboard.KEY_END -> {
                state.moveEnd(shift)
                onEdit()
                return true
            }
            else -> return false
        }
    }
    return when (input.keyCode) {
        Keyboard.KEY_BACK -> {
            state.backspace()
            onEdit()
            true
        }
        Keyboard.KEY_DELETE -> {
            state.deleteForward()
            onEdit()
            true
        }
        Keyboard.KEY_LEFT -> {
            state.moveLeft(shift, ctrl = false)
            onEdit()
            true
        }
        Keyboard.KEY_RIGHT -> {
            state.moveRight(shift, ctrl = false)
            onEdit()
            true
        }
        Keyboard.KEY_HOME -> {
            state.moveHome(shift)
            onEdit()
            true
        }
        Keyboard.KEY_END -> {
            state.moveEnd(shift)
            onEdit()
            true
        }
        Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER, Keyboard.KEY_TAB -> true
        else -> {
            val ch = input.typedChar
            if (ch.code >= 32 && ch != '\u007F' && ch != '\r' && ch != '\n') {
                state.insertText(ch.toString())
                onEdit()
                true
            } else false
        }
    }
}

private fun drawTextField(
    canvas: Canvas2D,
    node: Node,
    state: TextFieldState,
    focused: Boolean,
    textSize: Int,
    placeholder: String,
    scrollState: MutableState<Float>,
    lastEditMs: Long,
    focusGlow: Float
) {
    val a = node.composedAlpha
    val text = state.value
    val cy = node.y + node.h * 0.5f
    val left = node.x + TEXT_FIELD_PAD
    val innerW = (node.w - TEXT_FIELD_PAD * 2f).coerceAtLeast(0f)
    val scale = node.canvasScale
    val caret = state.caret.coerceIn(0, text.length)
    val caretX = measureUiText(text.substring(0, caret), textSize, scale)
    val totalW = measureUiText(text, textSize, scale)
    val maxScroll = (totalW - innerW).coerceAtLeast(0f)
    var scroll = scrollState.value.coerceIn(0f, maxScroll)
    if (caretX - scroll > innerW) scroll = (caretX - innerW).coerceAtMost(maxScroll)
    if (caretX - scroll < 0f) scroll = caretX
    scroll = scroll.coerceIn(0f, maxScroll)
    if (scrollState.value != scroll) scrollState.value = scroll

    if (text.isEmpty()) {
        if (placeholder.isNotEmpty()) {
            canvas.text(left, cy, placeholder, textSize, ColorUtil.scaleAlpha(OxygenTheme.textMuted, a))
        }
    } else {
        canvas.pushScissor(node.x + 3f, node.y + 2f, (node.w - 6f).coerceAtLeast(0f), (node.h - 4f).coerceAtLeast(0f))
        try {
            if (state.hasSelection) {
                val start = state.selectionStart.coerceIn(0, text.length)
                val end = state.selectionEnd.coerceIn(start, text.length)
                val sx = measureUiText(text.substring(0, start), textSize, scale) - scroll
                val ex = measureUiText(text.substring(0, end), textSize, scale) - scroll
                canvas.roundRect(
                    left + sx, cy - textSize * 0.62f,
                    (ex - sx).coerceAtLeast(2f), textSize * 1.24f,
                    3f, ColorUtil.scaleAlpha(0x5593AAFF, a)
                )
            }
            canvas.text(left - scroll, cy, text, textSize, ColorUtil.scaleAlpha(OxygenTheme.text, a))
        } finally {
            canvas.popScissor()
        }
    }

    if (focused) {
        val now = System.currentTimeMillis()
        val blinkOn = now - lastEditMs < 450L || (now / 530L) % 2L == 0L
        if (blinkOn) {
            val caretPos = (left + caretX - scroll).coerceIn(node.x + 3f, node.x + node.w - 4f)
            canvas.roundRect(caretPos, cy - textSize * 0.56f, 2.2f, textSize * 1.12f, 1.1f, ColorUtil.scaleAlpha(OxygenTheme.accent, a))
        }
    }
    if (focusGlow > 0.01f) {
        canvas.outline(
            node.x - 3f, node.y - 3f, node.w + 6f, node.h + 6f,
            OxygenTheme.controlRadius + 3f,
            ColorUtil.scaleAlpha(0x2B7B98FF, focusGlow * a), 2.5f
        )
    }
}

@Composable
fun TextField(
    state: TextFieldState,
    modifier: UiModifier = Modifier.None,
    placeholder: String = "",
    textSize: Int = 22,
    onValueChange: ((String) -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    var dragActive by remember { mutableStateOf(false) }
    var lastEditMs by remember { mutableStateOf(0L) }
    val scrollState = remember { mutableStateOf(0f) }
    val focusSpring = remember { SpringValue(0f, 1f, 0.2f, 0.003f) }
    focusSpring.to(if (focused) 1f else 0f, 1f, if (focused) 0.16f else 0.24f)
    val focusT = focusSpring.value

    fun edited() {
        lastEditMs = System.currentTimeMillis()
        onValueChange?.invoke(state.value)
    }

    val fieldModifier = modifier.heightOrDefault(54f)
        .background(ColorUtil.lerp(OxygenTheme.controlBg, 0x267B98FF, focusT), OxygenTheme.controlRadius)
        .border(ColorUtil.lerp(OxygenTheme.cardBorder, OxygenTheme.accent, focusT), 1f + focusT * 0.4f)
        .focusable(true)
        .onFocusChange { isFocused ->
            focused = isFocused
            if (isFocused) lastEditMs = System.currentTimeMillis()
            if (!isFocused) dragActive = false
        }
        .onKeyInput { input -> handleTextKey(state, input) { edited() } }
        .draggable { node ->
            val index = textIndexAtX(node, state, textSize, scrollState.value)
            if (!dragActive) {
                val extend = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)
                state.placeCaret(index, extend)
            } else {
                state.extendSelectionTo(index)
            }
            dragActive = true
            lastEditMs = System.currentTimeMillis()
        }
        .onDragEnd { dragActive = false }
    Canvas(modifier = fieldModifier) { canvas: Canvas2D, n: Node ->
        drawTextField(canvas, n, state, focused, textSize, placeholder, scrollState, lastEditMs, focusT)
    }
}

/** Horizontal segmented selector (single choice) with glass selection pills. */
@Composable
fun Segmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: UiModifier = Modifier.None
) {
    Row(modifier = modifier, align = Align.CENTER_START, spacing = 8f) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier.height(48f)
                    .glass(OxygenTheme.controlChipGlass(selected))
                    .padding(horizontal = 20f)
                    .cornerRadius(OxygenTheme.controlRadius)
                    .clickable { onSelect(index) },
                align = Align.CENTER
            ) {
                Text(label, 20, if (selected) OxygenTheme.text else OxygenTheme.textMuted)
            }
        }
    }
}

/**
 * Segmented mode capsule (ClickGui / HUD Editor bottom switch, ClientSetting page header tabs).
 * Miuix-style sliding glider in a single accent color: left-edge (T 0.35s) and width (T 0.32s)
 * springs drift out of phase for a liquid stretch, and segment labels are lerped inside the painter
 * so sliding causes zero recomposition. Segment widths default to the measured label widths;
 * [enterFrom] plays an entry slide from that segment index to [selected]; [onSlideSettled] fires on
 * the render thread once a user-initiated slide settles (screens use it to defer an actual screen
 * switch by one frame, never from inside the draw pass itself).
 */
@Composable
fun ModeSwitch(
    labels: List<String>,
    selected: Int,
    onSelected: (Int) -> Unit,
    modifier: UiModifier = Modifier.None,
    tags: List<String> = List(labels.size) { "mode:$it" },
    widths: List<Float>? = null,
    segPadH: Float = 17f,
    enterFrom: Int? = null,
    textSize: Int = 13,
    onSlideSettled: (() -> Unit)? = null
) {
    val height = modifier.height ?: 46f
    val pad = 4f
    val segH = height - pad * 2f
    val resolved = widths ?: labels.map {
        TextBridge.measureWidth(it, textSize, 0f, currentCanvasScale()) + segPadH * 2f
    }
    val starts = ArrayList<Float>(resolved.size)
    for (i in resolved.indices) starts.add(if (i == 0) pad else starts[i - 1] + resolved[i - 1])
    val maxIndex = (resolved.size - 1).coerceAtLeast(0).toFloat()
    val initial = (enterFrom ?: selected).toFloat()
    val edge = remember { SpringValue(initial, 0.95f, 0.35f, 0.001f) }
    val span = remember { SpringValue(initial, 0.95f, 0.32f, 0.001f) }
    val pending = remember { arrayOfNulls<Int>(1) }
    val segNodes = remember(labels.size) { arrayOfNulls<Node>(labels.size) }
    val hoverSprings = remember(labels.size) { Array(labels.size) { SpringValue(0f, 1f, 0.20f, 0.002f) } }

    fun segLerp(cursor: Float, values: List<Float>): Float {
        val i = floor(cursor).toInt().coerceIn(0, resolved.size - 1)
        val f = (cursor - i).coerceIn(0f, 1f)
        val v0 = values[i]
        val v1 = if (i + 1 < values.size) values[i + 1] else v0
        return v0 + (v1 - v0) * f
    }

    Box(
        modifier = modifier.cornerRadius(height * 0.5f)
            .glass(OxygenTheme.shellGlass.copy(glowBlur = 18f, bevelHeight = 6f))
            .suppressHover(),
        align = Align.TOP_START
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(height)) { canvas: Canvas2D, n ->
            val target = selected.toFloat()
            edge.to(target, 0.95f, 0.35f)
            span.to(target, 0.95f, 0.32f)
            val a = n.composedAlpha
            val g = OxygenTheme.gliderGlass
            val p = edge.raw.coerceIn(-0.04f, maxIndex + 0.04f)
            val stretch = (abs(edge.velocity) * 0.045f).coerceIn(0f, 7f)
            val gh = segH + stretch
            val gy = n.y + pad - (gh - segH) * 0.5f
            val gx = n.x + segLerp(p, starts)
            val gw = segLerp(span.raw.coerceIn(0f, maxIndex), resolved)
            labels.indices.forEach { index ->
                val hs = hoverSprings[index]
                val hov = segNodes.getOrNull(index)?.hovered == true
                hs.to(if (hov) 1f else 0f, 1f, 0.20f)
                val hv = hs.raw.coerceIn(0f, 1f)
                if (hv > 0.004f) {
                    val hx = n.x + starts[index]
                    val hw = resolved[index]
                    val strength = if (index == selected) 0x0E else 0x20
                    canvas.roundRect(
                        hx + 1f, n.y + pad + 1f, (hw - 2f).coerceAtLeast(2f), segH - 2f,
                        (segH - 2f) * 0.5f,
                        ColorUtil.scaleAlpha(0xFFFFFFFF.toInt(), (strength / 255f * hv * a).coerceIn(0f, 1f))
                    )
                }
            }
            canvas.shadow(gx, gy, gw, gh, segH * 0.5f, ColorUtil.scaleAlpha(g.glowColor, a), g.glowBlur, g.glowOffsetY)
            canvas.roundRect(gx, gy, gw, gh, segH * 0.5f, ColorUtil.scaleAlpha(g.topColor, a))
            canvas.outline(gx, gy, gw, gh, segH * 0.5f, ColorUtil.scaleAlpha(g.borderColor, a), 1.2f)
            canvas.roundRect(gx + gw * 0.18f, gy + 1f, gw * 0.64f, 1.4f, 0.7f, ColorUtil.scaleAlpha(g.rimHighlight, a))
            val cy = n.y + n.h * 0.5f
            labels.forEachIndexed { index, label ->
                val proximity = 1f - abs(edge.raw - index).coerceIn(0f, 1f)
                canvas.text(
                    n.x + starts[index] + resolved[index] * 0.5f, cy, label, textSize,
                    ColorUtil.lerp(OxygenTheme.textMuted, 0xFFFFFFFF.toInt(), proximity), centered = true
                )
            }

            val queued = pending[0]
            if (queued != null && !edge.isRunning && !span.isRunning &&
                abs(edge.raw - target) < 0.01f && abs(span.raw - target) < 0.01f
            ) {
                pending[0] = null
                onSlideSettled?.invoke()
            }
        }
        Row(modifier = Modifier.fillMaxWidth().height(height).padding(pad), spacing = 0f) {
            resolved.forEachIndexed { index, width ->
                Box(
                    modifier = Modifier.width(width).height(segH)
                        .cornerRadius(segH * 0.5f)
                        .suppressHover()
                        .onPlaced { n -> segNodes[index] = n }
                        .tag(tags[index]).clickable {
                            if (selected != index) {
                                pending[0] = index
                                onSelected(index)
                            }
                        },
                    align = Align.CENTER
                ) {}
            }
        }
    }
}

/**
 * Modal dialog rendered in-tree as the last sibling. Scrim and card fade together via [alphaFactor];
 * card uses a high-alpha frosted glass surface so it stays visually consistent over the main window.
 */
@Composable
fun Dialog(
    title: String,
    onClose: () -> Unit,
    modifier: UiModifier = Modifier.width(720f),
    alphaFactor: Float = 1f,
    interactive: Boolean = true,
    showCloseButton: Boolean = true,
    content: @Composable () -> Unit
) {
    val enter = remember { SpringValue(0f, 1f, 0.12f, 0.004f) }
    enter.to(1f, 1f, 0.12f)
    val a = (enter.value * alphaFactor).coerceIn(0f, 1f)
    var outerMod = Modifier.fillMaxSize()
        .alpha(a)
        .background(0x7A0B1224.toInt(), 0f)
        .suppressHover()
        .disableInput(!interactive)
    if (interactive) outerMod = outerMod.clickable { onClose() }.tag("dialog:backdrop")
    Box(
        modifier = outerMod,
        align = Align.CENTER
    ) {
        var cardMod = modifier.padding(24f).cornerRadius(OxygenTheme.sectionRadius)
            .glass(OxygenTheme.popupGlass)
            .suppressHover()
        cardMod = if (interactive) cardMod.clickable { } else cardMod.disableInput()
        Box(
            modifier = cardMod,
            align = Align.TOP_START
        ) {
            Column(modifier = Modifier.fillMaxWidth(), spacing = 14f) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    align = Align.CENTER_START,
                    arrange = Arrange.SPACE_BETWEEN
                ) {
                    Text(title, 26, OxygenTheme.text)
                    if (showCloseButton) {
                        Button(
                            Lang.tr("oxygenui.common.close"),
                            onClose,
                            primary = false,
                            enabled = interactive,
                            textSize = 16,
                            modifier = if (interactive) Modifier.height(38f).tag("dialog:close") else Modifier.height(38f)
                        )
                    }
                }
                content()
            }
        }
    }
}

/**
 * Virtualized vertical list: only visible items are composed and drawn; container clips via scissor,
 * follows wheel input through a spring offset, and overlays a breathing draggable scrollbar (the
 * content is narrowed by [SCROLLBAR_GUTTER] while the scrollbar is visible so they never overlap).
 */
@Composable
fun LazyColumn(
    scroll: ScrollState,
    itemCount: Int,
    itemHeight: Float,
    itemSpacing: Float,
    modifier: UiModifier = Modifier.None,
    onUserScroll: (() -> Unit)? = null,
    content: @Composable (Int) -> Unit
) {
    val baseModifier = if (modifier.height == null) modifier.height(300f).fillMaxWidth() else modifier
    val viewportHeight = baseModifier.height ?: 300f
    val stride = (itemHeight + itemSpacing).coerceAtLeast(1f)
    val total = itemCount * itemHeight + (itemCount - 1).coerceAtLeast(0) * itemSpacing
    val maxScroll = (total - viewportHeight).coerceAtLeast(0f)
    scroll.tick(maxScroll)
    val effective = scroll.displayValue.coerceIn(-14f, maxScroll + 14f)
    val indexPos = effective.coerceIn(0f, maxScroll)
    val first = floor(indexPos / stride).toInt().coerceIn(0, (itemCount - 1).coerceAtLeast(0))
    val last = min(itemCount - 1, first + ceil(viewportHeight / stride).toInt() + 1)

    val viewportW = remember { mutableStateOf(0f) }
    Box(
        modifier = baseModifier.clip(true).scrollable { notches ->
            onUserScroll?.invoke()
            scroll.scrollBy(notches, maxScroll)
        }.onMeasured { n -> if (viewportW.value != n.w) viewportW.value = n.w },
        align = Align.TOP_START
    ) {
        val showBar = maxScroll > 0.5f
        val measuredW = viewportW.value
        Column(
            modifier = if (showBar && measuredW > 0f) {
                Modifier.width((measuredW - SCROLLBAR_GUTTER).coerceAtLeast(0f)).offset(y = -effective)
            } else {
                Modifier.fillMaxWidth().offset(y = -effective)
            },
            spacing = itemSpacing
        ) {
            val leading = (first * stride).coerceAtLeast(0f)
            if (leading > 0f) Spacer(Modifier.height(leading))
            for (index in first..last) {
                key(index) {
                    content(index)
                }
            }
        }
        if (maxScroll > 0.5f) {
            ScrollBarOverlay(
                scroll = scroll,
                maxScroll = maxScroll,
                viewportHeight = viewportHeight,
                modifier = Modifier.offset(x = (viewportW.value - 12f).coerceAtLeast(0f))
            )
        }
    }
}
