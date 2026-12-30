package org.oxygen.module.modules.player

import org.oxygen.utils.MinecraftWrapper

import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.UpdateEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.modules.combat.AutoSword
import org.oxygen.module.setting.settings.ItemType
import org.oxygen.utils.InvUtils
import org.oxygen.utils.InventoryActionLock
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.GuiChat
import net.minecraft.client.gui.inventory.GuiInventory
import net.minecraft.enchantment.Enchantment
import net.minecraft.enchantment.EnchantmentHelper
import net.minecraft.init.Blocks
import net.minecraft.init.Items
import net.minecraft.item.Item
import net.minecraft.item.ItemAppleGold
import net.minecraft.item.ItemArmor
import net.minecraft.item.ItemAxe
import net.minecraft.item.ItemBlock
import net.minecraft.item.ItemBow
import net.minecraft.item.ItemBucketMilk
import net.minecraft.item.ItemFishingRod
import net.minecraft.item.ItemFood
import net.minecraft.item.ItemGlassBottle
import net.minecraft.item.ItemPickaxe
import net.minecraft.item.ItemPotion
import net.minecraft.item.ItemRecord
import net.minecraft.item.ItemSpade
import net.minecraft.item.ItemStack
import net.minecraft.item.ItemSword
import net.minecraft.item.ItemTool
import net.minecraft.network.play.client.C0DPacketCloseWindow
import net.minecraft.network.play.client.C16PacketClientStatus
import net.minecraft.potion.Potion
import java.util.Locale
import java.util.Random

@ModuleInfo(name = "InvManager", category = Category.Player)
class InvManager : Module() {

    companion object {
        @JvmStatic
        var isCleaning = false
            private set

        /** Container slots 0..4 are crafting result/grid and 5..8 are worn armour; only 9..44 are inventory. */
        private const val INVENTORY_START = 9
        private const val INVENTORY_END = 45

        /** Cooldown before the same slot may be clicked again, so an undroppable stack cannot spin. */
        private const val RETRY_TICKS = 4

        /** Below this durability ratio an item loses every tie-break against a healthy duplicate. */
        private const val DURABILITY_FLOOR = 0.1f

        private const val PASS_CLEAN = 0
        private const val PASS_CLICKED = 1
        private const val PASS_BLOCKED = 2
    }

    private val blockBlacklist = itemSetting(
            "BlockBlacklist", ItemType.BLOCK,
            listOf(
                ItemStack(Blocks.tnt), ItemStack(Blocks.chest), ItemStack(Blocks.trapped_chest),
                ItemStack(Blocks.ender_chest), ItemStack(Blocks.furnace), ItemStack(Blocks.crafting_table),
                ItemStack(Blocks.anvil), ItemStack(Blocks.enchanting_table), ItemStack(Blocks.beacon),
                ItemStack(Blocks.noteblock), ItemStack(Blocks.jukebox), ItemStack(Blocks.dispenser),
                ItemStack(Blocks.dropper), ItemStack(Blocks.hopper)
            )
        )

    private val autoDisable by booleanSetting("AutoDisable", true)
    private val inventoryOnly by booleanSetting("InventoryOnly", false)

    private val cleanSpawnEgg by booleanSetting("SpawnEgg", true)
    private val cleanArchery by booleanSetting("Archery", true)
    private val cleanTools by booleanSetting("Tools", true)
    private val cleanFood by booleanSetting("Food", true)
    private val cleanRod by booleanSetting("FishingRod", true)

    private val potCap by numberSetting("PotCap", 1.0, 1.0, 45.0, 1.0)
    private val blockCap by numberSetting("BlockCap", 128.0, 0.0, 1728.0, 8.0)
    private val arrowCap by numberSetting("ArrowCap", 128.0, 0.0, 1728.0, 8.0)

    private val random = Random()
    private var pendingDisable = false

    /** True once a C16 open-inventory packet was sent, so the matching C0D must follow. */
    private var serverOpened = false
    private var lastClickSlot = -1
    private var lastClickTick = 0
    private var lastClickStackSize = 0

    override fun onEnable() {
        isCleaning = false
        pendingDisable = false
        serverOpened = false
        lastClickSlot = -1
        lastClickTick = 0
        lastClickStackSize = 0
    }

