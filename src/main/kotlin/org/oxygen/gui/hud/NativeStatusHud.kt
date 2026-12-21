package org.oxygen.gui.hud

import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.item.ItemStack
import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import org.lwjgl.opengl.GL11
import org.oxygen.Oxygen
import org.oxygen.gui.clickgui.flat.FlatUi
import org.oxygen.module.modules.client.HUD
import org.oxygen.utils.MinecraftWrapper
import org.oxygen.utils.render.BlurEngine
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

object NativeStatusHud {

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

    private val flatUi = FlatUi()

    private val mc: Minecraft
        get() = Minecraft.getMinecraft()

    private var lastSelectedSlot = -1
    private var lastSelectedStack: ItemStack? = null
    private var highlightUntilMs = 0L
    private const val HIGHLIGHT_MS = 1800L
    private const val HIGHLIGHT_FADE_MS = 400L

    @JvmStatic
    fun shouldReplaceHotbar(): Boolean {
        val mc = Minecraft.getMinecraft()
        val hud = Oxygen.moduleManager.getModule("HUD") as? HUD ?: return false
        if (!hud.toggle || !hud.statusHud) return false
        if (mc.thePlayer == null) return false
        if (mc.playerController == null) return false
        if (mc.gameSettings.showDebugInfo || HudManager.editorOpen) return false
        return true
    }

