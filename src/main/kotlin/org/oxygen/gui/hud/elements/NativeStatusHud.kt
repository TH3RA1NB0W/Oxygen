package org.oxygen.gui.hud.elements

import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.item.ItemStack
import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import org.oxygen.event.events.Render2DEvent
import org.oxygen.event.events.RenderGuiEvent
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.managers.HudManager
import org.oxygen.gui.hud.HudElement
import org.oxygen.gui.hud.HudSpace
import org.oxygen.utils.MinecraftWrapper
import org.oxygen.graphics.effects.BlurEngine
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

object NativeStatusHud : HudElement("status", "StatusHud", 0f, 0f, defaultVisible = true) {

    private const val W = 202f
    private const val HOTBAR_H = 26f
    private const val HOTBAR_RADIUS = 9f
    private const val SLOT = 20f
    private const val SLOT_GAP = 2f
    private const val SLOT_PAD = 3f
    private const val SLOT_RADIUS = 5f
    private const val BOTTOM_MARGIN = 6f

    private const val XP_H = 4f
    private const val XP_GAP = 5f
    private const val CHIP_H = 12f
    private const val PILL_H = 14f
    private const val PILL_GAP = 4f
    private const val PILL_RADIUS = 7f
    private const val PILL_W = (W - PILL_GAP) / 2f
    private const val STATUS_GAP = 5f
    private const val ARMOR_H = 12f
    private const val ARMOR_RADIUS = 6f
    private const val ARMOR_GAP = 5f
    private const val ARMOR_COLOR = 0xFFA9C4F5.toInt()

    private const val BG_BLUR = 0xAD252229.toInt()
    private const val BG_SOLID = 0xED252229.toInt()
    private const val BORDER = 0x1AFFFFFF
    private const val XP_TRACK = 0xE61A181D.toInt()
    private const val XP_BORDER = 0x1FFFFFFF
    private const val XP_FILL = 0xFF8BE28B.toInt()
    private const val CHIP_BG = 0xF2201E26.toInt()
    private const val CHIP_BORDER = 0x24FFFFFF

    private const val SLOT_FILL = 0x0AFFFFFF
    private const val SELECTED_FILL = 0x3393AAFF
    private const val SELECTED_BORDER = 0xD993AAFF.toInt()

    private const val HEALTH_COLOR = 0xFFFF6F7D.toInt()
    private const val HEALTH_LOW = 0xFFFF4D5E.toInt()
    private const val FOOD_COLOR = 0xFFF0B45A.toInt()

    private const val TEXT_COLOR = 0xFFECECF1.toInt()
    private const val SLOT_COUNT_COLOR = 0xFFFFFFFF.toInt()
    private const val DURABILITY_TRACK = 0x80000000.toInt()
    private const val DURABILITY_GOOD = 0xFF62D26F.toInt()
    private const val DURABILITY_WARN = 0xFFF0C36A.toInt()
    private const val DURABILITY_LOW = 0xFFFF6B7A.toInt()

    private val canvas = Canvas2D()

    override val layoutEditable: Boolean get() = false

    private var lastSelectedSlot = -1
    private var lastSelectedStack: ItemStack? = null
    private var highlightUntilMs = 0L
    private const val HIGHLIGHT_MS = 1800L
    private const val HIGHLIGHT_FADE_MS = 400L

    @JvmStatic
    fun shouldReplaceHotbar(): Boolean {
        if (!visible) return false
        val mc = Minecraft.getMinecraft()
        if (mc.thePlayer == null) return false
        if (mc.playerController == null) return false
        if (mc.gameSettings.showDebugInfo || HudManager.editorOpen) return false
        return true
    }