    override fun onDisable() {
        // 中途被关掉时也要把模拟背包关掉，否则服务端会一直认为它开着。
        this.player?.let { finishCleaning(it, mc.currentScreen is GuiInventory) }
        isCleaning = false
        serverOpened = false
        pendingDisable = false
        InventoryActionLock.clearOwner(this)
    }

    @EventTarget
    fun onUpdate(event: UpdateEvent) {
        if (pendingDisable) {
            pendingDisable = false
            toggle = false
            return
        }
        val player = this.player ?: return
        if (!inWorld) return

        val inInventory = mc.currentScreen is GuiInventory
        val canEdit = player.capabilities.allowEdit && !player.capabilities.isCreativeMode
        val canClean = canEdit &&
                ((!inventoryOnly && (mc.currentScreen == null || mc.currentScreen is GuiChat)) || inInventory)
        if (player.openContainer !== player.inventoryContainer || !canClean) {
            // 只要开过包就必须收尾，否则服务端会一直认为背包还开着。
            finishCleaning(player, inInventory)
            return
        }

        if (random.nextInt(2) != 0) return

        when (dropGarbage(player, inInventory)) {
            PASS_CLICKED, PASS_BLOCKED -> return
            else -> {
                // 整轮扫完都没有可丢的东西，收尾并按需自动禁用。
                finishCleaning(player, inInventory)
                if (autoDisable) pendingDisable = true
            }
        }
    }

    /**
     * Walks the whole inventory looking for the first droppable stack.
     *
     * Returns [PASS_CLICKED] when a click was scheduled, [PASS_BLOCKED] when something should be
     * dropped but could not be scheduled this tick (retry next tick, keep the window open), and
     * [PASS_CLEAN] when a full pass found nothing.
     */
    private fun dropGarbage(player: EntityPlayerSP, inInventory: Boolean): Int {
        val container = player.inventoryContainer
        var blocked = false
        for (i in INVENTORY_START until INVENTORY_END) {
            val slot = container.getSlot(i)
            if (!slot.hasStack) continue
            val stack = slot.stack
            // 用户真实选中的热键栏槽位永远不丢。静默槽生效时 heldItem 指向服务端槽，不能用它代替真实选中槽。
            if (i == 36 + player.inventory.currentItem) continue
            if (stack === player.heldItem) continue
            val amount = dropCount(stack)
            if (amount <= 0) continue
            // 调度失败就继续扫下一个，而不是直接退出循环。
            if (click(player, i, inInventory)) return PASS_CLICKED
            blocked = true
        }
        return if (blocked) PASS_BLOCKED else PASS_CLEAN
    }

    /**
     * Returns false when the click could not be scheduled this tick.
     *
     * Drops the stack in one click (button 1) instead of trimming item by item; cap-limited stacks
     * are dropped whole so cleaning never stalls on repeated single-item throws.
     */
    private fun click(player: EntityPlayerSP, slot: Int, inInventory: Boolean): Boolean {
        if (!InventoryActionLock.canAct(this)) return false

        // 光标上拿着物品时 mode 4 点击会被服务端忽略，先等玩家放下。
        if (player.inventory.itemStack != null) return false

        // 同一个槽位上次点击没有进展时先跳过，否则会死循环在一个丢不掉的物品上。
        val tick = player.ticksExisted
        val currentSize = player.inventoryContainer.getSlot(slot).stack?.stackSize ?: 0
        if (slot == lastClickSlot) {
            val progressed = currentSize < lastClickStackSize
            if (!progressed && tick - lastClickTick < RETRY_TICKS) return false
        }

        if (!isCleaning) {
            isCleaning = true
            if (!inInventory) {
                player.sendQueue.addToSendQueue(
                    C16PacketClientStatus(C16PacketClientStatus.EnumState.OPEN_INVENTORY_ACHIEVEMENT)
                )
                serverOpened = true
            }
        }

        mc.playerController.windowClick(
            player.inventoryContainer.windowId, slot,
            1, 4, player
        )
        InventoryActionLock.markAction(this)
        lastClickSlot = slot
        lastClickTick = tick
        lastClickStackSize = currentSize
        return true
    }

