package org.oxygen.module.modules.player

import org.oxygen.Oxygen
import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.ClickMouseEvent
import org.oxygen.event.events.UpdateEvent
import org.oxygen.event.events.WorldChangeEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.utils.ChestStealerUtils
import org.oxygen.utils.InventoryActionLock
import org.oxygen.utils.other.ServerUtils
import net.minecraft.block.BlockChest
import net.minecraft.block.BlockEnderChest
import net.minecraft.client.gui.GuiChat
import net.minecraft.client.gui.inventory.GuiChest
import net.minecraft.inventory.ContainerChest
import net.minecraft.network.play.client.C0DPacketCloseWindow
import net.minecraft.util.MovingObjectPosition

@ModuleInfo(name = "ChestStealer", category = Category.Player)
class ChestStealer : Module() {

    private val mode by modeSetting("Mode", "GUI", arrayOf("GUI", "Silent"))
    private val delay by numberSetting("Delay", 80.0, 0.0, 1000.0, 10.0)
    private val onlyNeeded by booleanSetting("OnlyNeeded", true)

    val lootDelay: Double
        get() = delay

    val smartEnabled: Boolean
        get() = onlyNeeded

    private var suppressNextGui = false
    private var suppressAt = 0L
    private var silentContainer: ContainerChest? = null

    companion object {
        /**
         * Called from `Minecraft.displayGuiScreen` before any real screen replaces the current one.
         * While Silent mode is looting, the client keeps the chest container as openContainer with no
         * screen; opening any GUI (own inventory, another container, ...) in that state would make
         * vanilla predict clicks into the wrong container, so the silent capture must be released
         * first and the container state handed back to vanilla before the screen appears.
         */
        @JvmStatic
        fun handleScreenOpening() {
            val module = Oxygen.moduleManager.getModule("ChestStealer") as? ChestStealer ?: return
            module.releaseSilentForScreen()
        }
    }

    override fun onEnable() {
        suppressNextGui = false
        silentContainer = null
    }

    override fun onDisable() {
        closeSilent()
        InventoryActionLock.clearOwner(this)
    }

    @EventTarget
    private fun onWorldChange(event: WorldChangeEvent) {
        // New world/dimension: the old container is gone; never send C0D for it, just drop it.
        abandonSilent()
    }

    private fun releaseSilentForScreen() {
        val container = silentContainer ?: return
        val player = this.player
        if (player == null) {
            abandonSilent()
            return
        }
        if (player.openContainer === container) {
            closeSilent()
        } else {
            // The server already moved us to another container; do not send C0D (1.8.9 server does
            // not validate windowId and would close whatever container is open now).
            abandonSilent()
        }
    }

    private fun isSilentMode(): Boolean = mode.equals("Silent", true)

    @EventTarget
    fun onClick(event: ClickMouseEvent) {
        if (!isSilentMode() || event.button != 1) return
        val hit = mc.objectMouseOver ?: return
        if (hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return
        val block = mc.theWorld?.getBlockState(hit.blockPos)?.block ?: return
        if (block is BlockChest || block is BlockEnderChest) {
            suppressNextGui = true
            suppressAt = System.currentTimeMillis()
        }
    }

    @EventTarget
    private fun onUpdate(event: UpdateEvent) {
        displayName = mode
        if (ServerUtils.isServerLobby()) return
        val player = this.player ?: return

        if (isSilentMode()) {
            if (suppressNextGui && System.currentTimeMillis() - suppressAt > 2000L) {
                suppressNextGui = false
            }
            if (ChestAura.isLootingActive() && silentContainer == null) {
                suppressNextGui = false
                return
            }
            val existing = silentContainer
            if (existing != null) {
                // A silent chest only stays valid while it still is the client's open container and
                // nothing else took the screen. Otherwise vanilla window clicks would be sent for the
                // wrong windowId / predicted into the wrong container, corrupting the local inventory.
                val stillOpen = player.openContainer === existing && player.isEntityAlive
                val blockedByScreen = mc.currentScreen != null && mc.currentScreen !is GuiChat
                if (!stillOpen) {
                    abandonSilent()
                    return
                }
                if (blockedByScreen) {
                    closeSilent()
                    return
                }
                if (ChestAura.isLootingActive()) {
                    // ChestAura drives this container itself; let go without closing it.
                    abandonSilent()
                    return
                }
                if (!ChestStealerUtils.loot(existing, player) && ChestStealerUtils.shouldClose(existing)) {
                    closeSilent()
                }
                return
            }
            if (suppressNextGui) {
                if (ChestAura.isLootingActive()) {
                    suppressNextGui = false
                    return
                }
                if (mc.currentScreen is GuiChest) {
                    val container = player.openContainer
                    if (container is ContainerChest) {
                        silentContainer = container
                        suppressNextGui = false
                        mc.displayGuiScreen(null)
                    } else {
                        suppressNextGui = false
                    }
                }
            }
            return
        }

        closeSilent()
        if (ChestAura.isLootingActive()) return
        val container = player.openContainer
        if (container !is ContainerChest) return
        ChestStealerUtils.loot(container, player)
        if (ChestStealerUtils.shouldClose(container)) {
            player.closeScreen()
        }
    }

    private fun closeSilent() {
        val container = silentContainer
        val player = this.player
        // Only close the server container when it is still the silent chest. 1.8.9 ignores the
        // windowId in C0D, so a stale close would kill whatever container the player has open now.
        if (container != null && player != null && player.openContainer === container) {
            try {
                mc.netHandler.addToSendQueue(C0DPacketCloseWindow(container.windowId))
            } catch (_: Throwable) {
            }
            player.openContainer = player.inventoryContainer
        }
        silentContainer = null
        suppressNextGui = false
    }

    /** Forgets the silent chest without sending C0D or touching player.openContainer. */
    private fun abandonSilent() {
        silentContainer = null
        suppressNextGui = false
    }
}
