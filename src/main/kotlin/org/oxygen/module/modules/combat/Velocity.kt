package org.oxygen.module.modules.combat

import org.oxygen.Oxygen
import org.oxygen.annotations.EventTarget
import org.oxygen.event.events.AttackEvent
import org.oxygen.event.events.PacketEvent
import org.oxygen.event.events.TickEvent
import org.oxygen.event.events.UpdateEvent
import org.oxygen.event.events.WorldChangeEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo
import org.oxygen.module.modules.world.Scaffold
import org.oxygen.utils.rotation.Rotation
import org.oxygen.utils.rotation.RotationManager
import org.oxygen.utils.rotation.RotationPriority
import net.minecraft.client.Minecraft
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.network.play.INetHandlerPlayClient
import net.minecraft.network.Packet
import net.minecraft.network.play.client.C02PacketUseEntity
import net.minecraft.network.play.client.C0APacketAnimation
import net.minecraft.network.play.server.S00PacketKeepAlive
import net.minecraft.network.play.server.S08PacketPlayerPosLook
import net.minecraft.network.play.server.S12PacketEntityVelocity
import net.minecraft.network.play.server.S14PacketEntity
import net.minecraft.network.play.server.S18PacketEntityTeleport
import net.minecraft.network.play.server.S27PacketExplosion
import net.minecraft.util.MathHelper
import net.minecraft.util.MovingObjectPosition
import net.minecraft.util.MovementInput
import java.util.Queue
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.atan2

@ModuleInfo(name = "Velocity", category = Category.Combat)
class Velocity : Module() {
    private val percentage by numberSetting("Percentage", 0.0, 0.0, 100.0, 5.0)
    private val horizontalValue by numberSetting("Horizontal", 0.0, 0.0, 1.0, 0.01)
    private val verticalValue by numberSetting("Vertical", 0.0, 0.0, 1.0, 0.01)
    private val mode by modeSetting("Mode", "Normal", arrayOf("Normal", "Simple", "AAC", "AAC2", "Reduce"))

    private val attackCounts by numberSetting("AttackCounts", 3.0, 1.0, 5.0, 1.0, { isReduce() })
    private val sprintTicks by numberSetting("SprintTicks", 3.0, 1.0, 5.0, 1.0, { isReduce() })
    private val maxDelay by numberSetting("MaxDelay", 1000.0, 0.0, 1000.0, 50.0, { isReduce() })
    private val swingHand by booleanSetting("SwingHand", false, { isReduce() })

    @Volatile
    private var delay = false

    @Volatile
    private var lag = 0L

    @Volatile
    private var startDelay = 0L

    @Volatile
    private var velocityYaw = 0f

    private var attackQueue = 0
    private var sprintQueue = 0
    private var jump = false
    private val delayedPackets: Queue<Packet<*>> = ConcurrentLinkedQueue()

    private fun isReduce(): Boolean = mode.equals("Reduce", ignoreCase = true)

    override fun onDisable() {
        resetState()
    }

    @EventTarget
    private fun onWorldChange(event: WorldChangeEvent) {
        resetState()
    }

    private fun resetState() {
        delay = false
        delayedPackets.clear()
        attackQueue = 0
        sprintQueue = 0
        jump = false
        lag = 0L
        startDelay = 0L
        velocityYaw = 0f
    }

    @EventTarget
    private fun onPacketReceive(event: PacketEvent) {
        displayName = mode
        if (event.packetType != PacketEvent.PacketType.Recieve) return
        val player = this.player ?: return
        val packet = event.packet

        if (isReduce()) {
            handleReducePacket(event, player, packet)
            return
        }

        if (packet is S12PacketEntityVelocity) {
            if (packet.entityID != player.entityId) return

            if (mode.equals("aac", ignoreCase = true)) {
                if (player.hurtTime > 0) {
                    player.motionX *= 0.6
                    player.motionZ *= 0.6
                }
            }

            when (mode.lowercase()) {
                "normal" -> event.isCancelled = true
                "simple" -> {
                    val horizontal = horizontalValue
                    val vertical = verticalValue
                    if (horizontal == 0.0 && vertical == 0.0) {
                        event.isCancelled = true
                    } else {
                        packet.motionX = (player.motionX * horizontal).toInt()
                        packet.motionY = (player.motionY * vertical).toInt()
                        packet.motionZ = (player.motionZ * horizontal).toInt()
                    }
                }
                "aac2" -> if (player.onGround) {
                    if (percentage == 0.0) {
                        event.isCancelled = true
                    } else {
                        packet.motionX = (packet.motionX * percentage / 100.0).toInt()
                        packet.motionY = (packet.motionY * percentage / 100.0).toInt()
                        packet.motionZ = (packet.motionZ * percentage / 100.0).toInt()
                    }
                }
            }
            return
        }

        if (packet is S27PacketExplosion) {
            when (mode.lowercase()) {
                "normal" -> event.isCancelled = true
                "simple" -> if (horizontalValue == 0.0 && verticalValue == 0.0) {
                    event.isCancelled = true
                }
                "aac2" -> if (player.onGround && percentage == 0.0) {
                    event.isCancelled = true
                }
            }
        }
    }

