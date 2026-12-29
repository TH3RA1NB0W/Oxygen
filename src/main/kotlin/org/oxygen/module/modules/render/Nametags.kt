package org.oxygen.module.modules.render

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.enchantment.Enchantment
import net.minecraft.enchantment.EnchantmentHelper
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.EnumRarity
import net.minecraft.item.ItemArmor
import net.minecraft.item.ItemBow
import net.minecraft.item.ItemStack
import org.oxygen.Oxygen
import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.Render2DEvent
import org.oxygen.event.events.Render3DEvent
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render2d.IconBridge
import org.oxygen.graphics.render3d.WorldToScreen
import org.oxygen.graphics.text.TextBridge
import org.oxygen.gui.hud.elements.withAlpha
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.modules.combat.AntiBot
import org.oxygen.module.modules.player.Teams
import org.oxygen.utils.EntityUtils
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.utils.render.ColorUtils
import java.awt.Color
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Entity nametag overlay (custom tags above living entities).
 *
 * `updatePositions` runs during `Render3DEvent` and projects each entity's tag anchor with the cached
 * [WorldToScreen] camera snapshot (ScaledResolution logical coordinates). `renderNew` runs during
 * `Render2DEvent`: optional [BlurEngine] glass panels stay in logical coordinates, while tag frames,
 * shadowed labels, health bars, armor icons ([IconBridge]), durability bars and enchantment lines are
 * recorded on a reusable [Canvas2D] and mapped into the 1920x1080 virtual canvas.
 */
@ModuleInfo(name = "NameTags", category = Category.Render)
class Nametags : Module() {

    private val entityPositions = HashMap<EntityLivingBase, DoubleArray>()
    private val canvas = Canvas2D()

    private val armor by booleanSetting("Armor", true)
    private val blur by booleanSetting("Blur", true)

    private class Tag(
        val ent: EntityLivingBase,
        val xV: Float,
        val yV: Float,
        val logicalX: Float,
        val logicalY: Float,
        val logicalWidth: Float,
        val label: String,
        val widthV: Float
    )

    @EventTarget
    private fun onRender2D(event: Render2DEvent) {
        renderNew(event.sr)
    }

    @EventTarget
    private fun onRender3D(event: Render3DEvent) {
        try {
            updatePositions()
        } catch (_: Exception) {
        }
    }

    private fun renderNew(sr: ScaledResolution) {
        val t = VirtualCanvas.transform(sr)
        val u = 1f / t.scale // virtual units per logical pixel
        val labelBase = max(1, (LABEL_FONT * 0.5f * u).roundToInt())
        val smallBase = max(1, (SMALL_FONT * 0.5f * u).roundToInt())

        val antiBot = Oxygen.moduleManager.getModule(AntiBot::class.java) as? AntiBot
        val teams = Oxygen.moduleManager.getModule(Teams::class.java) as? Teams
        val useBlur = blur && BlurEngine.isAvailable()

        val tags = ArrayList<Tag>(entityPositions.size)
        for ((ent, positions) in entityPositions) {
            if (!EntityUtils.isSelected(ent, false)) continue
            if (positions[3] < 0.0 || positions[3] >= 1.0) continue

            val prefix = (if (antiBot?.isBot(ent) == true) "${SECTION}9[BOT]" else "") +
                    (if (teams?.isOnSameTeam(ent) == true) "${SECTION}b[TEAM]" else "") + SECTION + "f"
            val name = ent.name.replace(COLOR_CODE_REGEX, "")
            val label = prefix + name
            val widthV = TextBridge.measureWidth(label, labelBase, 0f, t.scale) + 14f * u
            val logicalX = positions[0].toFloat()
            val logicalY = positions[1].toFloat()
            tags.add(
                Tag(
                    ent,
                    (logicalX - t.originX) / t.scale,
                    (logicalY - t.originY) / t.scale,
                    logicalX,
                    logicalY,
                    widthV * t.scale,
                    label,
                    widthV
                )
            )
        }
        if (tags.isEmpty()) return

        if (useBlur) {
            for (tag in tags) {
                BlurEngine.panel(
                    tag.logicalX - tag.logicalWidth / 2f,
                    tag.logicalY - TAG_OFFSET - TAG_HEIGHT,
                    tag.logicalWidth,
                    TAG_HEIGHT
                ).tint(withAlpha(Color(0x25, 0x22, 0x29), 0.62f)).draw()
            }
        }

        canvas.begin(sr)
        try {
            for (tag in tags) {
                val originY = tag.yV - TAG_OFFSET * u
                val left = tag.xV - tag.widthV / 2f
                val top = originY - TAG_HEIGHT * u
                val width = tag.widthV
                val height = TAG_HEIGHT * u
                val ent = tag.ent

                if (!useBlur) {
                    canvas.rect(left, top, width, height, ColorUtils.getColor(0, TAG_BG_ALPHA))
                }
                canvas.text(left + 7.5f * u, top + height * 0.5f, tag.label, labelBase, ColorUtils.WHITE.color, shadow = true)

                // health bar along the bottom edge of the tag
                val nowHealth = ceil((ent.health + ent.absorptionAmount).toDouble()).toFloat()
                val maxHealth = ent.maxHealth + ent.absorptionAmount
                val healthP = if (maxHealth <= 0f) 0f else (nowHealth / maxHealth).coerceIn(0f, 1f)
                val barColor = nameHealthColor(ent)
                val barH = 2f * u
                canvas.rect(left, originY - barH, width * healthP, barH, alphaInt(barColor, 0.8f))

                if (armor) {
                    drawArmor(canvas, tag, ent, u, smallBase)
                }
            }
            canvas.flush()
        } finally {
            canvas.end()
        }
    }

