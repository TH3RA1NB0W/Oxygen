package org.oxygen.module.modules.movement

import net.minecraft.block.BlockLiquid
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.init.Blocks
import net.minecraft.network.play.client.C0BPacketEntityAction
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.BlockPos
import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.MotionEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import kotlin.math.floor

/**
 * Port of Exhibition's Jesus: walk / run on the surface of water and lava.
 *
 * - [modifyLiquidCollision] gives liquid blocks a full-block collision box just below the player's
 *   feet while walking on them, so the player stands on the surface instead of sinking.
 * - The motion hook keeps the player from falling into liquids (resets fallDistance and floats up
 *   when submerged), stops sprinting once on liquid, alternates the reported onGround flag over lava
 *   and cancels the movement packet when standing still on lava.
 */
@ModuleInfo(name = "Jesus", category = Category.Movement)
class Jesus : Module() {

    init {
        instance = this
    }

    private var ticks = 0

    override fun onEnable() {
        ticks = 0
        super.onEnable()
    }

    override fun onDisable() {
        ticks = 0
        super.onDisable()
    }

    @EventTarget
    fun onMotion(event: MotionEvent) {
        if (event.motionType != MotionEvent.MotionType.PRE) return
        val player = player ?: return
        val world = world ?: return

        val onLiquid = isOnLiquid(player)
        val inLiquid = isInLiquid(player)

        if (onLiquid && !inLiquid && !player.isSneaking && !mc.gameSettings.keyBindJump.isKeyDown) {
            if (ticks == 0 && isMoving(player) && player.isSprinting) {
                mc.netHandler.addToSendQueue(
                    C0BPacketEntityAction(player, C0BPacketEntityAction.Action.STOP_SPRINTING)
                )
                player.isSprinting = false
                ticks = 1
            }
            if (player.fallDistance == 0f) {
                event.y += if (player.ticksExisted % 2 == 0) WATER_JITTER else -WATER_JITTER
            }
        }

        if (world.getBlockState(BlockPos(player.posX, player.posY - 1.0, player.posZ)).block == Blocks.lava) {
            event.isGround = player.ticksExisted % 2 != 0
        }

        if (!shouldStandOnLiquid(player, inLiquid) && inLiquid) {
            player.fallDistance = 0f
            player.motionY = if (player.isSneaking) -0.1300000000 else 0.10009909384578543
        }

        if (ticks == 1 && !onLiquid && !inLiquid) {
            ticks = 0
        }

        if (onLiquid
            && world.getBlockState(BlockPos(player.posX, player.posY - 0.1, player.posZ)).block == Blocks.lava
            && !isMoving(player)
        ) {
            event.isCancelled = true
        }
    }

    private fun onLiquidCollision(pos: BlockPos): AxisAlignedBB? {
        val player = player ?: return null
        if (pos.y + 0.9 >= player.entityBoundingBox.minY) return null
        if (!shouldStandOnLiquid(player, isInLiquid(player))) return null
        return AxisAlignedBB(
            pos.x.toDouble(),
            pos.y.toDouble(),
            pos.z.toDouble(),
            pos.x + 1.0,
            pos.y + 1.0,
            pos.z + 1.0
        )
    }

    private fun shouldStandOnLiquid(player: EntityPlayerSP, inLiquid: Boolean): Boolean =
        !player.isSneaking && player.fallDistance < 4.0f && !inLiquid

    /** True when any block inside the player's feet box is a liquid block. */
    private fun isInLiquid(player: EntityPlayerSP): Boolean {
        val world = world ?: return false
        val box = player.entityBoundingBox
        val y = box.minY.toInt()
        for (x in floor(box.minX).toInt()..floor(box.maxX).toInt()) {
            for (z in floor(box.minZ).toInt()..floor(box.maxZ).toInt()) {
                val block = world.getBlockState(BlockPos(x, y, z)).block
                if (block !== Blocks.air) {
                    return block is BlockLiquid
                }
            }
        }
        return false
    }

    /** True when the block layer directly under the player's feet consists only of liquids/air. */
    private fun isOnLiquid(player: EntityPlayerSP): Boolean {
        val world = world ?: return false
        val box = player.entityBoundingBox.contract(0.01, 0.0, 0.01).offset(0.0, -0.01, 0.0)
        var onLiquid = false
        val y = box.minY.toInt()
        val x0 = floor(box.minX).toInt()
        val x1 = floor(box.maxX + 1.0).toInt()
        val z0 = floor(box.minZ).toInt()
        val z1 = floor(box.maxZ + 1.0).toInt()
        for (x in x0 until x1) {
            for (z in z0 until z1) {
                val block = world.getBlockState(BlockPos(x, y, z)).block
                if (block !== Blocks.air) {
                    if (block !is BlockLiquid) return false
                    onLiquid = true
                }
            }
        }
        return onLiquid
    }

    private fun isMoving(player: EntityPlayerSP): Boolean {
        val settings = mc.gameSettings
        if (settings.keyBindForward.isKeyDown || settings.keyBindBack.isKeyDown ||
            settings.keyBindLeft.isKeyDown || settings.keyBindRight.isKeyDown
        ) {
            return true
        }
        val input = player.movementInput ?: return false
        return input.moveForward != 0f || input.moveStrafe != 0f
    }

    companion object {
        /** Tiny sub-precision Y jitter sent on alternate ticks while walking on liquid. */
        private const val WATER_JITTER = 9.7687094449782e-13

        @Volatile
        private var instance: Jesus? = null

        @JvmStatic
        fun modifyLiquidCollision(pos: BlockPos, original: AxisAlignedBB?): AxisAlignedBB? {
            val jesus = instance ?: return original
            if (!jesus.toggle) return original
            return jesus.onLiquidCollision(pos) ?: original
        }
    }
}
