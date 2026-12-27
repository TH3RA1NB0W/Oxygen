package org.oxygen.utils

import org.oxygen.utils.block.BlockUtils
import net.minecraft.block.material.Material
import net.minecraft.client.Minecraft
import net.minecraft.potion.Potion
import net.minecraft.util.BlockPos

/**
 * Player state helpers shared by the movement and combat modules.
 */
object PlayerUtils {

    private val mc: Minecraft = Minecraft.getMinecraft()

    /** Walking speed before friction, boosted by the Speed potion. */
    @JvmStatic
    fun getBaseMoveSpeed(): Double {
        var baseSpeed = 0.2873
        val player = mc.thePlayer
        if (player.isPotionActive(Potion.moveSpeed)) {
            val amplifier = player.getActivePotionEffect(Potion.moveSpeed).amplifier
            baseSpeed *= 1.0 + 0.2 * (amplifier + 1)
        }
        return baseSpeed
    }

    /** True when the player is actually able to move, not just holding a key. */
    @JvmStatic
    fun isMoving(): Boolean {
        val player = mc.thePlayer
        if (player.isCollidedHorizontally || player.isSneaking) return false
        val input = player.movementInput
        return input.moveForward != 0f || input.moveStrafe != 0f
    }

    /** Height between the player and the first solid block below, or 0 when there is none. */
    @JvmStatic
    fun getDistanceToFall(): Double {
        val player = mc.thePlayer
        var distance = 0.0
        var i = player.posY
        while (i > 0.0) {
            val block = BlockUtils.getBlock(BlockPos(player.posX, i, player.posZ))
            if (block != null && block.material != Material.air
                && block.isBlockNormalCube && block.isCollidable
            ) {
                distance = i
                break
            }
            i--
        }
        return player.posY - distance - 1.0
    }

    /** True when any of the four movement keys is held, regardless of collision state. */
    @JvmStatic
    fun MovementInput(): Boolean {
        val settings = mc.gameSettings
        return settings.keyBindForward.pressed
                || settings.keyBindLeft.pressed
                || settings.keyBindRight.pressed
                || settings.keyBindBack.pressed
    }
}