    private fun drawArmor(canvas: Canvas2D, tag: Tag, ent: EntityLivingBase, u: Float, smallBase: Int) {
        val items = ArrayList<ItemStack>(5)
        for (slot in 0..4) {
            val stack = ent.getEquipmentInSlot(slot)
            if (stack != null) items.add(stack)
        }
        if (items.isEmpty()) return

        val iconSize = 16f * u
        val gap = 2f * u
        val total = items.size * iconSize + (items.size - 1) * gap
        var x = tag.xV - total / 2f
        val originY = tag.yV - TAG_OFFSET * u
        val iconY = originY - 32f * u
        var lineY = iconY - 4f * u
        val lineStep = 10f * u

        for (stack in items) {
            IconBridge.drawItem(canvas, stack, x, iconY, iconSize, iconSize)
            val maxDamage = stack.maxDamage
            if (maxDamage > 0) {
                val pct = (1f - stack.itemDamage.toFloat() / maxDamage.toFloat()).coerceIn(0f, 1f)
                val barY = iconY + iconSize + u
                val barH = 2f * u
                canvas.rect(x, barY, iconSize, barH, 0xCC000000.toInt())
                val hue = when {
                    pct > 0.66f -> 0xFF3CD23C.toInt()
                    pct > 0.33f -> 0xFFFFD23C.toInt()
                    else -> 0xFFFF4A4A.toInt()
                }
                canvas.rect(x, barY, iconSize * pct, barH, hue)
            }
            for (line in enchantLines(stack)) {
                canvas.text(x + iconSize / 2f, lineY, line, smallBase, ColorUtils.WHITE.color, centered = true, shadow = true)
                lineY -= lineStep
            }
            x += iconSize + gap
        }
    }