    @SubscribeEvent
    fun onOverlayPre(event: RenderGameOverlayEvent.Pre) {
        if (!visible) return
        val mc = Minecraft.getMinecraft()
        val player = mc.thePlayer ?: return
        if (mc.playerController == null) return
        if (mc.gameSettings.showDebugInfo || HudManager.editorOpen) return

        // Spectator: Forge bypasses GuiIngame.renderTooltip (switches to GuiSpectator), so our
        // RenderGuiEvent hook never fires; dispatch it here at the HOTBAR pre point.
        if (player.isSpectator && event.type == RenderGameOverlayEvent.ElementType.HOTBAR) {
            Render2DEvent(event.resolution, event.partialTicks).call()
            RenderGuiEvent(event.resolution).call()
            return
        }

        when (event.type) {
            RenderGameOverlayEvent.ElementType.EXPERIENCE,
            RenderGameOverlayEvent.ElementType.HEALTH,
            RenderGameOverlayEvent.ElementType.FOOD,
            RenderGameOverlayEvent.ElementType.ARMOR,
            RenderGameOverlayEvent.ElementType.AIR,
            RenderGameOverlayEvent.ElementType.HEALTHMOUNT,
            RenderGameOverlayEvent.ElementType.JUMPBAR -> event.isCanceled = true
            else -> Unit
        }
    }

    override fun render(sr: ScaledResolution): Boolean {
        if (!visible) return false
        val player = MinecraftWrapper.player ?: return false
        val spectator = player.isSpectator
        val creative = !spectator && player.capabilities.isCreativeMode

        val screenW = sr.scaledWidth.toFloat()
        val screenH = sr.scaledHeight.toFloat()
        val hx = ((screenW - W) / 2f).roundToInt().toFloat()
        val hotbarY = (screenH - BOTTOM_MARGIN - HOTBAR_H).roundToInt().toFloat()
        val xpY = hotbarY - XP_GAP - XP_H
        val chipY = xpY + XP_H / 2f - CHIP_H / 2f
        val statusY = xpY - 4f - STATUS_GAP - PILL_H
        val armor = if (creative) 0 else player.totalArmorValue
        val showArmor = armor > 0
        val armorY = statusY - ARMOR_GAP - ARMOR_H

        val space = HudSpace(sr)
        val levelText = player.experienceLevel.toString()
        val chipW = max(20f, space.textWidth(levelText, 10f) + 10f)
        val chipX = (hx + (W - chipW) / 2f).roundToInt().toFloat()

        val useBlur = HudManager.blur && BlurEngine.isAvailable()
        val hotbarBlur = useBlur && drawBlur(hx, hotbarY, W, HOTBAR_H, HOTBAR_RADIUS)
        val leftBlur = !creative && useBlur && drawBlur(hx, statusY, PILL_W, PILL_H, PILL_RADIUS)
        val rightBlur = !creative && useBlur && drawBlur(hx + PILL_W + PILL_GAP, statusY, PILL_W, PILL_H, PILL_RADIUS)
        val armorBlur = showArmor && useBlur && drawBlur(hx, armorY, PILL_W, ARMOR_H, ARMOR_RADIUS)

        val selectedSlot = player.inventory.currentItem
        val selectedStack = player.inventory.mainInventory.getOrNull(selectedSlot)
        val now = System.currentTimeMillis()
        if (selectedSlot != lastSelectedSlot || !sameItem(selectedStack, lastSelectedStack)) {
            lastSelectedSlot = selectedSlot
            lastSelectedStack = selectedStack
            highlightUntilMs = now + HIGHLIGHT_MS
        }
        val remainingHighlight = (highlightUntilMs - now).coerceAtLeast(0L)
        val highlightAlpha = when {
            remainingHighlight <= 0L -> 0f
            remainingHighlight < HIGHLIGHT_FADE_MS -> remainingHighlight.toFloat() / HIGHLIGHT_FADE_MS
            else -> 1f
        }

        val labelTop = when {
            creative -> hotbarY
            showArmor -> armorY
            else -> statusY
        }
        setDynamicBounds(hx, labelTop, W, hotbarY + HOTBAR_H - labelTop)
        drawShapes(
            sr, selectedSlot, creative,
            hx, hotbarY, xpY, statusY, armorY, armor, showArmor, chipX, chipY, chipW,
            hotbarBlur, leftBlur, rightBlur, armorBlur
        )
        drawItemIcons(player, hx, hotbarY)
        drawDurabilityOverlays(sr, player, hx, hotbarY)
        drawTexts(
            sr, screenW, creative,
            hx, hotbarY, statusY, armorY, armor, showArmor, chipX, chipY, chipW, levelText,
            labelTop - 18f,
            selectedStack.takeIf { highlightAlpha > 0f && it != null }, highlightAlpha
        )
        return true
    }

