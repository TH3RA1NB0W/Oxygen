package org.oxygen.utils

import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.inventory.ContainerChest
import net.minecraft.item.ItemStack
import org.oxygen.Oxygen
import org.oxygen.module.modules.player.ChestStealer
import org.oxygen.utils.timer.TimerUtil

/**
 * Shared looting helper used by both ChestStealer (GUI/Silent) and ChestAura. It deliberately works
 * even when the ChestStealer module itself is toggled off, so ChestAura can loot without requiring
 * ChestStealer to be enabled; ChestStealer's Delay/OnlyNeeded settings still apply in that case.
 */
object ChestStealerUtils {

    private val mc: Minecraft = Minecraft.getMinecraft()
    private val timer = TimerUtil()

    private fun module(): ChestStealer? = Oxygen.moduleManager.getModule("ChestStealer") as? ChestStealer

    /** OnlyNeeded is honoured on its own; it must not depend on another "needs" module being active. */
    fun isSmartMode(): Boolean {
        val module = module() ?: return false
        return module.smartEnabled
    }

    fun loot(container: ContainerChest, player: EntityPlayerSP): Boolean {
        val module = module() ?: return false
        // windowClick predicts locally through player.openContainer; if that is not this chest the
        // click would be applied to the wrong container client-side while the server rejects it.
        if (player.openContainer !== container) return false
        if (!timer.delay(module.lootDelay)) return false
        if (!InventoryActionLock.canAct(module)) return false

        val smart = isSmartMode()
        for (i in 0 until container.lowerChestInventory.sizeInventory) {
            val stack = container.lowerChestInventory.getStackInSlot(i) ?: continue
            if (smart && !ItemNeeds.isNeeded(stack)) continue
            if (!canFit(stack)) continue
            mc.playerController.windowClick(container.windowId, i, 0, 1, player)
            timer.reset()
            InventoryActionLock.markAction(module)
            return true
        }
        return false
    }

    fun isEmpty(container: ContainerChest): Boolean {
        for (i in 0 until container.lowerChestInventory.sizeInventory) {
            if (container.lowerChestInventory.getStackInSlot(i) != null) return false
        }
        return true
    }

    /** Slots the stealer currently intends to take (smart filter + inventory room), in visit order. */
    fun plannedSlots(container: ContainerChest): List<Int> {
        val smart = isSmartMode()
        val lower = container.lowerChestInventory
        val slots = ArrayList<Int>()
        for (i in 0 until lower.sizeInventory) {
            val stack = lower.getStackInSlot(i) ?: continue
            if (smart && !ItemNeeds.isNeeded(stack)) continue
            if (!canFit(stack)) continue
            slots.add(i)
        }
        return slots
    }

    fun hasNeeded(container: ContainerChest): Boolean {
        val smart = isSmartMode()
        for (i in 0 until container.lowerChestInventory.sizeInventory) {
            val stack = container.lowerChestInventory.getStackInSlot(i) ?: continue
            if (smart && !ItemNeeds.isNeeded(stack)) continue
            if (canFit(stack)) return true
        }
        return false
    }

    /** Closes when nothing left in the chest can actually be taken (empty, not needed, or inventory full). */
    fun shouldClose(container: ContainerChest): Boolean = !hasNeeded(container)

    /** Shift-click moves [stack] into the player's inventory only if there is room for it. */
    private fun canFit(stack: ItemStack): Boolean {
        val inventory = MinecraftWrapper.player?.inventory?.mainInventory ?: return false
        for (slot in inventory) {
            if (slot == null) return true
            if (slot.isItemEqual(stack) &&
                ItemStack.areItemStackTagsEqual(slot, stack) &&
                slot.stackSize < slot.maxStackSize
            ) {
                return true
            }
        }
        return false
    }
}
