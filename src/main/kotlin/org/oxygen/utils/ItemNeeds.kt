package org.oxygen.utils

import org.oxygen.Oxygen
import org.oxygen.module.modules.combat.AutoPot
import org.oxygen.module.modules.combat.AutoSword
import org.oxygen.module.modules.player.AutoArmor
import org.oxygen.module.modules.player.AutoTool
import org.oxygen.module.modules.player.InvManager
import net.minecraft.client.Minecraft
import net.minecraft.item.Item
import net.minecraft.item.ItemArmor
import net.minecraft.item.ItemAxe
import net.minecraft.item.ItemPickaxe
import net.minecraft.item.ItemPotion
import net.minecraft.item.ItemSpade
import net.minecraft.item.ItemStack
import net.minecraft.item.ItemSword
import net.minecraft.item.ItemTool

object ItemNeeds {

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    fun hasActiveConsumer(): Boolean {
        val mm = Oxygen.moduleManager
        return mm.getModule(AutoSword::class.java)?.toggle == true ||
                mm.getModule(AutoArmor::class.java)?.toggle == true ||
                mm.getModule(InvManager::class.java)?.toggle == true ||
                mm.getModule(AutoTool::class.java)?.toggle == true ||
                mm.getModule(AutoPot::class.java)?.toggle == true
    }

    fun isNeeded(stack: ItemStack): Boolean {
        val player = MinecraftWrapper.player ?: return false
        val mm = Oxygen.moduleManager
        val item = stack.item

        val autoSword = mm.getModule(AutoSword::class.java)
        if (item is ItemSword && autoSword?.toggle == true) {
            val asword = autoSword as AutoSword
            var bestScore = -1.0
            var bestHealthy = false
            var bestDurability = -1f
            var hasBest = false
            for (i in 0..35) {
                val inv = player.inventory.mainInventory[i] ?: continue
                if (inv.item !is ItemSword) continue
                val score = asword.getScoreForSword(inv)
                val durability = InvUtils.getDurabilityRatio(inv)
                val healthy = durability >= DURABILITY_FLOOR
                if (!hasBest || beats(score, healthy, durability, bestScore, bestHealthy, bestDurability)) {
                    hasBest = true
                    bestScore = score
                    bestHealthy = healthy
                    bestDurability = durability
                }
            }
            val score = asword.getScoreForSword(stack)
            val durability = InvUtils.getDurabilityRatio(stack)
            if (!hasBest || beats(score, durability >= DURABILITY_FLOOR, durability, bestScore, bestHealthy, bestDurability)) {
                return true
            }
        }

        val autoArmor = mm.getModule(AutoArmor::class.java)
        if (item is ItemArmor && autoArmor?.toggle == true) {
            val worn = player.inventory.armorItemInSlot(3 - item.armorType)
            var best = InvUtils.getArmorScore(worn)
            for (i in 0..35) {
                val inv = player.inventory.mainInventory[i] ?: continue
                val armor = inv.item as? ItemArmor ?: continue
                if (armor.armorType != item.armorType) continue
                best = maxOf(best, InvUtils.getArmorScore(inv))
            }
            if (InvUtils.getArmorScore(stack) > best) return true
        }

        val autoTool = mm.getModule(AutoTool::class.java)
        if (item is ItemTool && autoTool?.toggle == true) {
            var bestEffect = -1f
            var bestHealthy = false
            var bestDurability = -1f
            var hasBest = false
            for (i in 0..35) {
                val inv = player.inventory.mainInventory[i] ?: continue
                if (!sameToolType(inv.item, item)) continue
                val effect = InvUtils.getToolEffect(inv)
                val durability = InvUtils.getDurabilityRatio(inv)
                val healthy = durability >= DURABILITY_FLOOR
                if (!hasBest || beats(effect.toDouble(), healthy, durability, bestEffect.toDouble(), bestHealthy, bestDurability)) {
                    hasBest = true
                    bestEffect = effect
                    bestHealthy = healthy
                    bestDurability = durability
                }
            }
            val effect = InvUtils.getToolEffect(stack)
            val durability = InvUtils.getDurabilityRatio(stack)
            if (!hasBest || beats(effect.toDouble(), durability >= DURABILITY_FLOOR, durability,
                    bestEffect.toDouble(), bestHealthy, bestDurability)) {
                return true
            }
        }

        val autoPot = mm.getModule(AutoPot::class.java)
        if (item is ItemPotion && autoPot?.toggle == true) {
            if ((autoPot as AutoPot).isNeededPotion(stack)) return true
        }

        val invManager = mm.getModule(InvManager::class.java)
        if (invManager?.toggle == true) {
            if ((invManager as InvManager).wants(stack)) return true
        }

        return false
    }

    private const val DURABILITY_FLOOR = 0.1f

    private fun beats(
        score: Double, healthy: Boolean, durability: Float,
        otherScore: Double, otherHealthy: Boolean, otherDurability: Float
    ): Boolean {
        if (score != otherScore) return score > otherScore
        if (healthy != otherHealthy) return healthy
        return durability > otherDurability
    }

    private fun sameToolType(a: Item?, b: Item?): Boolean = when (a) {
        is ItemPickaxe -> b is ItemPickaxe
        is ItemAxe -> b is ItemAxe
        is ItemSpade -> b is ItemSpade
        else -> false
    }
}