    private fun handleReducePacket(event: PacketEvent, player: EntityPlayer, packet: Packet<*>) {
        val now = System.currentTimeMillis()

        // While the lag window is active, hold back knockback / movement / teleport / keep-alive packets.
        // The monitor keeps the cancel+queue step atomic with flushDelayed() so no packet can slip
        // between the delay check and the queue swap.
        if (isDelayablePacket(packet)) {
            synchronized(delayedPackets) {
                if (delay) {
                    event.isCancelled = true
                    delayedPackets.add(packet)
                }
            }
        }

        if (packet is S08PacketPlayerPosLook || packet is S27PacketExplosion) {
            lag = now
        }

        if (packet is S12PacketEntityVelocity) {
            if (packet.entityID == player.entityId && now - lag >= 100) {
                val knockbackUp = packet.motionY > 0
                val hasHorizontal = packet.motionX != 0 || packet.motionZ != 0
                if (knockbackUp && hasHorizontal) {
                    synchronized(delayedPackets) {
                        if (!delay) {
                            delay = true
                            event.isCancelled = true
                            delayedPackets.add(packet)
                            startDelay = now
                        }
                    }
                }
                velocityYaw = MathHelper.wrapAngleTo180_float(
                    Math.toDegrees(atan2(packet.motionZ.toDouble(), packet.motionX.toDouble())).toFloat() + 90.0f
                )
            }
        }
    }

    private fun isDelayablePacket(packet: Packet<*>): Boolean =
        packet is S12PacketEntityVelocity ||
                packet is S27PacketExplosion ||
                packet is S14PacketEntity ||
                packet is S18PacketEntityTeleport ||
                packet is S00PacketKeepAlive ||
                packet is S08PacketPlayerPosLook

    @EventTarget
    private fun onTick(event: TickEvent) {
        val player = this.player ?: return
        val now = System.currentTimeMillis()

        if (!isReduce()) {
            if (delay) {
                // Mode switched away from Reduce while holding packets: release them instead of
                // freezing the inbound stream forever.
                flushDelayed()
                attackQueue = 0
            }
            return
        }

        displayName = if (delay) "Reduce ${now - startDelay}ms" else "Reduce"

        if (delay && (player.onGround || now - lag < 100 || now - startDelay >= maxDelay.toLong())) {
            flushDelayed()
            if (now - lag >= 100) {
                attackQueue = attackCounts.toInt()
                sprintQueue = sprintTicks.toInt()
            }
        }
        if (sprintQueue >= 1 && KillAura.target == null && !isScaffoldEnabled()) {
            RotationManager.setRotations(
                Rotation(velocityYaw, RotationManager.getRotation().pitch),
                180.0,
                RotationPriority.Highest
            )
        }
    }

    @EventTarget
    private fun onPlayerTick(event: UpdateEvent) {
        if (!isReduce() || attackQueue < 1) return
        val target = currentAimedPlayer()
        if (target != null) {
            attackTarget(target)
        }
        attackQueue--
    }

    private fun flushDelayed() {
        if (!delay) return
        synchronized(delayedPackets) {
            if (!delay) return
            delay = false
            while (true) {
                val packet = delayedPackets.poll() ?: break
                deliverPacket(packet)
            }
        }
        jump = true
    }

    @Suppress("UNCHECKED_CAST")
    private fun deliverPacket(packet: Packet<*>) {
        try {
            (packet as Packet<INetHandlerPlayClient>).processPacket(mc.netHandler)
        } catch (t: Throwable) {
            Oxygen.logger.warn("[Velocity] 回放延迟封包失败: ${t.message}")
        }
    }

    private fun currentAimedPlayer(): EntityPlayer? {
        val hit = RotationManager.getHitResult() ?: return null
        if (hit.typeOfHit != MovingObjectPosition.MovingObjectType.ENTITY) return null
        val entity = hit.entityHit ?: return null
        if (entity !is EntityPlayer || !entity.isEntityAlive) return null
        return entity
    }

    private fun attackTarget(target: EntityPlayer) {
        val player = this.player ?: return
        if (swingHand) {
            player.swingItem()
        } else {
            mc.netHandler.addToSendQueue(C0APacketAnimation())
        }
        AttackEvent(target).call()
        mc.netHandler.addToSendQueue(C02PacketUseEntity(target, C02PacketUseEntity.Action.ATTACK))
    }

    private fun isScaffoldEnabled(): Boolean {
        val scaffold = Oxygen.moduleManager.getModule("Scaffold") as? Scaffold
        return scaffold?.toggle == true
    }

    private fun applyMovementInput(input: MovementInput) {
        if (!isReduce()) return
        val player = this.player ?: return
        val now = System.currentTimeMillis()

        val aimedPlayer = currentAimedPlayer()
        if (delay && player.fallDistance == 0.0f && aimedPlayer != null) {
            if (now - lag >= 100) {
                input.moveForward = 1.0f
                input.moveStrafe = 0.0f
            }
        }
        if (jump && player.onGround) {
            if (now - lag >= 100) {
                input.jump = true
                input.moveForward = 1.0f
                input.moveStrafe = 0.0f
            }
            jump = false
        }
        if (sprintQueue-- >= 1 && KillAura.target == null && !isScaffoldEnabled() && now - lag >= 100) {
            input.moveForward = 1.0f
            input.moveStrafe = 0.0f
        }
    }

    companion object {
        private val mc: Minecraft
            get() = Minecraft.getMinecraft()

        /** Called from `MixinMovementInputFromOptions` after vanilla builds the movement input. */
        @JvmStatic
        fun onMovementInput(input: MovementInput) {
            if (!Oxygen.isLoad) return
            val velocity = Oxygen.moduleManager.getModule("Velocity") as? Velocity ?: return
            velocity.applyMovementInput(input)
        }
    }
}
