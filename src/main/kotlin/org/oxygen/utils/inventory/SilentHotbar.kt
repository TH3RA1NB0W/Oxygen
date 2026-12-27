package org.oxygen.utils.inventory

import org.oxygen.annotations.EventTarget
import org.oxygen.event.events.ClientSlotChangeEvent
import org.oxygen.event.events.PacketEvent
import org.oxygen.event.events.TickEvent
import org.oxygen.event.events.WorldChangeEvent
import org.oxygen.injection.mixins.IPlayerControllerMP
import net.minecraft.client.Minecraft
import net.minecraft.network.play.client.C09PacketHeldItemChange
import net.minecraft.network.play.server.S09PacketHeldItemChange

/**
 * Shared "server slot" bookkeeping.
 *
 * The client keeps a real `InventoryPlayer.currentItem`, while the server can be told to hold a
 * different slot. [currentSlot] is the server's view and is what `MixinInventoryPlayer` hands back
 * from `getCurrentItem`, so modules can act on a slot the player never visibly selected.
 *
 * Every slot change must go through [selectSlotSilently] / [resetSlot] so the bookkeeping stays
 * consistent; sending a raw `C09PacketHeldItemChange` bypasses `PlayerControllerMP.currentPlayerItem`
 * and leaves the vanilla re-sync unable to recover from a dropped packet.
 */
object SilentHotbar {

    private val mc: Minecraft = Minecraft.getMinecraft()

    var hotbarState: SilentHotbarState? = null
        private set

    private var ticksSinceLastUpdate = 0
    private var originalSlot: Int? = null

    /** The slot the server believes is selected. */
    val currentSlot: Int
        get() = hotbarState?.enforcedSlot ?: mc.thePlayer?.inventory?.currentItem ?: 0

    val modifiedThisTick: Boolean
        get() = ticksSinceLastUpdate == 0 && hotbarState != null

    /** Set when an incoming S09 is about to be reflected back into the client slot. */
    var ignoreSlotChange = false
    var pressedAtSlot = false

    /**
     * @param requester the module taking ownership of the slot
     * @param ticksUntilReset auto reset after this many ticks, or null to keep it until [resetSlot]
     * @param immediate sync the slot to the server right away
     * @param render whether the hotbar and held item should show the enforced slot
     * @param resetManually let the player's own slot change override the enforced one
     */
    fun selectSlotSilently(
        requester: Any?,
        slot: Int,
        ticksUntilReset: Int? = null,
        immediate: Boolean = false,
        render: Boolean = true,
        resetManually: Boolean = false
    ) {
        if (originalSlot == null) {
            originalSlot = mc.thePlayer?.inventory?.currentItem ?: 0
        }

        hotbarState = SilentHotbarState(slot, requester, ticksUntilReset, render, resetManually)
        ticksSinceLastUpdate = 0

        if (immediate) syncToServer()
    }

    fun resetSlot(requester: Any? = null, immediate: Boolean = false) {
        val state = hotbarState ?: return
        if (requester != null && state.requester !== requester) return

        hotbarState = null
        originalSlot = null

        if (requester != null && immediate) syncToServer()
    }

    fun isSlotModified(requester: Any?): Boolean = hotbarState?.requester === requester

    fun updateSilentSlot() {
        pressedAtSlot = false

        val state = hotbarState ?: return

        state.resetTicks?.let { ticksUntilReset ->
            if (ticksSinceLastUpdate >= ticksUntilReset) {
                resetSlot(state.requester)
                return
            }
        }

        ticksSinceLastUpdate++
    }

    /** Slot the renderer should draw, which may differ from [currentSlot] when [render] is off. */
    fun renderSlot(option: Boolean): Int {
        val player = mc.thePlayer ?: return 0
        val original = player.inventory.currentItem
        val state = hotbarState ?: return original
        return if (option || state.render) currentSlot else original
    }

    /**
     * Uses the vanilla sync so `PlayerControllerMP.currentPlayerItem` stays in step; sending a raw
     * C09 instead would leave the vanilla re-sync thinking it is already up to date.
     */
    private fun syncToServer() {
        (mc.playerController as? IPlayerControllerMP)?.`oxygen$syncCurrentPlayItem`()
    }

    /**
     * Escape hatch for the few places that genuinely need a silent server-side slot change without
     * taking over [currentSlot] (BlockBreaker's instant tool, InvMove). Keeps the client's record of
     * the server slot correct so a later `syncCurrentPlayItem` can still recover.
     */
    fun sendRawHeldSlotChange(slot: Int) {
        mc.netHandler.addToSendQueue(C09PacketHeldItemChange(slot))
        (mc.playerController as? IPlayerControllerMP)?.`oxygen$setCurrentPlayerItem`(slot)
    }

    private fun shouldReset(slot: Int, other: Int? = originalSlot, keyPressCheck: Boolean = false): Boolean =
        (slot != other || keyPressCheck) && hotbarState?.resetManually == true

    @EventTarget
    fun onSlotChange(event: ClientSlotChangeEvent) {
        // Only reachable when the server answered with S09.
        if (ignoreSlotChange) {
            event.modifiedSlot = event.supposedSlot
            originalSlot = null
            ignoreSlotChange = false
            return
        }

        if (originalSlot != null && shouldReset(event.supposedSlot, originalSlot, pressedAtSlot)) {
            resetSlot()
            event.modifiedSlot = event.supposedSlot
        }
    }

    @EventTarget
    fun onPacket(event: PacketEvent) {
        val packet = event.packet

        if (event.packetType == PacketEvent.PacketType.Send) {
            // Another module sent a raw C09; let it override the enforced slot when allowed.
            if (packet is C09PacketHeldItemChange && shouldReset(packet.slotId, currentSlot)) {
                resetSlot()
            }
            return
        }

        if (packet is S09PacketHeldItemChange) {
            if (currentSlot == packet.heldItemHotbarIndex) return
            // The server pushed its own slot; do not let the next sync clobber our bookkeeping.
            ignoreSlotChange = true
        }
    }

    @EventTarget
    fun onTick(event: TickEvent) {
        updateSilentSlot()
    }

    @EventTarget
    fun onWorldChange(event: WorldChangeEvent) {
        resetSlot()
    }
}

class SilentHotbarState(
    val enforcedSlot: Int,
    var requester: Any?,
    var resetTicks: Int?,
    val render: Boolean,
    val resetManually: Boolean
)
