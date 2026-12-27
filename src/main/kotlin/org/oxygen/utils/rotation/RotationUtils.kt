package org.oxygen.utils.rotation

import org.oxygen.module.modules.client.Rotations
import org.oxygen.utils.RaycastUtils
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.entity.Entity
import net.minecraft.entity.passive.EntityPig
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.BlockPos
import net.minecraft.util.EnumFacing
import net.minecraft.util.MathHelper
import net.minecraft.util.Vec3
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Rotation helpers shared by the combat and movement modules.
 *
 * Only the members that actually have callers are public; everything else is private so the
 * surface stays small and the JIT can inline it.
 */
object RotationUtils {

    private val mc: Minecraft = Minecraft.getMinecraft()

    private val random = Random()

    /** Last rotation sent to the server. Read as a field from Java ([RaycastUtils]). */
    @JvmField
    var serverRotation: Rotation = Rotation(0f, 0f)

    private val x = random.nextDouble()
    private val y = random.nextDouble()
    private val z = random.nextDouble()

    /**
     * `EntityPig` is 0.9 tall and `EntityLivingBase.getEyeHeight()` is `height * 0.85`. The block
     * face rotation below used to go through a throwaway pig just to reuse the entity helper, so
     * the aim point ends up that much above the face centre. Probe it once off a real instance to
     * keep the produced angles identical without allocating a pig on every call.
     */
    private val probeEyeHeight: Float by lazy {
        runCatching { EntityPig(mc.theWorld).eyeHeight }.getOrDefault(0.9f * 0.85f)
    }

    /** Rotation towards the centre of a block face, used by Scaffold when ray casting is off. */
    @JvmStatic
    fun getRotations(pos: BlockPos, facing: EnumFacing): Rotation {
        val direction = facing.directionVec
        return rotationTo(
            pos.x + 0.5 + direction.x * 0.5,
            pos.y + 0.5 + direction.y * 0.5,
            pos.z + 0.5 + direction.z * 0.5,
            probeEyeHeight.toDouble()
        )
    }

    private fun rotationTo(x: Double, y: Double, z: Double, targetEyeHeight: Double): Rotation {
        val player = mc.thePlayer
        val diffX = x - player.posX
        val diffZ = z - player.posZ
        val diffY = y + targetEyeHeight - (player.posY + player.eyeHeight)
        val dist = MathHelper.sqrt_double(diffX * diffX + diffZ * diffZ).toDouble()
        val yaw = (Math.atan2(diffZ, diffX) * 180.0 / Math.PI).toFloat() - 90f
        val pitch = (-(Math.atan2(diffY, dist) * 180.0 / Math.PI)).toFloat()
        return Rotation(yaw, pitch)
    }

    @JvmStatic
    fun getVectorForRotation(rotation: Rotation): Vec3 {
        val yawCos = MathHelper.cos(-rotation.yaw * 0.017453292f - Math.PI.toFloat())
        val yawSin = MathHelper.sin(-rotation.yaw * 0.017453292f - Math.PI.toFloat())
        val pitchCos = -MathHelper.cos(-rotation.pitch * 0.017453292f)
        val pitchSin = MathHelper.sin(-rotation.pitch * 0.017453292f)
        return Vec3(
            (yawSin * pitchCos).toDouble(),
            pitchSin.toDouble(),
            (yawCos * pitchCos).toDouble()
        )
    }

    @JvmStatic
    fun getCenter(bb: AxisAlignedBB): Vec3 =
        Vec3(bb.minX + (bb.maxX - bb.minX) * 0.5, bb.minY + (bb.maxY - bb.minY) * 0.5, bb.minZ + (bb.maxZ - bb.minZ) * 0.5)

    /**
     * Eye position used as the ray origin. When [predict] is set the player's current motion is
     * added so the aim leads the target by one tick.
     */
    private fun eyePosition(predict: Boolean): Vec3 {
        val player: EntityPlayerSP = mc.thePlayer
        val eyes = Vec3(player.posX, player.entityBoundingBox.minY + player.eyeHeight, player.posZ)
        if (!predict) return eyes
        return if (player.onGround) {
            eyes.addVector(player.motionX, 0.0, player.motionZ)
        } else {
            eyes.addVector(player.motionX, player.motionY, player.motionZ)
        }
    }