    private fun sameItem(a: ItemStack?, b: ItemStack?): Boolean {
        if (a == null || b == null) return a == b
        return a.item === b.item && a.itemDamage == b.itemDamage && a.stackSize == b.stackSize
    }

    private fun drawBlur(x: Float, y: Float, w: Float, h: Float, radius: Float): Boolean = try {
        BlurEngine.panel(x, y, w, h)
            .round(radius)
            .smooth()
            .tint(BG_BLUR)
            .noGlow()
            .draw()
    } catch (_: Throwable) {
        false
    }

    private fun drawShapes(
        sr: ScaledResolution,
        selectedSlot: Int,
        creative: Boolean,
        hx: Float,
        hotbarY: Float,
        xpY: Float,
        statusY: Float,
        armorY: Float,
        armor: Int,
        showArmor: Boolean,
        chipX: Float,
        chipY: Float,
        chipW: Float,
        hotbarBlur: Boolean,
        leftBlur: Boolean,
        rightBlur: Boolean,
        armorBlur: Boolean
    ) {
        val player = MinecraftWrapper.player ?: return
        val t = VirtualCanvas.transform(sr)
        val s = t.scale
        if (s <= 0f) return

        canvas.begin(sr)
        try {
            drawPanel(canvas, t, hx, hotbarY, W, HOTBAR_H, HOTBAR_RADIUS, hotbarBlur)

            for (i in 0..8) {
                val slotX = hx + SLOT_PAD + i * (SLOT + SLOT_GAP)
                val slotY = hotbarY + SLOT_PAD
                val selected = i == selectedSlot
                val svx = (slotX - t.originX) / s
                val svy = (slotY - t.originY) / s
                canvas.roundRect(svx, svy, SLOT / s, SLOT / s, SLOT_RADIUS / s, if (selected) SELECTED_FILL else SLOT_FILL)
                if (selected) {
                    canvas.outline(svx, svy, SLOT / s, SLOT / s, SLOT_RADIUS / s, SELECTED_BORDER, 1.2f / s)
                }
            }

            if (!creative) {
                drawBarPanel(canvas, t, hx, statusY, PILL_W, PILL_H, PILL_RADIUS, leftBlur, player.health / max(1f, player.maxHealth), if (player.health <= player.maxHealth * 0.25f) HEALTH_LOW else HEALTH_COLOR)
                drawBarPanel(canvas, t, hx + PILL_W + PILL_GAP, statusY, PILL_W, PILL_H, PILL_RADIUS, rightBlur, player.foodStats.foodLevel / 20f, FOOD_COLOR)
                if (showArmor) {
                    drawBarPanel(canvas, t, hx, armorY, PILL_W, ARMOR_H, ARMOR_RADIUS, armorBlur, armor / 20f, ARMOR_COLOR)
                }

                val xpX = hx + 2f
                val xpW = W - 4f
                val xvx = (xpX - t.originX) / s
                val xvy = (xpY - t.originY) / s
                val xvw = xpW / s
                val xvh = XP_H / s
                canvas.roundRect(xvx, xvy, xvw, xvh, XP_H / 2f / s, XP_TRACK)
                canvas.outline(xvx, xvy, xvw, xvh, XP_H / 2f / s, XP_BORDER, 1f / s)
                val frac = player.experience.coerceIn(0f, 1f)
                if (frac > 0f) {
                    canvas.roundRect(xvx, xvy, max(0.01f, xvw * frac), xvh, XP_H / 2f / s, XP_FILL)
                }

                val cvx = (chipX - t.originX) / s
                val cvy = (chipY - t.originY) / s
                canvas.roundRect(cvx, cvy, chipW / s, CHIP_H / s, 6f / s, CHIP_BG)
                canvas.outline(cvx, cvy, chipW / s, CHIP_H / s, 6f / s, CHIP_BORDER, 1f / s)
            }
            canvas.flush()
        } finally {
            canvas.end()
        }
    }

