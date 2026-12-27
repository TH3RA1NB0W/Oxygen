package org.oxygen.utils

import net.minecraft.block.Block
import net.minecraft.client.Minecraft
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.potion.Potion
import net.minecraft.util.BlockPos
import net.minecraft.util.MathHelper

/**
 * Movement helpers used by the flight, scaffold and potion modules.
 */
object MoveUtils {

    private val mc: Minecraft = Minecraft.getMinecraft()

    @JvmStatic
    fun isMoving(): Boolean {
        val player = MinecraftWrapper.player ?: return false
        val input = player.movementInput
        return input.moveForward != 0f || input.moveStrafe != 0f
    }

    /** Direction of travel in radians, derived from the raw movement input. */
    @JvmStatic
    fun getDirection2(): Float {
        var yaw = mc.thePlayer.rotationYaw
        val forward = mc.thePlayer.moveForward
        val strafe = mc.thePlayer.moveStrafing
        if (forward < 0f) yaw += 180f
        if (strafe < 0f) {
            yaw += when {
                forward < 0f -> -45f
                forward == 0f -> 90f
                else -> 45f
            }
        }
        if (strafe > 0f) {
            yaw -= when {
                forward < 0f -> -45f
                forward == 0f -> 90f
                else -> 45f
            }
        }
        return yaw * 0.017453292f
    }

    /** Sets horizontal motion to [speed] along the current movement direction. */
    @JvmStatic
    fun setSpeed(speed: Double) {
        val yaw = getDirection2()
        mc.thePlayer.motionX = -MathHelper.sin(yaw) * speed
        mc.thePlayer.motionZ = MathHelper.cos(yaw) * speed
    }

    /** Walking speed before friction, boosted by the Speed potion. */
    @JvmStatic
    fun getBaseMovementSpeed(): Double {
        var baseSpeed = 0.2873
        val player = mc.thePlayer
        if (player.isPotionActive(Potion.moveSpeed)) {
            val amplifier = player.getActivePotionEffect(Potion.moveSpeed).amplifier
            baseSpeed *= 1.0 + 0.2 * (amplifier + 1)
        }
        return baseSpeed
    }

    /** True when anything collides within [height] below the player. */
    @JvmStatic
    fun isOnGround(height: Double): Boolean {
        val player = mc.thePlayer
        return mc.theWorld
            .getCollidingBoundingBoxes(player, player.entityBoundingBox.offset(0.0, -height, 0.0))
            .isNotEmpty()
    }

    @JvmStatic
    fun getJumpEffect(): Int {
        val player = mc.thePlayer
        return if (player.isPotionActive(Potion.jump)) {
            player.getActivePotionEffect(Potion.jump).amplifier + 1
        } else {
            0
        }
    }

    @JvmStatic
    fun getBlockUnderPlayer(player: EntityPlayer, height: Double): Block =
        mc.theWorld.getBlockState(BlockPos(player.posX, player.posY - height, player.posZ)).block
}