    /** Closes the simulated inventory if we opened one. Safe to call on every exit path. */
    private fun finishCleaning(player: EntityPlayerSP, inInventory: Boolean) {
        // 只有当前容器仍是玩家背包时才发 C0D；如果中途打开了箱子，C0D(0) 在 1.8.9 服务端不校验
        // windowId，会直接把箱子容器顶掉。
        if (serverOpened && !inInventory && player.openContainer === player.inventoryContainer) {
            player.sendQueue.addToSendQueue(C0DPacketCloseWindow(player.inventoryContainer.windowId))
        }
        serverOpened = false
        isCleaning = false
    }

    fun isNeeded(stack: ItemStack): Boolean = !isBad(stack)

    /**
     * Whether a stack found outside the inventory (e.g. a chest) is worth taking: duplicates must be
     * strictly better than what is already owned, and cap-managed stacks must still fit under the cap.
     */
    fun wants(stack: ItemStack): Boolean {
        val item = stack.item
        if (item is ItemSword) {
            return isBetterOutside(stack, { it is ItemSword }, { AutoSword.swordScore(it) })
        }
        if (item is ItemBow) {
            if (!cleanArchery) return !isBad(stack)
            return isBetterOutside(stack, { it is ItemBow }, { bowScore(it) })
        }
        if (item is ItemTool) {
            if (!cleanTools) return !isBad(stack)
            val match = toolMatcher(item) ?: return !isBad(stack)
            return isBetterOutside(stack, match, { efficiency(it) })
        }
        if (item is ItemArmor) {
            return isArmorUpgradeOutside(stack)
        }
        if (item is ItemFishingRod) {
            if (!cleanRod) return !isBad(stack)
            return isBetterOutside(stack, { it is ItemFishingRod }, { fishingRodScore(it) })
        }
        if (item is ItemPotion) {
            if (potionCount(stack) >= potCap) return false
            return !isBad(stack)
        }
        val name = item.unlocalizedName.lowercase(Locale.ROOT)
        if (name.contains("arrow") && cleanArchery) {
            if (!hasBow()) return false
            return arrowCount() + stack.stackSize <= arrowCap.toInt()
        }
        if (isJunkName(stack, name)) return false
        if (item is ItemBlock && !blockBlacklist.containsBlock(item.block)) {
            return blockCount() + stack.stackSize <= blockCap.toInt()
        }
        return !isBad(stack)
    }

    private fun isBad(stack: ItemStack): Boolean = dropCount(stack) > 0

    /**
     * Number of items that should be dropped from [stack]: 0 keeps it, otherwise the whole stack is
     * dropped in one click.
     */
    private fun dropCount(stack: ItemStack): Int {
        val item = stack.item

        // 一把剑永远不丢，哪怕耐久见底；有第二把时才按 分数 → 健康度 → 耐久 → 位置 淘汰。
        if (item is ItemSword) {
            return if (isWorseDuplicate(stack, { it is ItemSword }, { AutoSword.swordScore(it) })) stack.stackSize else 0
        }

        if (item is ItemBow) {
            if (!cleanArchery) return 0
            return if (isWorseDuplicate(stack, { it is ItemBow }, { bowScore(it) })) stack.stackSize else 0
        }

        if (item is ItemPotion) {
            if (potionCount(stack) > potCap) return stack.stackSize
        }

        if (item is ItemTool) {
            if (!cleanTools) return 0
            val match = toolMatcher(item) ?: return 0
            return if (isWorseDuplicate(stack, match, { efficiency(it) })) stack.stackSize else 0
        }

        if (item is ItemArmor) {
            // 只保留该部位最好的一件，同品质时已穿戴的那件优先，背包/快捷栏里的复制品会被丢掉。
            return if (isWorseArmorDuplicate(stack)) stack.stackSize else 0
        }

        if (item is ItemRecord) return stack.stackSize

        if (item is ItemFishingRod) {
            if (!cleanRod) return 0
            return if (isWorseDuplicate(stack, { it is ItemFishingRod }, { fishingRodScore(it) })) stack.stackSize else 0
        }

        if (item === Items.spawn_egg && cleanSpawnEgg) return stack.stackSize

        val name = item.unlocalizedName.lowercase(Locale.ROOT)
        if (name.contains("arrow") && cleanArchery) {
            // 有弓才留箭，且最多保留到 ArrowCap；没弓时箭整体都是垃圾。超出时整组丢弃，避免逐件慢丢。
            if (!hasBow()) return stack.stackSize
            val excess = arrowCount() - arrowCap.toInt()
            return if (excess > 0) stack.stackSize else 0
        }
        if (isJunkName(stack, name)) return stack.stackSize
        if (item is ItemBlock && !blockBlacklist.containsBlock(item.block)) {
            val excess = blockCount() - blockCap.toInt()
            if (excess > 0) return stack.stackSize
        }
        if (item is ItemFood && cleanFood && item !is ItemAppleGold) return stack.stackSize
        return 0
    }