    /** Hotbar items keep vanilla `RenderItem` model rendering (lighting, 3D item models, enchant glint). */
    private fun drawItemIcons(player: EntityPlayerSP, hx: Float, hotbarY: Float) {
        val oldZ = mc.renderItem.zLevel
        GlStateManager.pushMatrix()
        try {
            RenderHelper.enableGUIStandardItemLighting()
            GlStateManager.enableRescaleNormal()
            GlStateManager.enableBlend()
            GlStateManager.color(1f, 1f, 1f, 1f)
            for (i in 0..8) {
                val stack = player.inventory.mainInventory.getOrNull(i)
                if (stack?.item == null) continue
                val ix = (hx + SLOT_PAD + i * (SLOT + SLOT_GAP) + 2f).toInt()
                val iy = (hotbarY + SLOT_PAD + 2f).toInt()
                mc.renderItem.renderItemAndEffectIntoGUI(stack, ix, iy)
            }
        } finally {
            mc.renderItem.zLevel = oldZ
            GlStateManager.color(1f, 1f, 1f, 1f)
            GlStateManager.disableRescaleNormal()
            RenderHelper.disableStandardItemLighting()
            GlStateManager.enableAlpha()
            GlStateManager.enableBlend()
            GlStateManager.popMatrix()
        }
    }

    private fun drawPanel(
        canvas: Canvas2D, t: VirtualCanvas.Transform, x: Float, y: Float, w: Float, h: Float, radius: Float, blurred: Boolean
    ) {
        val vx = (x - t.originX) / t.scale
        val vy = (y - t.originY) / t.scale
        val vw = w / t.scale
        val vh = h / t.scale
        if (!blurred) {
            canvas.roundRect(vx, vy, vw, vh, radius / t.scale, BG_SOLID)
        }
        canvas.outline(vx, vy, vw, vh, radius / t.scale, BORDER, 1f / t.scale)
    }

    private fun drawBarPanel(
        canvas: Canvas2D, t: VirtualCanvas.Transform, x: Float, y: Float, w: Float, h: Float, radius: Float,
        blurred: Boolean, fraction: Float, color: Int
    ) {
        val s = t.scale
        drawPanel(canvas, t, x, y, w, h, radius, blurred)

        val f = fraction.coerceIn(0f, 1f)
        if (f <= 0f) return
        val innerH = h - 4f
        val innerW = (w - 4f) * f
        canvas.roundRect(
            (x + 2f - t.originX) / s,
            (y + 2f - t.originY) / s,
            max(0.01f, innerW / s),
            innerH / s,
            innerH / 2f / s,
            color
        )
    }

    private fun drawDurabilityOverlays(sr: ScaledResolution, player: EntityPlayerSP, hx: Float, hotbarY: Float) {
        val t = VirtualCanvas.transform(sr)
        val s = t.scale
        if (s <= 0f) return
        canvas.begin(sr)
        try {
            for (i in 0..8) {
                val stack = player.inventory.mainInventory.getOrNull(i) ?: continue
                if (stack.item == null) continue
                val slotX = hx + SLOT_PAD + i * (SLOT + SLOT_GAP)
                val slotY = hotbarY + SLOT_PAD
                drawDurability(canvas, t, slotX, slotY, stack)
            }
            canvas.flush()
        } finally {
            canvas.end()
        }
    }