    @SubscribeEvent
    fun onOverlayPre(event: RenderGameOverlayEvent.Pre) {
        val mc = Minecraft.getMinecraft()
        val hud = Oxygen.moduleManager.getModule("HUD") as? HUD ?: return
        if (!hud.toggle || !hud.statusHud) return
        val player = mc.thePlayer ?: return
        if (mc.playerController == null) return
        if (mc.gameSettings.showDebugInfo || HudManager.editorOpen) return

        // Spectator: Forge bypasses GuiIngame.renderTooltip (switches to GuiSpectator), so our
        // RenderGuiEvent hook never fires; dispatch it here at the HOTBAR pre point.
        if (player.isSpectator && event.type == RenderGameOverlayEvent.ElementType.HOTBAR) {
            org.oxygen.event.events.Render2DEvent(event.resolution, event.partialTicks).call()
            org.oxygen.event.events.RenderGuiEvent(event.resolution).call()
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

    fun render(sr: ScaledResolution, hud: HUD) {
        if (!hud.statusHud || HudManager.editorOpen) return
        val player = MinecraftWrapper.player ?: return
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

        val xpFont = Oxygen.fontmanager.font(10)
        val levelText = player.experienceLevel.toString()
        val chipW = max(20f, xpFont.getStringWidth(levelText) + 10f)
        val chipX = (hx + (W - chipW) / 2f).roundToInt().toFloat()

        val useBlur = hud.blur && BlurEngine.isAvailable()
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
        drawShapes(
            sr, selectedSlot, creative,
            hx, hotbarY, xpY, statusY, armorY, armor, showArmor, chipX, chipY, chipW,
            hotbarBlur, leftBlur, rightBlur, armorBlur
        )
        drawItemIcons(player, hx, hotbarY)
        drawDurabilityOverlays(sr, player, hx, hotbarY)
        drawTexts(
            screenW, creative,
            hx, hotbarY, statusY, armorY, armor, showArmor, chipX, chipY, chipW, levelText,
            labelTop - 18f,
            selectedStack.takeIf { highlightAlpha > 0f && it != null }, highlightAlpha
        )
    }

    private fun sameItem(a: ItemStack?, b: ItemStack?): Boolean {
        if (a == null || b == null) return a == b
        return a.item === b.item && a.itemDamage == b.itemDamage && a.stackSize == b.stackSize
    }

    private fun drawBlur(x: Float, y: Float, w: Float, h: Float, radius: Float): Boolean = try {
        BlurEngine.panel(x, y, w, h)
            .round(radius)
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
        val ui = flatUi
        ui.update(sr)
        val s = ui.scale
        if (s <= 0f) return
        val hadDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)

        GlStateManager.pushMatrix()
        GlStateManager.translate(ui.originX, ui.originY, 0f)
        GlStateManager.scale(s, s, 1f)
        GlStateManager.disableDepth()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        try {
            drawPanel(ui, s, hx, hotbarY, W, HOTBAR_H, HOTBAR_RADIUS, hotbarBlur)

            for (i in 0..8) {
                val slotX = hx + SLOT_PAD + i * (SLOT + SLOT_GAP)
                val slotY = hotbarY + SLOT_PAD
                val vx = ui.toVirtualX(slotX)
                val vy = ui.toVirtualY(slotY)
                val vw = SLOT / s
                val vh = SLOT / s
                val selected = i == selectedSlot

                ui.drawRoundedRect(vx, vy, vw, vh, SLOT_RADIUS / s, if (selected) SELECTED_FILL else SLOT_FILL)
                if (selected) {
                    ui.drawRoundedOutline(vx, vy, vw, vh, SLOT_RADIUS / s, SELECTED_BORDER, 1.2f / s)
                }
            }

            if (!creative) {
                drawBarPanel(ui, s, hx, statusY, PILL_W, PILL_H, PILL_RADIUS, leftBlur, player.health / max(1f, player.maxHealth), if (player.health <= player.maxHealth * 0.25f) HEALTH_LOW else HEALTH_COLOR)
                drawBarPanel(ui, s, hx + PILL_W + PILL_GAP, statusY, PILL_W, PILL_H, PILL_RADIUS, rightBlur, player.foodStats.foodLevel / 20f, FOOD_COLOR)
                if (showArmor) {
                    drawBarPanel(ui, s, hx, armorY, PILL_W, ARMOR_H, ARMOR_RADIUS, armorBlur, armor / 20f, ARMOR_COLOR)
                }

                val xpX = hx + 2f
                val xpW = W - 4f
                val xvx = ui.toVirtualX(xpX)
                val xvy = ui.toVirtualY(xpY)
                val xvw = xpW / s
                val xvh = XP_H / s
                ui.drawRoundedRect(xvx, xvy, xvw, xvh, XP_H / 2f / s, XP_TRACK)
                ui.drawRoundedOutline(xvx, xvy, xvw, xvh, XP_H / 2f / s, XP_BORDER, 1f / s)
                val frac = player.experience.coerceIn(0f, 1f)
                if (frac > 0f) {
                    ui.drawRoundedRect(xvx, xvy, max(0.01f, xvw * frac), xvh, XP_H / 2f / s, XP_FILL)
                }

                val cvx = ui.toVirtualX(chipX)
                val cvy = ui.toVirtualY(chipY)
                ui.drawRoundedRect(cvx, cvy, chipW / s, CHIP_H / s, 6f / s, CHIP_BG)
                ui.drawRoundedOutline(cvx, cvy, chipW / s, CHIP_H / s, 6f / s, CHIP_BORDER, 1f / s)
            }
        } finally {
            ui.clearScissor()
            GlStateManager.color(1f, 1f, 1f, 1f)
            if (hadDepth) GlStateManager.enableDepth() else GlStateManager.disableDepth()
            GlStateManager.popMatrix()
        }
    }

    private fun drawPanel(
        ui: FlatUi, s: Float, x: Float, y: Float, w: Float, h: Float, radius: Float, blurred: Boolean
    ) {
        val vx = ui.toVirtualX(x)
        val vy = ui.toVirtualY(y)
        val vw = w / s
        val vh = h / s
        if (!blurred) {
            ui.drawRoundedRect(vx, vy, vw, vh, radius / s, BG_SOLID)
        }
        ui.drawRoundedOutline(vx, vy, vw, vh, radius / s, BORDER, 1f / s)
    }

    private fun drawBarPanel(
        ui: FlatUi, s: Float, x: Float, y: Float, w: Float, h: Float, radius: Float,
        blurred: Boolean, fraction: Float, color: Int
    ) {
        val vx = ui.toVirtualX(x)
        val vy = ui.toVirtualY(y)
        val vw = w / s
        val vh = h / s
        if (!blurred) {
            ui.drawRoundedRect(vx, vy, vw, vh, radius / s, BG_SOLID)
        }
        ui.drawRoundedOutline(vx, vy, vw, vh, radius / s, BORDER, 1f / s)

        val f = fraction.coerceIn(0f, 1f)
        if (f <= 0f) return
        val innerH = h - 4f
        val innerW = (w - 4f) * f
        ui.drawRoundedRect(
            vx + 2f / s,
            vy + 2f / s,
            max(0.01f, innerW / s),
            innerH / s,
            innerH / 2f / s,
            color
        )
    }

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
                if (stack == null || stack.item == null) continue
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

    private fun drawDurabilityOverlays(sr: ScaledResolution, player: EntityPlayerSP, hx: Float, hotbarY: Float) {
        val ui = flatUi
        ui.update(sr)
        val s = ui.scale
        if (s <= 0f) return
        val hadDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
        GlStateManager.pushMatrix()
        GlStateManager.translate(ui.originX, ui.originY, 0f)
        GlStateManager.scale(s, s, 1f)
        GlStateManager.disableDepth()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        try {
            for (i in 0..8) {
                val stack = player.inventory.mainInventory.getOrNull(i) ?: continue
                if (stack.item == null) continue
                val slotX = hx + SLOT_PAD + i * (SLOT + SLOT_GAP)
                val slotY = hotbarY + SLOT_PAD
                drawDurability(ui, s, ui.toVirtualX(slotX), ui.toVirtualY(slotY), stack)
            }
        } finally {
            GlStateManager.color(1f, 1f, 1f, 1f)
            if (hadDepth) GlStateManager.enableDepth() else GlStateManager.disableDepth()
            GlStateManager.popMatrix()
        }
    }

    private fun drawDurability(ui: FlatUi, s: Float, slotVx: Float, slotVy: Float, stack: ItemStack) {
        val maxDamage = stack.maxDamage
        if (maxDamage <= 0 || stack.itemDamage <= 0) return
        val remain = (1f - stack.itemDamage.toFloat() / maxDamage).coerceIn(0f, 1f)
        val barX = slotVx + 3f / s
        val barW = 14f / s
        val barH = 2f / s
        val barY = slotVy + (SLOT - 4.5f) / s
        ui.drawRoundedRect(barX, barY, barW, barH, barH / 2f, DURABILITY_TRACK)
        val color = when {
            remain > 0.5f -> DURABILITY_GOOD
            remain > 0.25f -> DURABILITY_WARN
            else -> DURABILITY_LOW
        }
        ui.drawRoundedRect(barX, barY, max(0.01f, barW * remain), barH, barH / 2f, color)
    }

    private fun drawTexts(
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
        val countFont = Oxygen.fontmanager.font(11)
        val valueFont = Oxygen.fontmanager.font(9)
        val levelFont = Oxygen.fontmanager.font(10)
        val titleFont = Oxygen.fontmanager.font(15)
        val hadDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)

        GlStateManager.disableDepth()
        GlStateManager.enableBlend()
        GlStateManager.color(1f, 1f, 1f, 1f)

        for (i in 0..8) {
            val stack = player.inventory.mainInventory.getOrNull(i) ?: continue
            if (stack.stackSize <= 1) continue
            val text = stack.stackSize.toString()
            val slotX = hx + SLOT_PAD + i * (SLOT + SLOT_GAP)
            val slotY = hotbarY + SLOT_PAD
            val tx = slotX + SLOT - 2f - countFont.getStringWidth(text)
            val ty = slotY + SLOT - countFont.getHeight() - 1f
            countFont.drawStringWithShadow(text, tx, ty, SLOT_COUNT_COLOR)
            GlStateManager.color(1f, 1f, 1f, 1f)
        }

        if (!creative) {
            val hpText = ceil(player.health).toInt().coerceAtLeast(0).toString()
            val hpX = hx + PILL_W - 5f - valueFont.getStringWidth(hpText)
            val valueY = statusY + (PILL_H - valueFont.getHeight()) / 2f + 0.5f
            valueFont.drawStringWithShadow(hpText, hpX, valueY, TEXT_COLOR)

            val foodText = player.foodStats.foodLevel.toString()
            val foodX = hx + PILL_W + PILL_GAP + PILL_W - 5f - valueFont.getStringWidth(foodText)
            valueFont.drawStringWithShadow(foodText, foodX, valueY, TEXT_COLOR)
            GlStateManager.color(1f, 1f, 1f, 1f)

            if (showArmor) {
                val armorText = armor.toString()
                val armorX = hx + PILL_W - 5f - valueFont.getStringWidth(armorText)
                val armorTextY = armorY + (ARMOR_H - valueFont.getHeight()) / 2f + 0.5f
                valueFont.drawStringWithShadow(armorText, armorX, armorTextY, TEXT_COLOR)
                GlStateManager.color(1f, 1f, 1f, 1f)
            }

            val lx = chipX + (chipW - levelFont.getStringWidth(levelText)) / 2f
            val ly = chipY + (CHIP_H - levelFont.getHeight()) / 2f + 0.5f
            levelFont.drawString(levelText, lx, ly, TEXT_COLOR)
        }

        if (highlightStack != null && highlightAlpha > 0f) {
            val text = highlightStack.displayName
            val tx = (screenW - titleFont.getStringWidth(text)) / 2f
            val alpha = (highlightAlpha.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
            titleFont.drawStringWithShadow(text, tx, labelY, (alpha shl 24) or 0xECECF1)
        }
        GlStateManager.color(1f, 1f, 1f, 1f)
        if (hadDepth) GlStateManager.enableDepth() else GlStateManager.disableDepth()
    }
}