    private fun alphaInt(color: Int, alpha: Float): Int =
        (color and 0xFFFFFF) or ((alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24)

    private fun nameHealthColor(ent: EntityLivingBase): Int {
        var color = ColorUtils.WHITE.color
        var text = ent.displayName.formattedText
        text = text.replace(if (text.contains("[") && text.contains("]")) "${SECTION}7" else "", "")
        for (i in text.indices) {
            if (text[i] == SECTION_CHAR && i + 1 < text.length) {
                val oneMore = Character.toLowerCase(text[i + 1])
                val code = "0123456789abcdefklmnorg".indexOf(oneMore)
                if (code in 0 until 16) {
                    color = chatColorCode(code)
                }
            }
        }
        return color
    }

    /** Same 0..15 sRGB table as `FontRenderer.colorCode`, kept local so rendering never touches the vanilla font. */
    private fun chatColorCode(code: Int): Int {
        var r = (code shr 2 and 1) * 170
        var g = (code shr 1 and 1) * 170
        var b = (code and 1) * 170
        if (code == 6) r += 85
        if (mc.gameSettings.anaglyph) {
            val nr = (r * 30 + g * 59 + b * 11) / 100
            val ng = (r * 30 + g * 70) / 100
            val nb = (r * 30 + b * 70) / 100
            r = nr
            g = ng
            b = nb
        }
        return ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }

    private fun enchantLines(stack: ItemStack): List<String> {
        val lines = ArrayList<String>(3)
        val sLevel = EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, stack)
        val fLevel = EnchantmentHelper.getEnchantmentLevel(Enchantment.fireAspect.effectId, stack)
        val kLevel = EnchantmentHelper.getEnchantmentLevel(Enchantment.knockback.effectId, stack)
        if (sLevel > 0) lines.add("Sh" + getColor(sLevel) + sLevel)
        if (fLevel > 0) lines.add("Fir" + getColor(fLevel) + fLevel)
        if (kLevel > 0) lines.add("Kb" + getColor(kLevel) + kLevel)
        if (kLevel <= 0) {
            val item = stack.item
            if (item is ItemArmor) {
                val pLevel = EnchantmentHelper.getEnchantmentLevel(Enchantment.protection.effectId, stack)
                val tLevel = EnchantmentHelper.getEnchantmentLevel(Enchantment.thorns.effectId, stack)
                val uLevel = EnchantmentHelper.getEnchantmentLevel(Enchantment.unbreaking.effectId, stack)
                if (pLevel > 0) lines.add("P" + getColor(pLevel) + pLevel)
                if (tLevel > 0) lines.add("Th" + getColor(tLevel) + tLevel)
                if (uLevel > 0) lines.add("Unb" + getColor(uLevel) + uLevel)
            } else if (item is ItemBow) {
                val powLevel = EnchantmentHelper.getEnchantmentLevel(Enchantment.power.effectId, stack)
                val punLevel = EnchantmentHelper.getEnchantmentLevel(Enchantment.punch.effectId, stack)
                val fireLevel = EnchantmentHelper.getEnchantmentLevel(Enchantment.flame.effectId, stack)
                if (powLevel > 0) lines.add("Pow" + getColor(powLevel) + powLevel)
                if (punLevel > 0) lines.add("Pun" + getColor(punLevel) + punLevel)
                if (fireLevel > 0) lines.add("Fir" + getColor(fireLevel) + fireLevel)
            } else if (stack.rarity == EnumRarity.EPIC) {
                lines.add("${SECTION}6${SECTION}lGod")
            }
        }
        return lines
    }

    private fun getColor(level: Int): String = when {
        level == 2 -> "${SECTION}a"
        level == 3 -> "${SECTION}3"
        level == 4 -> "${SECTION}4"
        level >= 5 -> "${SECTION}6"
        else -> "${SECTION}f"
    }

    private fun updatePositions() {
        entityPositions.clear()
        if (!WorldToScreen.valid) return
        val pTicks = mc.timer.renderPartialTicks
        val out = FloatArray(3)
        val head = FloatArray(3)
        val feet = FloatArray(3)
        for (ent in mc.theWorld.loadedEntityList) {
            if (ent !is EntityLivingBase) continue
            if (!EntityUtils.isSelected(ent, false)) continue
            val wx = ent.lastTickPosX + (ent.posX - ent.lastTickPosX) * pTicks
            val wy = ent.lastTickPosY + (ent.posY - ent.lastTickPosY) * pTicks + ent.height + 0.2
            val wz = ent.lastTickPosZ + (ent.posZ - ent.lastTickPosZ) * pTicks

            if (!WorldToScreen.projectWorldInto(wx, wy, wz, out)) continue
            if (out[2] < 0f || out[2] >= 1f) continue
            if (!WorldToScreen.projectWorldInto(wx, wy + 1.0, wz, head)) continue
            if (!WorldToScreen.projectWorldInto(wx, wy, wz, feet)) continue
            entityPositions[ent] = doubleArrayOf(
                out[0].toDouble(),
                out[1].toDouble(),
                kotlin.math.abs(head[1] - feet[1]).toDouble(),
                out[2].toDouble()
            )
        }
    }

    // ---- gate hooks ----

    internal fun updatePositionsForTest() = updatePositions()

    internal fun renderForTest(sr: ScaledResolution) = renderNew(sr)

    internal fun canvasStats(): org.oxygen.graphics.render2d.Render2DStats = canvas.renderer.stats

    internal fun positionsCountForTest(): Int = entityPositions.size

    companion object {
        private const val SECTION = "\u00a7"
        private const val SECTION_CHAR = '\u00a7'
        private val COLOR_CODE_REGEX = Regex("$SECTION.")

        private const val TAG_OFFSET = 2.5f
        private const val TAG_HEIGHT = 14f
        private const val TAG_BG_ALPHA = 150
        private const val LABEL_FONT = 16f
        private const val SMALL_FONT = 10f
    }
}
