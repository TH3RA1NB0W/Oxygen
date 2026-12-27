package org.oxygen.module.modules.render

import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.Render3DEvent
import org.oxygen.graphics.render3d.WorldRenderer3D
import org.oxygen.injection.accessors.IEntityThrowable
import org.oxygen.module.Category
import org.oxygen.module.Module
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.item.EntityExpBottle
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.projectile.EntityPotion
import net.minecraft.entity.projectile.EntityThrowable
import net.minecraft.item.Item
import net.minecraft.item.ItemBow
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.MovingObjectPosition
import net.minecraft.util.Vec3
import org.lwjgl.opengl.GL11
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@ModuleInfo(name = "Projectiles", category = Category.Render)
class Projectiles : Module() {
    private var blockCollision: MovingObjectPosition? = null

    private val trackOthers by booleanSetting("TrackOthers", true)
    private val trajectoryColor by colorSetting("OtherColor", 0xCCFF5C5C.toInt(), true)
    private val predictTicks by numberSetting("PredictTicks", 120.0, 20.0, 300.0, 10.0)

    @EventTarget
    fun onRender(event: Render3DEvent) {
        drawSelfTrajectory()
        if (trackOthers) {
            drawOtherTrajectories(event)
        }
    }

    private fun drawOtherTrajectories(event: Render3DEvent) {
        val me = player ?: return
        val world = world ?: return
        val partial = event.partialTicks.toDouble()
        val viewerX = mc.renderManager.viewerPosX
        val viewerY = mc.renderManager.viewerPosY
        val viewerZ = mc.renderManager.viewerPosZ
        val maxTicks = predictTicks.toInt()
        val maxDistanceSq = 128.0 * 128.0

        val projectiles = ArrayList<EntityThrowable>()
        for (entity in world.loadedEntityList) {
            if (entity !is EntityThrowable || !entity.isEntityAlive) continue
            val thrower = entity.getThrower() ?: continue
            if (thrower === me || thrower !is EntityPlayer) continue
            if ((entity as IEntityThrowable).isInGroundThrowable()) continue
            if (entity.getDistanceSqToEntity(me) > maxDistanceSq) continue
            projectiles.add(entity)
        }
        if (projectiles.isEmpty()) return

        val lines = WorldRenderer3D.mesh(GL11.GL_LINES, depthTest = false, lineWidth = 2.0f)
        val color = trajectoryColor

        for (projectile in projectiles) {
            val thrower = projectile.getThrower()
            val candidates = ArrayList<Entity>()
            for (o in world.loadedEntityList) {
                if (o === projectile || o === thrower || o !is EntityLivingBase) continue
                if (o.canBeCollidedWith() && o.getDistanceSqToEntity(projectile) <= maxDistanceSq) {
                    candidates.add(o)
                }
            }
            val gravity = when (projectile) {
                is EntityPotion -> 0.05
                is EntityExpBottle -> 0.07
                else -> 0.03
            }
            var posX = projectile.lastTickPosX + (projectile.posX - projectile.lastTickPosX) * partial
            var posY = projectile.lastTickPosY + (projectile.posY - projectile.lastTickPosY) * partial
            var posZ = projectile.lastTickPosZ + (projectile.posZ - projectile.lastTickPosZ) * partial
            var motionX = projectile.motionX
            var motionY = projectile.motionY
            var motionZ = projectile.motionZ
            if (motionX * motionX + motionY * motionY + motionZ * motionZ < 1.0E-4) continue

            var prevX = posX - viewerX
            var prevY = posY - viewerY
            var prevZ = posZ - viewerZ
            var steps = 0
            while (steps < maxTicks) {
                steps++
                val nextX = posX + motionX
                val nextY = posY + motionY
                val nextZ = posZ + motionZ
                val start = Vec3(posX, posY, posZ)
                val end = Vec3(nextX, nextY, nextZ)
                var hitVec: Vec3? = null
                var bestDist = Double.MAX_VALUE
                val blockHit = world.rayTraceBlocks(start, end)
                if (blockHit != null) {
                    hitVec = blockHit.hitVec
                    bestDist = start.squareDistanceTo(blockHit.hitVec)
                }
                for (o in candidates) {
                    val intercept = o.entityBoundingBox.expand(0.3, 0.3, 0.3).calculateIntercept(start, end)
                    if (intercept != null) {
                        val dist = start.squareDistanceTo(intercept.hitVec)
                        if (dist < bestDist) {
                            bestDist = dist
                            hitVec = intercept.hitVec
                        }
                    }
                }
                if (hitVec != null) {
                    lines.lineSegment(
                        prevX.toFloat(), prevY.toFloat(), prevZ.toFloat(),
                        (hitVec.xCoord - viewerX).toFloat(),
                        (hitVec.yCoord - viewerY).toFloat(),
                        (hitVec.zCoord - viewerZ).toFloat(),
                        color
                    )
                    break
                }
                val curX = nextX - viewerX
                val curY = nextY - viewerY
                val curZ = nextZ - viewerZ
                lines.lineSegment(
                    prevX.toFloat(), prevY.toFloat(), prevZ.toFloat(),
                    curX.toFloat(), curY.toFloat(), curZ.toFloat(),
                    color
                )
                prevX = curX
                prevY = curY
                prevZ = curZ
                posX = nextX
                posY = nextY
                posZ = nextZ
                motionX *= 0.99
                motionY *= 0.99
                motionZ *= 0.99
                motionY -= gravity
                if (posY < -64.0) break
            }
        }
    }

