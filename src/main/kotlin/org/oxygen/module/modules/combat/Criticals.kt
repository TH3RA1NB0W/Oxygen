package org.oxygen.module.modules.combat

import org.oxygen.Oxygen
import org.oxygen.annotations.EventTarget
import org.oxygen.event.EventPriority
import org.oxygen.event.events.PacketEvent
import org.oxygen.injection.mixins.IC03PacketPlayer
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo
import org.oxygen.module.modules.movement.Speed
import net.minecraft.entity.Entity
import net.minecraft.item.EnumAction
import net.minecraft.network.play.client.C02PacketUseEntity
import net.minecraft.network.play.client.C03PacketPlayer
import net.minecraft.network.play.client.C03PacketPlayer.C04PacketPlayerPosition
import java.util.concurrent.ThreadLocalRandom

@ModuleInfo(name = "Criticals", category = Category.Combat)
class Criticals : Module() {

    private val mode by modeSetting("Mode", "Packet", arrayOf("Packet", "Packet2", "Packet3", "NcpPacket", "Jump", "Rewound"))
    private val hurtTime by numberSetting("HurtTime", 15.0, 10.0, 20.0, 1.0)

    private var lY = -1.0

    /** Consecutive grounded ticks without upward motion, used by the Rewound mode. */
    private var rewoundTicks = 0

    override fun onEnable() {
        rewoundTicks = 0
        super.onEnable()
    }

    private fun doCrits(offsets: DoubleArray) {
        for (i in offsets.indices)
            mc.thePlayer.sendQueue.addToSendQueue(
                C04PacketPlayerPosition(
                    mc.thePlayer.posX,
                    mc.thePlayer.posY + offsets[i], mc.thePlayer.posZ, false
                )
            )
    }

    private val isEating: Boolean
        get() = mc.thePlayer.isUsingItem && mc.thePlayer.itemInUse.item
            .getItemUseAction(mc.thePlayer.itemInUse) == EnumAction.EAT

    /**
     * Rewound: instead of injecting extra position packets on attack, it nudges every outgoing
     * move packet upwards once the player has been standing still for two ticks and marks it as
     * airborne, so the server registers the following hits as criticals.
     */
    @EventTarget(priority = EventPriority.HIGH)
    fun onMovePacket(event: PacketEvent) {
        if (mode != "Rewound") return
        if (event.packetType != PacketEvent.PacketType.Send) return
        val packet = event.packet as? C03PacketPlayer ?: return

        val player = mc.thePlayer
        rewoundTicks = if (player.onGround && player.posY <= player.prevPosY) rewoundTicks + 1 else 0

        when (rewoundTicks) {
            0, 1 -> return
            2 -> if (packet.isMoving) setY(packet, packet.positionY + 0.003)
            else -> if (packet.isMoving) {
                setY(packet, packet.positionY + (0.001 - 1e-10 * rewoundTicks).coerceAtLeast(0.0))
            }
        }

        packet.onGround = false
    }

    private fun setY(packet: C03PacketPlayer, y: Double) {
        (packet as? IC03PacketPlayer)?.`oxygen$setY`(y)
    }

    @EventTarget
    fun onEvent(event: PacketEvent) {
        displayName = mode
        val packet = event.packet
        if (packet is C03PacketPlayer) {
            lY = packet.positionY
        }
        if (packet !is C02PacketUseEntity) return
        if (mode == "Rewound") return
        if (isEating || Oxygen.moduleManager.getModule(Speed::class.java)!!.toggle) return
        if (packet.action == C02PacketUseEntity.Action.ATTACK && mc.thePlayer.isCollidedVertically &&
            hurtTimeCheck(packet.getEntityFromWorld(mc.theWorld))) {
            if (mode == "Packet") {
                doCrits(doubleArrayOf(0.06, 0.0, 0.03, 0.0))
            }
            if (mode == "Packet2") {
                doCrits(doubleArrayOf(0.063, 0.0, 0.000111, 0.0))
            }
            if (mode == "Packet3") {
                doCrits(doubleArrayOf(0.051 * randomDouble(1.08, 1.1), 0.0, 0.0125 * randomDouble(1.01, 1.07), 0.0))
            }
            if (mode == "NcpPacket") {
                doCrits(doubleArrayOf(0.11, 0.1100013579, 0.0000013579))
            }
            if (mode == "Jump") {
                if (mc.thePlayer.onGround) {
                    mc.thePlayer.jump()
                }
            }
        }
    }

    private fun randomDouble(min: Double, max: Double): Double {
        return ThreadLocalRandom.current().nextDouble(min, max)
    }

    private fun hurtTimeCheck(entity: Entity): Boolean {
        return entity.hurtResistantTime <= hurtTime
    }
}