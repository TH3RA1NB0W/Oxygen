package org.oxygen.gui.hud.elements

import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import org.lwjgl.input.Keyboard
import org.oxygen.Oxygen
import org.oxygen.event.events.KeyEvent
import org.oxygen.graphics.core.ColorUtil
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.gui.hud.HudElement
import org.oxygen.gui.hud.HudSpace
import org.oxygen.managers.HudManager
import org.oxygen.module.Category
import org.oxygen.module.Module
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Compact arrow-key module toggle menu, owned by [HudManager].
 */
object TabGuiHudElement : HudElement("tabgui", "TabGui", defaultVisible = false) {

    private enum class Level { CATEGORY, MODULE }

    private const val DEFAULT_X = 8f
    private const val DEFAULT_Y = 8f
    private const val ROW_H = 18f
    private const val PAD = 5f
    private const val CAT_W = 100f
    private const val MOD_W = 124f
    private const val GAP = 6f
    private const val RADIUS = 6f

    // HUD theme tokens shared with ModuleList / Logo / Potion (#252229 glass, white accent).
    private const val PANEL_BLUR = 0x9E252229.toInt()
    private const val PANEL_SOLID = 0xED252229.toInt()
    private const val C_BORDER = 0x1AFFFFFF
    private const val C_SELECTION = 0x24FFFFFF
    private const val C_BAR = 0xFFFFFFFF.toInt()
    private const val C_TEXT = 0xFFFFFFFF.toInt()
    private const val C_TEXT_SECONDARY = 0xCCFFFFFF.toInt()
    private const val C_TEXT_MUTED = 0xFFB4B4B4.toInt()

    private val canvas = Canvas2D()

    private var level = Level.CATEGORY
    private var categoryIndex = 0
    private var moduleIndex = 0

    private var lastFrameNanos = 0L
    private var subAnim = 0f

    private fun categories(): List<Category> = Category.entries.filter { category ->
        Oxygen.moduleManager.modules.any { it.category == category && !it.noSetToggle }
    }

    private fun modulesOf(category: Category): List<Module> =
        Oxygen.moduleManager.modules.filter { it.category == category && !it.noSetToggle }

    private fun currentModules(): List<Module> =
        categories().getOrNull(categoryIndex)?.let { modulesOf(it) } ?: emptyList()

    fun close() {
        level = Level.CATEGORY
    }

    /** Forwarded from [HudManager.onKey] while the HUD editor is closed. */
    fun onKey(event: KeyEvent) {
        if (!visible || mc.currentScreen != null || !Oxygen.isLoad) {
            level = Level.CATEGORY
            return
        }
        when (event.key) {
            Keyboard.KEY_UP -> {
                if (level == Level.CATEGORY) {
                    categoryIndex = wrap(categoryIndex - 1, categories().size)
                } else {
                    moduleIndex = wrap(moduleIndex - 1, currentModules().size)
                }
                event.isCancelled = true
            }
            Keyboard.KEY_DOWN -> {
                if (level == Level.CATEGORY) {
                    categoryIndex = wrap(categoryIndex + 1, categories().size)
                } else {
                    moduleIndex = wrap(moduleIndex + 1, currentModules().size)
                }
                event.isCancelled = true
            }
            Keyboard.KEY_RIGHT, Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> {
                if (level == Level.CATEGORY) {
                    if (currentModules().isNotEmpty()) {
                        level = Level.MODULE
                        moduleIndex = 0
                        event.isCancelled = true
                    }
                } else {
                    currentModules().getOrNull(moduleIndex)?.let { module ->
                        if (!module.noSetToggle) module.toggle = !module.toggle
                    }
                    event.isCancelled = true
                }
            }
            Keyboard.KEY_LEFT, Keyboard.KEY_ESCAPE -> {
                if (level == Level.MODULE) {
                    level = Level.CATEGORY
                    event.isCancelled = true
                }
            }
        }
    }

