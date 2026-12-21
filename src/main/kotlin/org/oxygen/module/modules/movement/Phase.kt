/*
 * LiquidBounce Hacked Client
 * A free open source mixin-based injection hacked client for Minecraft using Minecraft Forge.
 * https://github.com/CCBlueX/LiquidBounce/
 */
package org.oxygen.module.modules.movement

import net.minecraft.block.Block
import net.minecraft.block.BlockAir
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.entity.Entity
import net.minecraft.network.Packet
import net.minecraft.network.play.client.C03PacketPlayer
import net.minecraft.network.play.client.C03PacketPlayer.C04PacketPlayerPosition
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.BlockPos
import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.MotionEvent
import org.oxygen.event.events.MoveEvent
import org.oxygen.event.events.PacketEvent
import org.oxygen.event.events.UpdateEvent
import org.oxygen.injection.interfaces.INetworkManager
import org.oxygen.injection.mixins.IC03PacketPlayer
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.setting.ModeValue
import org.oxygen.module.setting.NumberValue
import org.oxygen.utils.MinecraftWrapper
import org.oxygen.utils.rotation.RotationManager
import kotlin.math.cos
import kotlin.math.sin

@ModuleInfo(name = "Phase", category = Category.Movement)
class Phase : Module() {

    companion object {
        @Volatile
        private var instance: Phase? = null

        @JvmStatic
        fun modifyCollisionBox(
            block: Block,
            pos: BlockPos,
            mask: AxisAlignedBB,
            list: MutableList<AxisAlignedBB>,
            entity: Entity?
        ) {
            val phase = instance ?: return
            val player = MinecraftWrapper.player ?: return
            if (entity !== player) return
            phase.onBlockCollision(block, pos, mask, list, player)
        }
    }

    init {
        instance = this
    }

    private val mode by setting(
        ModeValue(
            "Mode",
            "NoClip",
            arrayOf("NoClip", "Vanilla", "Clip", "Skip", "Spartan", "AAC3.5.0")
        )
    )

    private val clipDistance by setting(
        NumberValue("ClipDistance", 10.0, 1.0, 32.0, 1.0, { mode == "Clip" })
    )

    private var tickTimer = 2
    private var phasing = false

    private fun isReady(): Boolean = tickTimer >= 2

    private fun resetTimer() {
        tickTimer = 0
    }

    private fun isInsideBlock(player: EntityPlayerSP): Boolean {
        val world = world ?: return false
        return world.getCollidingBoundingBoxes(
            player,
            player.entityBoundingBox.contract(0.001, 0.001, 0.001)
        ).isNotEmpty()
    }

    private fun send(vararg packets: Packet<*>) {
        val network = mc.netHandler.networkManager
        val supportSilent = network is INetworkManager
        for (packet in packets) {
            if (supportSilent) {
                (network as INetworkManager).sendPacketNoEvent(packet)
            } else {
                mc.netHandler.addToSendQueue(packet)
            }
        }
    }

    private fun movementDirection(player: EntityPlayerSP): Double {
        var yaw = RotationManager.moveFixYaw(player)
        var forward = 1f
        val input = player.movementInput
        if (input != null) {
            if (input.moveForward < 0.0f) {
                yaw += 180.0f
                forward = -0.5f
            } else if (input.moveForward > 0.0f) {
                forward = 0.5f
            }
            if (input.moveStrafe < 0.0f) {
                yaw += 90.0f * forward
            } else if (input.moveStrafe > 0.0f) {
                yaw -= 90.0f * forward
            }
        }
        return Math.toRadians(yaw.toDouble())
    }

