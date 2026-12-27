package org.oxygen.utils

import org.oxygen.utils.block.BlockUtils
import org.oxygen.utils.rotation.Rotation
import org.oxygen.utils.rotation.RotationUtils
import net.minecraft.block.Block
import net.minecraft.block.BlockDoor
import net.minecraft.block.BlockFence
import net.minecraft.block.BlockFenceGate
import net.minecraft.block.BlockTrapDoor
import net.minecraft.client.Minecraft
import net.minecraft.init.Blocks
import net.minecraft.network.play.client.C0APacketAnimation
import net.minecraft.potion.Potion
import net.minecraft.util.BlockPos
import net.minecraft.util.EnumFacing
import net.minecraft.util.MathHelper
import net.minecraft.util.MovingObjectPosition
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Block placement helpers for Scaffold: rotation search against a target face plus the small
 * input queries the module needs.
 */
object ScaffoldUtils {

    private val mc: Minecraft = Minecraft.getMinecraft()

    enum class Precision(val offsetYaw: Float) {
        Low(40.0f),
        Medium(20.0f),
        High(5.0f),
        VeryHigh(1.5f);

        fun getOffsetPitch(pitch: Float): Float = when {
            pitch > 75.0f -> 1.0f
            pitch > 60.0f -> 2.0f
            else -> 5.0f
        }
    }

    private fun rayTraceBlocks(range: Double, yaw: Float, pitch: Float): MovingObjectPosition? {
        val from = mc.thePlayer.getPositionEyes(1.0f)
        val dir = RotationUtils.getVectorForRotation(Rotation(yaw, pitch))
        val to = from.addVector(dir.xCoord * range, dir.yCoord * range, dir.zCoord * range)
        return mc.theWorld.rayTraceBlocks(from, to, false, false, false)
    }