    @JvmStatic
    fun toRotation(vec: Vec3, predict: Boolean): Rotation = toRotationFrom(eyePosition(predict), vec)

    private fun toRotationFrom(eyes: Vec3, vec: Vec3): Rotation {
        val diffX = vec.xCoord - eyes.xCoord
        val diffY = vec.yCoord - eyes.yCoord
        val diffZ = vec.zCoord - eyes.zCoord
        val yaw = MathHelper.wrapAngleTo180_float(Math.toDegrees(atan2(diffZ, diffX)).toFloat() - 90f)
        val pitch = MathHelper.wrapAngleTo180_float(
            (-Math.toDegrees(atan2(diffY, sqrt(diffX * diffX + diffZ * diffZ)))).toFloat()
        )
        return Rotation(yaw, pitch)
    }

    @JvmStatic
    fun getRotationDifference(entity: Entity): Double =
        getRotationDifference(toRotation(getCenter(entity.entityBoundingBox), true), Rotation(mc.thePlayer.rotationYaw, mc.thePlayer.rotationPitch))

    private fun getRotationDifference(a: Rotation, b: Rotation): Double =
        hypot(getAngleDifference(a.yaw, b.yaw).toDouble(), (a.pitch - b.pitch).toDouble())

    private fun getAngleDifference(a: Float, b: Float): Float = (((a - b) % 360f) + 540f) % 360f - 180f

    @JvmStatic
    fun limitAngleChange(currentRotation: Rotation, targetRotation: Rotation, turnSpeed: Float): Rotation {
        val yawDifference = getAngleDifference(targetRotation.yaw, currentRotation.yaw)
        val pitchDifference = getAngleDifference(targetRotation.pitch, currentRotation.pitch)
        return Rotation(
            currentRotation.yaw + yawDifference.coerceIn(-turnSpeed, turnSpeed),
            currentRotation.pitch + pitchDifference.coerceIn(-turnSpeed, turnSpeed)
        )
    }

    @JvmStatic
    fun isFaced(targetEntity: Entity, blockReachDistance: Double): Boolean =
        RaycastUtils.raycastEntity(blockReachDistance) { entity -> entity == targetEntity } != null

    private fun isVisible(vec3: Vec3): Boolean =
        mc.theWorld.rayTraceBlocks(eyePosition(false), vec3) == null

    /**
     * Samples the bounding box and returns the visible point whose rotation is closest to the
     * current one. The eye position and box extents are computed once instead of per sample, which
     * matters because this runs a few hundred iterations per call.
     */
    @JvmStatic
    fun searchCenter(
        bb: AxisAlignedBB,
        outborder: Boolean,
        randomized: Boolean,
        predict: Boolean,
        throughWalls: Boolean
    ): VecRotation? {
        val width = bb.maxX - bb.minX
        val height = bb.maxY - bb.minY
        val depth = bb.maxZ - bb.minZ

        if (outborder) {
            val vec3 = Vec3(
                bb.minX + width * (x * 0.3 + 1.0),
                bb.minY + height * (y * 0.3 + 1.0),
                bb.minZ + depth * (z * 0.3 + 1.0)
            )
            return VecRotation(vec3, toRotation(vec3, predict))
        }

        val eyes = eyePosition(predict)

        val randomVec = Vec3(
            bb.minX + width * (x * 0.8 + 0.2),
            bb.minY + height * (y * 0.8 + 0.2),
            bb.minZ + depth * (z * 0.8 + 0.2)
        )
        val reference = if (randomized) toRotationFrom(eyes, randomVec) else serverRotation

        var bestVec: Vec3? = null
        var bestRotation: Rotation? = null
        var bestDifference = Double.MAX_VALUE

        var xSearch = 0.15
        while (xSearch < 0.85) {
            var ySearch = 0.15
            while (ySearch < 1.0) {
                var zSearch = 0.15
                while (zSearch < 0.85) {
                    val vec3 = Vec3(
                        bb.minX + width * xSearch,
                        bb.minY + height * ySearch,
                        bb.minZ + depth * zSearch
                    )
                    if (throughWalls || isVisible(vec3)) {
                        val rotation = toRotationFrom(eyes, vec3)
                        val difference = getRotationDifference(rotation, reference)
                        if (difference < bestDifference) {
                            bestDifference = difference
                            bestVec = vec3
                            bestRotation = rotation
                        }
                    }
                    zSearch += 0.1
                }
                ySearch += 0.1
            }
            xSearch += 0.1
        }

        return if (bestVec != null && bestRotation != null) VecRotation(bestVec, bestRotation) else null
    }

