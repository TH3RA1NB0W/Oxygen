package org.oxygen.utils

import org.oxygen.utils.rotation.RotationUtils
import com.google.common.base.Predicate
import com.google.common.base.Predicates
import net.minecraft.client.Minecraft
import net.minecraft.entity.Entity
import net.minecraft.util.EntitySelectors
import net.minecraft.util.MathHelper
import net.minecraft.util.Vec3

/**
 * Entity ray casting against the rotation last sent to the server.
 *
 * Mirrors the vanilla `EntityRenderer` pick logic, including the riding-entity and
 * "eye inside the box" special cases, so a hit found here is a hit the server will accept.
 */
object RaycastUtils {

    private val mc: Minecraft = Minecraft.getMinecraft()

    fun interface EntityFilter {
        fun canRaycast(entity: Entity): Boolean
    }

    fun raycastEntity(range: Double, filter: EntityFilter): Entity? =
        raycastEntity(range, RotationUtils.serverRotation.yaw, RotationUtils.serverRotation.pitch, filter)

    private fun raycastEntity(range: Double, yaw: Float, pitch: Float, filter: EntityFilter): Entity? {
        if (!MinecraftWrapper.isInWorld) return null
        val viewEntity = mc.renderViewEntity ?: return null

        var reach = range
        val eyePosition = viewEntity.getPositionEyes(1f)

        val yawCos = MathHelper.cos(-yaw * 0.017453292f - Math.PI.toFloat())
        val yawSin = MathHelper.sin(-yaw * 0.017453292f - Math.PI.toFloat())
        val pitchCos = -MathHelper.cos(-pitch * 0.017453292f)
        val pitchSin = MathHelper.sin(-pitch * 0.017453292f)

        val look = Vec3(
            (yawSin * pitchCos).toDouble(),
            pitchSin.toDouble(),
            (yawCos * pitchCos).toDouble()
        )
        val end = eyePosition.addVector(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach)

        val searchBox = viewEntity.entityBoundingBox
            .addCoord(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach)
            .expand(1.0, 1.0, 1.0)

        // Guava annotates Predicate.apply's parameter as @Nullable, so Kotlin sees Entity? here.
        val candidates = mc.theWorld.getEntitiesInAABBexcluding(
            viewEntity,
            searchBox,
            Predicates.and<Entity>(
                EntitySelectors.NOT_SPECTATING,
                Predicate<Entity> { entity -> entity?.canBeCollidedWith() == true }
            )
        )

        var pointed: Entity? = null

        for (entity in candidates) {
            if (!filter.canRaycast(entity)) continue

            val border = entity.collisionBorderSize.toDouble()
            val box = entity.entityBoundingBox.expand(border, border, border)
            val intercept = box.calculateIntercept(eyePosition, end)

            if (box.isVecInside(eyePosition)) {
                if (reach >= 0.0) {
                    pointed = entity
                    reach = 0.0
                }
            } else if (intercept != null) {
                val eyeDistance = eyePosition.distanceTo(intercept.hitVec)
                if (eyeDistance < reach || reach == 0.0) {
                    if (entity == viewEntity.ridingEntity && !viewEntity.canRiderInteract()) {
                        if (reach == 0.0) pointed = entity
                    } else {
                        pointed = entity
                        reach = eyeDistance
                    }
                }
            }
        }

        return pointed
    }
}