    @EventTarget
    fun onUpdate(event: UpdateEvent) {
        val player = player ?: return
        if (player.isSpectator) return
        displayName = mode
        if (mode != "Vanilla") phasing = false
        if (mode == "Vanilla") return
        if (tickTimer < 2) tickTimer++

        val dir = movementDirection(player)

        if (mode == "NoClip") {
            player.noClip = true
            player.onGround = false
            if (!player.capabilities.isFlying) {
                player.motionY = 0.0
            }
            return
        }

        val inside = isInsideBlock(player)
        if (inside) {
            player.noClip = true
            player.motionY = 0.0
            player.onGround = false
        } else {
            player.noClip = false
        }

        when (mode) {
            "Clip" -> {
                if (isReady() && player.isCollidedHorizontally && (!inside || player.isSneaking)) {
                    val oldX = player.posX
                    val oldY = player.posY
                    val oldZ = player.posZ
                    val bbox = player.entityBoundingBox
                    val maxDistance = clipDistance
                    var distance = 0.5
                    var targetX = oldX
                    var targetZ = oldZ
                    var found = false
                    while (distance <= maxDistance + 1.0e-6) {
                        val dx = -sin(dir) * distance
                        val dz = cos(dir) * distance
                        val offset = bbox.offset(dx, 0.0, dz)
                        if (world!!.getCollidingBoundingBoxes(player, offset).isEmpty()) {
                            targetX = oldX + dx
                            targetZ = oldZ + dz
                            found = true
                            break
                        }
                        distance += 0.5
                    }
                    if (found) {
                        player.setPositionAndUpdate(targetX, oldY, targetZ)
                        resetTimer()
                    }
                }
            }

            "Skip" -> {
                if (player.onGround && isReady() && player.isCollidedHorizontally && (!inside || player.isSneaking)) {
                    val posX = -sin(dir) * 0.3
                    val posZ = cos(dir) * 0.3
                    val px = player.posX
                    val py = player.posY
                    val pz = player.posZ
                    for (i in 0..2) {
                        send(
                            C04PacketPlayerPosition(px, py + 0.06, pz, true),
                            C04PacketPlayerPosition(px + posX * i, py, pz + posZ * i, true)
                        )
                    }
                    player.setEntityBoundingBox(player.entityBoundingBox.offset(posX, 0.0, posZ))
                    player.setPositionAndUpdate(px + posX, py, pz + posZ)
                    resetTimer()
                }
            }

            "Spartan" -> {
                if (player.onGround && isReady() && player.isCollidedHorizontally && (!inside || player.isSneaking)) {
                    val px = player.posX
                    val py = player.posY
                    val pz = player.posZ
                    send(
                        C04PacketPlayerPosition(px, py, pz, true),
                        C04PacketPlayerPosition(0.5, 0.0, 0.5, true),
                        C04PacketPlayerPosition(px, py, pz, true),
                        C04PacketPlayerPosition(px, py - 0.2, pz, true),
                        C04PacketPlayerPosition(0.5, 0.0, 0.5, true),
                        C04PacketPlayerPosition(px + 0.5, py, pz + 0.5, true)
                    )
                    val offsetX = -sin(dir) * 0.04
                    val offsetZ = cos(dir) * 0.04
                    player.setPosition(px + offsetX, py, pz + offsetZ)
                    resetTimer()
                }
            }

            "AAC3.5.0" -> {
                if (isReady() && player.isCollidedHorizontally && (!inside || player.isSneaking)) {
                    val oldX = player.posX
                    val oldY = player.posY
                    val oldZ = player.posZ
                    val dx = -sin(dir)
                    val dz = cos(dir)
                    player.setPosition(oldX + dx, oldY, oldZ + dz)
                    resetTimer()
                }
            }
        }
    }

    @EventTarget
    fun onMotion(event: MotionEvent) {
        if (event.motionType != MotionEvent.MotionType.PRE) return
        if (mode != "Vanilla") return
        val player = player ?: return
        if (player.isSpectator) return

        phasing = false
        val yaw = Math.toRadians(RotationManager.moveFixYaw(player).toDouble())
        val x = sin(yaw)
        val z = cos(yaw)

        if (player.isCollidedHorizontally) {
            player.setPosition(player.posX - x * 0.005, player.posY, player.posZ + z * 0.005)
            phasing = true
        } else if (isInsideBlock(player)) {
            send(C04PacketPlayerPosition(player.posX - x * 1.5, player.posY, player.posZ + z * 1.5, false))
            player.motionX *= 0.3
            player.motionZ *= 0.3
            phasing = true
        }
    }

    private fun onBlockCollision(
        block: Block, pos: BlockPos, mask: AxisAlignedBB, list: MutableList<AxisAlignedBB>, player: EntityPlayerSP
    ) {
        if (!toggle || mode != "Vanilla" || !phasing) return
        if (block !is BlockAir) return
        if (pos.y.toDouble() >= player.posY) return
        val box = AxisAlignedBB.fromBounds(-15.0, -1.0, -15.0, 15.0, 1.0, 15.0)
            .offset(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble())
        if (mask.intersectsWith(box)) {
            list.add(box)
        }
    }

    @EventTarget
    fun onMove(event: MoveEvent) {
        val player = player ?: return
        if (player.isSpectator) return
        if (mode == "NoClip") {
            if (!player.capabilities.isFlying) {
                event.y = when {
                    player.movementInput?.jump == true -> 0.24
                    player.movementInput?.sneak == true -> -0.24
                    else -> 0.0
                }
                player.motionY = 0.0
            }
            return
        }
        if (player.noClip && !player.capabilities.isFlying) {
            event.y = 0.0
            player.motionY = 0.0
        }
    }

    @EventTarget
    fun onPacket(event: PacketEvent) {
        if (mode != "AAC3.5.0") return
        if (event.packetType != PacketEvent.PacketType.Send) return
        val packet = event.packet as? C03PacketPlayer ?: return
        val accessor = packet as? IC03PacketPlayer ?: return
        val player = player ?: return
        if (player.isSpectator) return
        val dir = movementDirection(player)
        accessor.`oxygen$setX`(packet.positionX - sin(dir) * 1.0e-8)
        accessor.`oxygen$setZ`(packet.positionZ + cos(dir) * 1.0e-8)
    }

    override fun onEnable() {
        tickTimer = 2
        phasing = false
    }

    override fun onDisable() {
        tickTimer = 2
        phasing = false
        val p = player
        if (p != null && !p.isSpectator) {
            p.noClip = false
        }
    }
}