    @JvmStatic
    fun getRotations(ent: Entity): Rotation =
        getRotationFromPosition(ent.posX, ent.posZ, ent.posY + ent.eyeHeight / 2.0f)

    private fun getRotationFromPosition(x: Double, z: Double, y: Double): Rotation {
        val player = mc.thePlayer
        val xDiff = x - player.posX
        val zDiff = z - player.posZ
        val yDiff = y - player.posY - 1.2
        val dist = MathHelper.sqrt_double(xDiff * xDiff + zDiff * zDiff).toDouble()
        val yaw = (Math.atan2(zDiff, xDiff) * 180.0 / Math.PI).toFloat() - 90f
        val pitch = (-Math.atan2(yDiff, dist) * 180.0 / Math.PI).toFloat()
        return Rotation(yaw, pitch)
    }

    @JvmStatic
    fun move(lastRotation: Rotation, targetRotation: Rotation, speed: Double): Rotation {
        if (speed == 0.0) return Rotation(0f, 0f)

        val deltaYaw = getAngleDifference(targetRotation.yaw, lastRotation.yaw).toDouble()
        val deltaPitch = (targetRotation.pitch - lastRotation.pitch).toDouble()

        val distance = hypot(deltaYaw, deltaPitch)
        if (!distance.isFinite() || distance < 1.0E-6) return Rotation(0f, 0f)

        val maxYaw = speed * abs(deltaYaw / distance)
        val maxPitch = speed * abs(deltaPitch / distance)

        return Rotation(
            MathHelper.clamp_double(deltaYaw, -maxYaw, maxYaw).toFloat(),
            MathHelper.clamp_double(deltaPitch, -maxPitch, maxPitch).toFloat()
        )
    }

    @JvmStatic
    fun smooth(targetRotation: Rotation, speed: Double): Rotation =
        smooth(RotationManager.getLastRotation(), targetRotation, speed)

    private fun smooth(lastRotation: Rotation, targetRotation: Rotation, speed: Double): Rotation {
        var yaw = targetRotation.yaw
        var pitch = targetRotation.pitch

        if (speed != 0.0) {
            val move = move(lastRotation, targetRotation, speed)
            yaw = lastRotation.yaw + move.yaw
            pitch = lastRotation.pitch + move.pitch

            val moving = abs(move.yaw) + abs(move.pitch) > 0.0001f
            val randomize = Rotations.randomize
            val previous = RotationManager.getLastRotation()
            val iterations = (Minecraft.getDebugFPS() / 20.0f + random.nextDouble() * 10.0).toInt()

            for (i in 1..iterations) {
                if (moving && randomize) {
                    yaw += ((random.nextDouble() - 0.5) / 1000.0).toFloat()
                    pitch -= (random.nextDouble() / 200.0).toFloat()
                }

                val fixed = applySensitivityPatch(Rotation(yaw, pitch), previous)
                yaw = fixed.yaw
                pitch = fixed.pitch
            }
        }

        return Rotation(yaw, MathHelper.clamp_float(pitch, -90f, 90f))
    }

    @JvmStatic
    fun applySensitivityPatch(rotation: Rotation, previousRotation: Rotation): Rotation {
        val mode = Rotations.fixedValue

        if (mode == "None") {
            return Rotation(rotation.yaw, MathHelper.clamp_float(rotation.pitch, -90f, 90f))
        }

        val sensitivity = mc.gameSettings.mouseSensitivity * (1.0 + random.nextDouble() / 1.0E7) * 0.6 + 0.2
        val multiplier = (sensitivity * sensitivity * sensitivity * 1.2).toFloat()

        val yaw: Float
        val pitch: Float
        if (mode == "Old") {
            yaw = rotation.yaw - rotation.yaw % multiplier
            pitch = rotation.pitch - rotation.pitch % multiplier
        } else {
            yaw = previousRotation.yaw + ((rotation.yaw - previousRotation.yaw) / multiplier).roundToInt() * multiplier
            pitch = previousRotation.pitch + ((rotation.pitch - previousRotation.pitch) / multiplier).roundToInt() * multiplier
        }

        return Rotation(yaw, MathHelper.clamp_float(pitch, -90f, 90f))
    }
}