    private fun drawSelfTrajectory() {
        val player = this.mc.thePlayer
        val stack = player.inventory.getCurrentItem() ?: return
        val item = Item.getIdFromItem(stack.item)
        if (item != 261 && item != 368 && item != 332 && item != 344) return

        val partial = this.mc.timer.renderPartialTicks.toDouble()
        var posX = (player.lastTickPosX
                + (player.posX - player.lastTickPosX) * partial
                - cos(Math.toRadians(player.rotationYaw.toDouble())) * 0.1599999964237213)
        var posY = (player.lastTickPosY
                + (player.posY - player.lastTickPosY) * partial + player.getEyeHeight().toDouble()) - 0.1
        var posZ = (player.lastTickPosZ
                + (player.posZ - player.lastTickPosZ) * partial
                - sin(Math.toRadians(player.rotationYaw.toDouble())) * 0.1599999964237213)
        val itemBow = (if (stack.item is ItemBow) 1.0f else 0.4f).toDouble()
        val yaw = Math.toRadians(player.rotationYaw.toDouble())
        val pitch = Math.toRadians(player.rotationPitch.toDouble())
        var trajectoryX = -sin(yaw) * cos(pitch) * itemBow
        var trajectoryY = -sin(pitch) * itemBow
        var trajectoryZ = cos(yaw) * cos(pitch) * itemBow
        val trajectory = sqrt(trajectoryX * trajectoryX + trajectoryY * trajectoryY + trajectoryZ * trajectoryZ)
        trajectoryX /= trajectory
        trajectoryY /= trajectory
        trajectoryZ /= trajectory
        if (stack.item is ItemBow) {
            var bowPower = (72000 - player.getItemInUseCount()).toFloat() / 20.0f
            bowPower = (bowPower * bowPower + bowPower * 2.0f) / 3.0f
            if (bowPower > 1.0f) {
                bowPower = 1.0f
            }
            bowPower *= 3.0f
            trajectoryX *= bowPower.toDouble()
            trajectoryY *= bowPower.toDouble()
            trajectoryZ *= bowPower.toDouble()
        } else {
            trajectoryX *= 1.5
            trajectoryY *= 1.5
            trajectoryZ *= 1.5
        }

        val lines = WorldRenderer3D.mesh(GL11.GL_LINES, depthTest = false, lineWidth = 2.0f)
        val green = 0x8000FF33.toInt()
        val red = 0x80FF0033.toInt()
        val rm = this.mc.renderManager
        val renderPosX = rm.renderPosX
        val renderPosY = rm.renderPosY
        val renderPosZ = rm.renderPosZ
        val gravity = if (stack.item is ItemBow) 0.05 else 0.03
        var hitEntity = false

        var prevX = posX - renderPosX
        var prevY = posY - renderPosY
        var prevZ = posZ - renderPosZ
        this.blockCollision = null
        for (i in 0..1999) {
            val curX = posX - renderPosX
            val curY = posY - renderPosY
            val curZ = posZ - renderPosZ
            if (i > 0) {
                lines.lineSegment(
                    prevX.toFloat(), prevY.toFloat(), prevZ.toFloat(),
                    curX.toFloat(), curY.toFloat(), curZ.toFloat(),
                    green
                )
            }
            prevX = curX
            prevY = curY
            prevZ = curZ
            posX += trajectoryX * 0.1
            posY += trajectoryY * 0.1
            posZ += trajectoryZ * 0.1
            trajectoryX *= 0.999
            trajectoryY *= 0.999
            trajectoryZ *= 0.999
            trajectoryY -= gravity * 0.1
            val vec = Vec3(player.posX, player.posY + player.getEyeHeight().toDouble(), player.posZ)
            this.blockCollision = this.mc.theWorld.rayTraceBlocks(vec, Vec3(posX, posY, posZ))

            for (o in this.mc.theWorld.getLoadedEntityList()) {
                if (o is EntityLivingBase && o !is EntityPlayerSP) {
                    val entityBoundingBox = o.entityBoundingBox.expand(0.3, 0.3, 0.3)
                    val entityCollision = entityBoundingBox.calculateIntercept(vec, Vec3(posX, posY, posZ))
                    if (entityCollision != null) {
                        hitEntity = true
                        this.blockCollision = entityCollision
                    }
                }
            }
            if (this.blockCollision != null) break
        }

        if (this.blockCollision != null) {
            val sideHit = this.blockCollision?.sideHit
            if (sideHit != null) {
                // The legacy immediate path translated to (renderX-0.5, renderY-0.5, renderZ-0.5) and rotated
                // the thin plate by 90 degrees around X (faces 2/3) or Z (faces 4/5); bake that into an AABB.
                val tx = posX - renderPosX - 0.5
                val ty = posY - renderPosY - 0.5
                val tz = posZ - renderPosZ - 0.5
                val box = when (sideHit.index) {
                    2, 3 -> AxisAlignedBB(tx, ty, tz + 0.45, tx + 1.0, ty + 1.0, tz + 0.5)
                    4, 5 -> AxisAlignedBB(tx + 0.45, ty, tz, tx + 0.5, ty + 1.0, tz + 1.0)
                    else -> AxisAlignedBB(tx, ty + 0.45, tz, tx + 1.0, ty + 0.5, tz + 1.0)
                }
                val color = if (hitEntity) red else green
                WorldRenderer3D.box(box, color, color, 2.0f, false)
            }
        }
    }
}