    private fun isJunkName(stack: ItemStack, name: String): Boolean =
        name.contains("tnt") ||
                name.contains("stick") ||
                name.contains("rod") ||
                name.contains("egg") ||
                name.contains("string") ||
                name.contains("flint") ||
                name.contains("compass") ||
                name.contains("feather") ||
                name.contains("bucket") ||
                (name.contains("chest") && !stack.displayName.lowercase(Locale.ROOT).contains("collect")) ||
                name.contains("snow") ||
                name.contains("enchant") ||
                name.contains("exp") ||
                name.contains("shears") ||
                name.contains("anvil") ||
                name.contains("torch") ||
                name.contains("seeds") ||
                name.contains("leather") ||
                stack.item is ItemBucketMilk ||
                stack.item is ItemGlassBottle ||
                name.contains("piston") ||
                (name.contains("potion") && isBadPotion(stack))

    private fun potionCount(stack: ItemStack): Int {
        var count = 0
        for (i in INVENTORY_START until INVENTORY_END) {
            val slot = mc.thePlayer.inventoryContainer.getSlot(i)
            if (!slot.hasStack) continue
            val other = slot.stack
            if (other.item !is ItemPotion) continue
            if (other.metadata == stack.metadata) ++count
        }
        return count
    }

    private fun arrowCount(): Int {
        var total = 0
        for (i in INVENTORY_START until INVENTORY_END) {
            val slot = mc.thePlayer.inventoryContainer.getSlot(i)
            if (!slot.hasStack) continue
            val item = slot.stack.item
            if (item == Items.arrow) {
                total += slot.stack.stackSize
            }
        }
        return total
    }

    /** Bow branch keeps the best bow whenever cleanArchery is on; arrows need a bow to be worth keeping. */
    private fun hasBow(): Boolean {
        for (i in INVENTORY_START until INVENTORY_END) {
            val slot = mc.thePlayer.inventoryContainer.getSlot(i)
            if (!slot.hasStack) continue
            if (slot.stack.item is ItemBow) return true
        }
        return false
    }

    private fun toolMatcher(item: ItemTool): ((Item) -> Boolean)? = when (item) {
        is ItemPickaxe -> { other -> other is ItemPickaxe }
        is ItemAxe -> { other -> other is ItemAxe }
        is ItemSpade -> { other -> other is ItemSpade }
        else -> null
    }

    private fun armorTypeOf(stack: ItemStack): Int = (stack.item as? ItemArmor)?.armorType ?: -1

    /** Among worn armour (slots 5..8) and inventory armour of the same type, keeps only the best one. */
    private fun isWorseArmorDuplicate(stack: ItemStack): Boolean {
        val armorType = armorTypeOf(stack)
        if (armorType < 0) return false
        var count = 0
        var best: ItemStack? = null
        var bestSlot = -1
        for (i in 5 until INVENTORY_END) {
            val slot = mc.thePlayer.inventoryContainer.getSlot(i)
            if (!slot.hasStack) continue
            val other = slot.stack
            if (armorTypeOf(other) != armorType) continue
            ++count
            if (best == null || isBetterArmor(other, i, best, bestSlot)) {
                best = other
                bestSlot = i
            }
        }
        return count > 1 && best != null && stack !== best
    }