    override fun render(sr: ScaledResolution): Boolean {
        val categories = categories()
        if (categories.isEmpty()) return false
        if (mc.currentScreen != null || HudManager.editorOpen || mc.gameSettings.showDebugInfo) {
            level = Level.CATEGORY
            return false
        }
        if (!placed) {
            placeDefault(DEFAULT_X, DEFAULT_Y, sr)
        }
        val baseX = x
        val baseY = y

        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016f else min(0.1f, (now - lastFrameNanos) / 1.0e9f)
        lastFrameNanos = now
        val targetSub = if (level == Level.MODULE) 1f else 0f
        if (HudManager.isGuiAnimationEnabled()) {
            val k = 1f - exp((-dt * 16f).toDouble()).toFloat()
            subAnim += (targetSub - subAnim) * k
        } else {
            subAnim = targetSub
        }

        val space = HudSpace(sr)
        // The category panel is always shown; only the module submenu slides out on Right.
        val catX = baseX
        val catH = categories.size * ROW_H + PAD * 2f
        val allModules = currentModules()
        val maxRows = max(1, ((sr.scaledHeight - baseY * 2f - PAD * 2f) / ROW_H).toInt())
        val moduleScroll = if (allModules.size <= maxRows) 0
            else (moduleIndex - maxRows / 2).coerceIn(0, allModules.size - maxRows)
        val modules = if (allModules.size <= maxRows) allModules
            else allModules.subList(moduleScroll, moduleScroll + maxRows)
        val modH = modules.size * ROW_H + PAD * 2f
        val modSlide = (1f - subAnim) * 10f
        val modX = catX + CAT_W + GAP + modSlide
        val modY = min(baseY + PAD + categoryIndex * ROW_H, max(baseY, sr.scaledHeight.toFloat() - modH - baseY))
        val showModules = subAnim > 0.01f && modules.isNotEmpty()
        val modAlpha = subAnim

        setDynamicBounds(
            catX, baseY,
            CAT_W + (if (showModules) GAP + MOD_W else 0f),
            max(catH, if (showModules) modH else 0f)
        )

        val useBlur = HudManager.blur && BlurEngine.isAvailable()
        if (useBlur) {
            drawBlurPanel(catX, baseY, CAT_W, catH, 1f)
            if (showModules) drawBlurPanel(modX, modY, MOD_W, modH, modAlpha)
        }

        canvas.begin(sr)
        try {
            val s = space.scale
            drawPanel(canvas, space, catX, baseY, CAT_W, catH, 1f, !useBlur)
            drawSelection(canvas, space, catX, baseY + PAD + categoryIndex * ROW_H, CAT_W, 1f)

            if (showModules) {
                val selectedRow = (moduleIndex - moduleScroll).coerceIn(0, modules.size - 1)
                drawPanel(canvas, space, modX, modY, MOD_W, modH, modAlpha, !useBlur)
                drawSelection(canvas, space, modX, modY + PAD + selectedRow * ROW_H, MOD_W, modAlpha)
                val dotColor = fade(C_TEXT, modAlpha)
                modules.forEachIndexed { index, module ->
                    if (!module.toggle) return@forEachIndexed
                    val cy = modY + PAD + index * ROW_H + ROW_H * 0.5f
                    canvas.circle(space.vx(modX + MOD_W - PAD - 5f), space.vy(cy), 3f / s, dotColor)
                }
            }
            canvas.flush()
        } finally {
            canvas.end()
        }

        mc.entityRenderer.setupOverlayRendering()
        GlStateManager.pushMatrix()
        try {
            GlStateManager.enableBlend()
            val font = Oxygen.fontmanager.font(18)
            val textH = font.getHeight().toFloat()
            val textY: (Float) -> Float = { rowY -> rowY + (ROW_H - textH) * 0.5f }

            // Flat white HUD text: no drop shadow (matches ModuleList / Logo and design preview).
            categories.forEachIndexed { index, category ->
                val base = if (index == categoryIndex) C_TEXT else C_TEXT_SECONDARY
                font.drawString(
                    category.type, catX + PAD + 8f, textY(baseY + PAD + index * ROW_H), base
                )
            }

            if (showModules) {
                val selectedRow = (moduleIndex - moduleScroll).coerceIn(0, modules.size - 1)
                modules.forEachIndexed { index, module ->
                    val base = when {
                        index == selectedRow || module.toggle -> C_TEXT
                        else -> C_TEXT_MUTED
                    }
                    font.drawString(
                        module.name, modX + PAD + 6f, textY(modY + PAD + index * ROW_H), fade(base, modAlpha)
                    )
                }
            }
        } finally {
            GlStateManager.popMatrix()
            GlStateManager.color(1f, 1f, 1f, 1f)
        }
        return true
    }

    /** Scales a token's own alpha by the animation factor (withAlpha would overwrite it with 1f). */
    private fun fade(color: Int, factor: Float): Int =
        ColorUtil.withAlpha(color, (ColorUtil.alphaOf(color) / 255f) * factor)

    private fun drawBlurPanel(x: Float, y: Float, w: Float, h: Float, alpha: Float) {
        // BlurEngine panel coordinates/radius are scaled GUI logical px (same convention as other HUD elements).
        // Fade the whole panel (blur + tint) via opacity so the collapsed submenu backdrop dissolves
        // into the unblurred scene instead of leaving a blurred rectangle behind a fading tint.
        BlurEngine.panel(x, y, w, h)
            .round(RADIUS)
            .smooth()
            .tint(PANEL_BLUR)
            .opacity(alpha)
            .noGlow()
            .draw()
    }

    private fun drawPanel(
        canvas: Canvas2D,
        space: HudSpace,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        alpha: Float,
        drawSolid: Boolean
    ) {
        val s = space.scale
        val vx = space.vx(x)
        val vy = space.vy(y)
        val vw = w / s
        val vh = h / s
        val r = RADIUS / s
        if (drawSolid) {
            canvas.roundRect(vx, vy, vw, vh, r, fade(PANEL_SOLID, alpha))
        }
        canvas.outline(vx, vy, vw, vh, r, fade(C_BORDER, alpha), 1f / s)
    }

    private fun drawSelection(canvas: Canvas2D, space: HudSpace, x: Float, y: Float, w: Float, alpha: Float) {
        val s = space.scale
        canvas.roundRect(
            space.vx(x + 3f), space.vy(y), (w - 6f) / s, ROW_H / s, 4f / s,
            fade(C_SELECTION, alpha)
        )
        canvas.roundRect(
            space.vx(x + 3f), space.vy(y + 2f), 2.5f / s, (ROW_H - 4f) / s, 1.25f / s,
            fade(C_BAR, alpha)
        )
    }

    private fun wrap(index: Int, size: Int): Int =
        if (size <= 0) 0 else ((index % size) + size) % size
}