    @JvmStatic
    fun rayTraceBlock(pos: BlockPos, facing: EnumFacing?, range: Double, yaw: Float, pitch: Float): MovingObjectPosition? {
        val hit = rayTraceBlocks(range, yaw, pitch) ?: return null
        if (hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return null
        if (!samePos(hit.blockPos, pos)) return null
        if (facing != null && hit.sideHit != facing) return null
        return hit
    }

    /**
     * Sweeps yaw and pitch looking for a rotation that lands on [pos] through [facing], keeping the
     * one closest to [airYaw] (or the player's own yaw when [playerYaw] is set).
     */
    @JvmStatic
    fun searchBlockRotation(
        pos: BlockPos,
        facing: EnumFacing?,
        offset: Float,
        precision: Precision,
        airYaw: Float,
        playerYaw: Boolean
    ): FloatArray? {
        var bestYaw = 0f
        var bestPitch = 0f
        val base = if (playerYaw) mc.thePlayer.rotationYaw
        else if (mc.thePlayer.onGround) movementAngle() else airYaw
        val from = base + offset
        val to = base + 170.0f
        val reach = mc.playerController.blockReachDistance
        var best = 360f

        var yaw = from
        while (yaw <= to) {
            val y = yaw + randomOffset()
            var pitch = 90f
            while (pitch > 30f) {
                val p = MathHelper.clamp_float(pitch + randomOffset(), -90f, 90f)
                val hit = rayTraceBlocks(reach.toDouble(), y, p)
                if (hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                    && (facing == null || hit.sideHit == facing)
                ) {
                    val hitPos = hit.blockPos
                    if (samePos(hitPos, pos)
                        && awayFromEdge((hit.hitVec.yCoord - hitPos.y).toFloat())
                        && awayFromEdge((hit.hitVec.xCoord - hitPos.x).toFloat())
                        && awayFromEdge((hit.hitVec.zCoord - hitPos.z).toFloat())
                    ) {
                        val diff = abs(base - y)
                        if (diff < best) {
                            best = diff
                            bestYaw = y
                            bestPitch = p
                        }
                    }
                }
                pitch -= precision.getOffsetPitch(pitch)
            }
            yaw += precision.offsetYaw
        }

        if (best == 360f) return null
        if (playerYaw && best > 70f) return null
        return floatArrayOf(bestYaw, bestPitch)
    }

    /** Rejects hit points sitting right on a block edge, where placement would be ambiguous. */
    private fun awayFromEdge(f: Float): Boolean = f == 0f || f == 1f || f > 0.06f && f < 0.94f

    @JvmStatic
    fun fixSensitivity(yaw: Float, pitch: Float, lastYaw: Float, lastPitch: Float): FloatArray {
        val step = mc.gameSettings.mouseSensitivity * 0.6f + 0.2f
        val d = (step * step * step).toDouble() * 1.2
        val dy = (Math.round((yaw - lastYaw) / d) * d).toFloat()
        val dp = (Math.round((pitch - lastPitch) / d) * d).toFloat()
        return floatArrayOf(lastYaw + dy, clampPitch(lastPitch + dp))
    }

    private fun clampPitch(pitch: Float): Float = MathHelper.clamp_float(pitch, -90f, 90f)

    @JvmStatic
    fun randomOffset(): Float = (Math.random() - 0.5).toFloat()

    @JvmStatic
    fun forwardInput(): Float {
        val settings = mc.gameSettings
        var f = 0f
        if (settings.keyBindForward.isKeyDown) f += 1f
        if (settings.keyBindBack.isKeyDown) f -= 1f
        return f
    }

    @JvmStatic
    fun strafeInput(): Float {
        val settings = mc.gameSettings
        var f = 0f
        if (settings.keyBindLeft.isKeyDown) f += 1f
        if (settings.keyBindRight.isKeyDown) f -= 1f
        return f
    }

    private fun inputAngle(): Double =
        (Math.toDegrees(atan2(strafeInput().toDouble(), -forwardInput().toDouble())) + 360.0) % 360.0

    @JvmStatic
    fun movementAngle(): Float = mc.thePlayer.rotationYaw + inputAngle().toFloat()

    @JvmStatic
    fun forwardHeld(): Boolean = forwardInput() > 0f

    @JvmStatic
    fun isDiagonal(): Boolean {
        val f = abs(mc.thePlayer.rotationYaw % 90f)
        return f > 10f && f < 80f || forwardInput() != 0f && strafeInput() != 0f
    }

    @JvmStatic
    fun isMoving(): Boolean = forwardInput() != 0f || strafeInput() != 0f

    @JvmStatic
    fun jumpKeyDown(): Boolean = mc.gameSettings.keyBindJump.isKeyDown

    @JvmStatic
    fun speedLevel(): Int {
        val effect = mc.thePlayer.getActivePotionEffect(Potion.moveSpeed) ?: return 0
        return effect.amplifier + 1
    }

    @JvmStatic
    fun perSpeedLevel(value: Double): Double = speedLevel() * value

    @JvmStatic
    fun below(offset: Double): BlockPos =
        BlockPos(mc.thePlayer.posX, mc.thePlayer.posY - offset, mc.thePlayer.posZ)

    private fun samePos(a: BlockPos, b: BlockPos): Boolean =
        a == b || a.x == b.x && a.y == b.y && a.z == b.z

    @JvmStatic
    fun canPlaceAgainst(pos: BlockPos, placed: Map<BlockPos, Long>, sincePlace: Long): Boolean {
        if (placed.isNotEmpty() && !placed.containsKey(pos) && sincePlace < 250L) {
            for (p in placed.keys) {
                if (mc.thePlayer.getDistanceSq(p) < 12.0) return false
            }
        }
        val block = BlockUtils.getBlock(pos)
        return block != null && !BlockUtils.isReplaceable(pos) && !isInteractable(block)
    }

    private fun isInteractable(block: Block?): Boolean {
        if (block == null) return false
        if (block.hasTileEntity() && block.material.isSolid
            && block !is BlockFence && block !is BlockFenceGate
        ) {
            return true
        }
        if (block == Blocks.bed || block == Blocks.lever) return true
        if (block is BlockTrapDoor || block is BlockFence || block is BlockFenceGate) return true
        return block is BlockDoor && block != Blocks.iron_door
    }

    @JvmStatic
    fun swing(packetOnly: Boolean) {
        if (packetOnly) {
            mc.thePlayer.sendQueue.addToSendQueue(C0APacketAnimation())
        } else {
            mc.thePlayer.swingItem()
        }
    }
}