    /** True when [stack] put next to the owned armour would be a strict improvement worth taking. */
    private fun isArmorUpgradeOutside(stack: ItemStack): Boolean {
        val armorType = armorTypeOf(stack)
        if (armorType < 0) return false
        var best: ItemStack? = null
        var bestSlot = -1
        for (i in 5 until INVENTORY_END) {
            val slot = mc.thePlayer.inventoryContainer.getSlot(i)
            if (!slot.hasStack) continue
            val other = slot.stack
            if (armorTypeOf(other) != armorType) continue
            if (best == null || isBetterArmor(other, i, best, bestSlot)) {
                best = other
                bestSlot = i
            }
        }
        if (best == null) return true
        val score = InvUtils.getArmorScore(stack)
        val bestScore = InvUtils.getArmorScore(best)
        if (score != bestScore) return score > bestScore
        // 同品质：已穿戴的优先保留；否则只接受耐久严格更好的那一件。
        if (bestSlot in 5..8) return false
        if (durable(stack) != durable(best)) return durable(stack)
        return InvUtils.getDurabilityRatio(stack) > InvUtils.getDurabilityRatio(best)
    }

    private fun isBetterArmor(candidate: ItemStack, candidateSlot: Int, current: ItemStack, currentSlot: Int): Boolean {
        val candidateScore = InvUtils.getArmorScore(candidate)
        val currentScore = InvUtils.getArmorScore(current)
        if (candidateScore != currentScore) return candidateScore > currentScore
        // 同品质时已穿戴的那件优先于快捷栏/背包，避免复制品因栏位排名更高而永远不被丢弃。
        val candidateWorn = candidateSlot in 5..8
        val currentWorn = currentSlot in 5..8
        if (candidateWorn != currentWorn) return candidateWorn
        val candidateHealthy = durable(candidate)
        val currentHealthy = durable(current)
        if (candidateHealthy != currentHealthy) return candidateHealthy
        val candidateDurability = InvUtils.getDurabilityRatio(candidate)
        val currentDurability = InvUtils.getDurabilityRatio(current)
        if (candidateDurability != currentDurability) return candidateDurability > currentDurability
        return keepRank(candidateSlot) < keepRank(currentSlot)
    }

    /**
     * Among all container stacks matching [matches] starting at [fromSlot], returns true when [stack]
     * is not the one worth keeping. Higher [scoreOf] wins; on equal score a healthy stack ([durable])
     * beats a nearly broken one, then higher durability, then [keepRank]. A single match is kept.
     */
    private fun isWorseDuplicate(
        stack: ItemStack,
        matches: (Item) -> Boolean,
        scoreOf: (ItemStack) -> Double,
        fromSlot: Int = INVENTORY_START
    ): Boolean {
        var count = 0
        var best: ItemStack? = null
        var bestScore = -1.0
        var bestHealthy = false
        var bestDurability = -1f
        var bestRank = Int.MAX_VALUE
        for (i in fromSlot until INVENTORY_END) {
            val slot = mc.thePlayer.inventoryContainer.getSlot(i)
            if (!slot.hasStack) continue
            val other = slot.stack
            if (!matches(other.item)) continue
            ++count
            val score = scoreOf(other)
            val healthy = durable(other)
            val durability = InvUtils.getDurabilityRatio(other)
            val rank = keepRank(i)
            if (best == null || beats(
                    score, healthy, durability, rank,
                    bestScore, bestHealthy, bestDurability, bestRank
                )
            ) {
                best = other
                bestScore = score
                bestHealthy = healthy
                bestDurability = durability
                bestRank = rank
            }
        }
        if (count <= 1 || best == null) return false
        return stack !== best
    }

    /** True when [stack] put next to the owned matches would be strictly better than all of them. */
    private fun isBetterOutside(
        stack: ItemStack,
        matches: (Item) -> Boolean,
        scoreOf: (ItemStack) -> Double,
        fromSlot: Int = INVENTORY_START
    ): Boolean {
        var count = 0
        var bestScore = -1.0
        var bestHealthy = false
        var bestDurability = -1f
        for (i in fromSlot until INVENTORY_END) {
            val slot = mc.thePlayer.inventoryContainer.getSlot(i)
            if (!slot.hasStack) continue
            val other = slot.stack
            if (!matches(other.item)) continue
            ++count
            val score = scoreOf(other)
            val healthy = durable(other)
            val durability = InvUtils.getDurabilityRatio(other)
            if (count == 1 || beatsStats(score, healthy, durability, bestScore, bestHealthy, bestDurability)) {
                bestScore = score
                bestHealthy = healthy
                bestDurability = durability
            }
        }
        if (count == 0) return true
        return beatsStats(
            scoreOf(stack), durable(stack), InvUtils.getDurabilityRatio(stack),
            bestScore, bestHealthy, bestDurability
        )
    }