    private fun drawDurability(canvas: Canvas2D, t: VirtualCanvas.Transform, slotLogicalX: Float, slotLogicalY: Float, stack: ItemStack) {
        val maxDamage = stack.maxDamage
        if (maxDamage <= 0 || stack.itemDamage <= 0) return
        val s = t.scale
        val remain = (1f - stack.itemDamage.toFloat() / maxDamage).coerceIn(0f, 1f)
        val barX = (slotLogicalX + 3f - t.originX) / s
        val barW = 14f / s
        val barH = 2f / s
        val barY = (slotLogicalY + (SLOT - 4.5f) - t.originY) / s
        canvas.roundRect(barX, barY, barW, barH, barH / 2f, DURABILITY_TRACK)
        val color = when {
            remain > 0.5f -> DURABILITY_GOOD
            remain > 0.25f -> DURABILITY_WARN
            else -> DURABILITY_LOW
        }
        canvas.roundRect(barX, barY, max(0.01f, barW * remain), barH, barH / 2f, color)
    }

    private fun drawTexts(
        sr: ScaledResolution,
        screenW: Float,
        creative: Boolean,
        hx: Float,
        hotbarY: Float,
        statusY: Float,
        armorY: Float,
        armor: Int,
        showArmor: Boolean,
        chipX: Float,
        chipY: Float,
        chipW: Float,
        levelText: String,
        labelY: Float,
        highlightStack: ItemStack?,
        highlightAlpha: Float
    ) {
        val player = MinecraftWrapper.player ?: return
        val space = HudSpace(sr)
        val countPx = 11f
        val valuePx = 9f
        val levelPx = 10f
        val titlePx = 15f
        val countH = space.textHeight(countPx)
        val valueH = space.textHeight(valuePx)
        val levelH = space.textHeight(levelPx)

        canvas.begin(sr)
        try {
            for (i in 0..8) {
                val stack = player.inventory.mainInventory.getOrNull(i) ?: continue
                if (stack.stackSize <= 1) continue
                val text = stack.stackSize.toString()
                val slotX = hx + SLOT_PAD + i * (SLOT + SLOT_GAP)
                val slotY = hotbarY + SLOT_PAD
                val tx = slotX + SLOT - 2f - space.textWidth(text, countPx)
                val ty = slotY + SLOT - countH - 1f
                space.drawText(canvas, text, tx, ty, countPx, SLOT_COUNT_COLOR, shadow = true)
            }

            if (!creative) {
                val hpText = ceil(player.health).toInt().coerceAtLeast(0).toString()
                val hpX = hx + PILL_W - 5f - space.textWidth(hpText, valuePx)
                val valueY = statusY + (PILL_H - valueH) / 2f + 0.5f
                space.drawText(canvas, hpText, hpX, valueY, valuePx, TEXT_COLOR, shadow = true)

                val foodText = player.foodStats.foodLevel.toString()
                val foodX = hx + PILL_W + PILL_GAP + PILL_W - 5f - space.textWidth(foodText, valuePx)
                space.drawText(canvas, foodText, foodX, valueY, valuePx, TEXT_COLOR, shadow = true)

                if (showArmor) {
                    val armorText = armor.toString()
                    val armorX = hx + PILL_W - 5f - space.textWidth(armorText, valuePx)
                    val armorTextY = armorY + (ARMOR_H - valueH) / 2f + 0.5f
                    space.drawText(canvas, armorText, armorX, armorTextY, valuePx, TEXT_COLOR, shadow = true)
                }

                val lx = chipX + (chipW - space.textWidth(levelText, levelPx)) / 2f
                val ly = chipY + (CHIP_H - levelH) / 2f + 0.5f
                space.drawText(canvas, levelText, lx, ly, levelPx, TEXT_COLOR)
            }

            if (highlightStack != null && highlightAlpha > 0f) {
                val text = highlightStack.displayName
                val tx = (screenW - space.textWidth(text, titlePx)) / 2f
                val alpha = (highlightAlpha.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
                space.drawText(canvas, text, tx, labelY, titlePx, (alpha shl 24) or 0xECECF1, shadow = true)
            }
            canvas.flush()
        } finally {
            canvas.end()
        }
    }
}