    private fun beats(
        score: Double, healthy: Boolean, durability: Float, rank: Int,
        otherScore: Double, otherHealthy: Boolean, otherDurability: Float, otherRank: Int
    ): Boolean {
        if (score != otherScore) return score > otherScore
        if (healthy != otherHealthy) return healthy
        if (durability != otherDurability) return durability > otherDurability
        return rank < otherRank
    }

    private fun beatsStats(
        score: Double, healthy: Boolean, durability: Float,
        otherScore: Double, otherHealthy: Boolean, otherDurability: Float
    ): Boolean {
        if (score != otherScore) return score > otherScore
        if (healthy != otherHealthy) return healthy
        return durability > otherDurability
    }

    /** On the durability floor the item only loses tie-breaks; a strictly better item is still kept. */
    private fun durable(stack: ItemStack): Boolean =
        InvUtils.getDurabilityRatio(stack) >= DURABILITY_FLOOR

    private fun efficiency(stack: ItemStack): Double {
        val item = stack.item
        if (item !is ItemTool) return -1.0
        return InvUtils.getToolEffect(stack).toDouble()
    }

    /** Infinity is the main reason to keep a bow; Power decides damage, Punch/Flame/Unbreaking are tie-breakers. */
    private fun bowScore(stack: ItemStack): Double {
        var score = 0.0
        if (EnchantmentHelper.getEnchantmentLevel(Enchantment.infinity.effectId, stack) > 0) score += 100.0
        score += EnchantmentHelper.getEnchantmentLevel(Enchantment.power.effectId, stack) * 6.0
        score += EnchantmentHelper.getEnchantmentLevel(Enchantment.punch.effectId, stack) * 2.0
        score += EnchantmentHelper.getEnchantmentLevel(Enchantment.flame.effectId, stack) * 2.0
        score += EnchantmentHelper.getEnchantmentLevel(Enchantment.unbreaking.effectId, stack) * 1.0
        return score
    }

    private fun fishingRodScore(stack: ItemStack): Double {
        var score = 0.0
        score += EnchantmentHelper.getEnchantmentLevel(Enchantment.luckOfTheSea.effectId, stack) * 2.0
        score += EnchantmentHelper.getEnchantmentLevel(Enchantment.lure.effectId, stack) * 1.5
        score += EnchantmentHelper.getEnchantmentLevel(Enchantment.unbreaking.effectId, stack) * 0.5
        return score
    }

    /** Prefer worn armour, then the user's real selected hotbar slot; under a silent slot [EntityPlayerSP.heldItem] is not it. */
    private fun keepRank(containerSlot: Int): Int {
        if (containerSlot in 5..8) return 0 // 已穿戴护甲在同品质比较时优先保留，背包/快捷栏里的同品质复制品才会被丢掉
        if (containerSlot == 36 + mc.thePlayer.inventory.currentItem) return 1
        if (containerSlot == 36) return 2
        if (containerSlot >= 36) return 3
        return 4
    }

    private fun isBadPotion(stack: ItemStack): Boolean {
        val item = stack.item
        if (item !is ItemPotion) return false
        if (!ItemPotion.isSplash(stack.metadata)) return false
        val effects = item.getEffects(stack) ?: return false
        for (effect in effects) {
            val id = effect.potionID
            if (id == Potion.poison.id || id == Potion.harm.id ||
                id == Potion.moveSlowdown.id || id == Potion.weakness.id
            ) {
                return true
            }
        }
        return false
    }

    private fun blockCount(): Int {
        var total = 0
        for (i in INVENTORY_START until INVENTORY_END) {
            val slot = mc.thePlayer.inventoryContainer.getSlot(i)
            if (!slot.hasStack) continue
            val item = slot.stack.item
            if (item is ItemBlock && !blockBlacklist.containsBlock(item.block)) {
                total += slot.stack.stackSize
            }
        }
        return total
    }
}
