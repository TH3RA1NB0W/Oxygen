package org.oxygen.module.modules.combat

import org.oxygen.utils.MinecraftWrapper

import org.oxygen.Oxygen
import org.oxygen.annotations.EventTarget
import org.oxygen.event.events.*
import org.oxygen.graphics.render3d.WorldRenderer3D
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo
import org.oxygen.utils.EntityUtils
import org.oxygen.utils.PlayerUtils
import org.oxygen.utils.extensions.getDistanceToEntityBox
import org.oxygen.utils.render.ColorUtils
import org.oxygen.utils.rotation.RotationManager
import org.oxygen.utils.rotation.Rotation
import org.oxygen.utils.rotation.RotationPriority
import org.oxygen.utils.inventory.SilentHotbar
import org.oxygen.utils.rotation.RotationUtils
import org.oxygen.utils.timer.DelayTimer
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.item.ItemSword
import net.minecraft.network.play.client.C02PacketUseEntity
import net.minecraft.network.play.client.C07PacketPlayerDigging
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement
import net.minecraft.util.BlockPos
import net.minecraft.util.EnumFacing
import net.minecraft.util.MovingObjectPosition
import net.minecraft.util.Vec3
import org.lwjgl.opengl.GL11
import org.oxygen.module.modules.client.Notification
import java.awt.Color
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.collections.LinkedHashMap
import kotlin.math.cos
import kotlin.math.atan2
import kotlin.math.sqrt
import kotlin.math.sin

@ModuleInfo(name = "KillAura", category = Category.Combat)
class KillAura: Module() {

    private val aps by numberSetting("APS", 10.0, 1.0, 20.0, 1.0)
    private val fov by numberSetting("FOV", 180.0, 10.0, 360.0, 10.0)
    private val range by numberSetting("Range", 3.0, 1.0, 8.0, 0.1)
    private val scanRange by numberSetting("ScanRange", 0.5, 0.0, 4.0, 0.1)
    private val rangeSprintReduction by numberSetting("RangeSprintReduction", 0.0, 0.0, 0.4, 0.05)
    private val switchDelay by numberSetting("SwitchDelay", 1000.0, 1.0, 2000.0, 100.0)
    private val minTurnSpeed by numberSetting("MinTurnSpeed", 80.0, 1.0, 180.0, 1.0)
    private val maxTurnSpeed by numberSetting("MaxTurnSpeed", 180.0, 1.0, 180.0, 1.0)
    private val holdTicks by numberSetting("HoldTicks", 1.0, 1.0, 20.0, 1.0)
    private val hurtTime by numberSetting("HurtTime", 10.0, 0.0, 20.0, 1.0)
    private val hitDelayTicks by numberSetting("HitDelayTicks", 0.0, 0.0, 5.0, 1.0)
    private val raycastCheck by booleanSetting("Raycast", true)
    private val hitThroughBlocks by booleanSetting("HitThroughBlocks", false)
    private val prediction by booleanSetting("Prediction", true)
    private val missCooldown by booleanSetting("MissCooldown", true)
    private val attackMode by modeSetting("Attack", "Switch", arrayOf("Switch", "Single", "Multi"))
    private val multiTargets by numberSetting("MultiTargets", 3.0, 0.0, 10.0, 1.0, visible = { attackMode.equals("Multi", true) })
    private val priority by modeSetting("Priority", "Distance", arrayOf("Distance", "Health", "Fov", "Armor", "HurtTime"))
    private val autoblock by booleanSetting("AutoBlock", true)
    private val interactBlock by booleanSetting("InteractBlock", true, visible = { autoblock })
    private val unblockMode by modeSetting("UnblockMode", "Stop", arrayOf("Stop", "Dual"), visible = { autoblock })
    private val blockOnlyStill by booleanSetting("BlockOnlyStill", false)
    private val scaffoldPass by booleanSetting("ScaffoldPass", false)
    private val esp by booleanSetting("ESP", true)
    private val espColor by modeSetting("ESPColor", "White", arrayOf("White", "Blue", "Purple", "Red", "Green", "Custom"))
    private val customEspColor by colorSetting("CustomESPColor", Color.WHITE.rgb,
        visible = {
            espColor.equals("custom", true)
        },
        onChanged = { value ->
            espColorList["Custom"] = Color(value, true)
        })
    private val autoDisable by booleanSetting("AutoDisable", true)

    companion object {
        @JvmStatic
        var target: EntityLivingBase? = null
        @JvmStatic
        var blocking = false

        private const val BLOCK_REFRESH_MS = 1000.0

        private const val SWITCH_TARGETS = 4

        private const val AURA_PERIOD_MS = 1800L
        private const val AURA_RADIUS = 0.6f
        private const val AURA_BAND_HEIGHT = 0.45f
        private const val AURA_RING_STEP_DEG = 15
        private const val AURA_RING_WIDTH = 2.2f
    }

    private val switchTimer = DelayTimer()
    private val delayTimer = DelayTimer()
    private val blockRefreshTimer = DelayTimer()
    private val targets = CopyOnWriteArrayList<EntityLivingBase>()

    /** Entities already hit in the current switch cycle; cleared once the list is exhausted. */
    private val prevTargetEntities = LinkedHashSet<Int>()

    private var runTimeTicks = 0
    private var lastClickTick = -100
    private var lastMissTick = -100
    private var lastClickType: MovingObjectPosition.MovingObjectType? = null

    private var blockSlot = -1
    private var blockItem: ItemStack? = null

    private var rotatedThisTick = false

    override fun onEnable() {
        this.prevTargetEntities.clear()
        this.runTimeTicks = 0
        this.lastClickTick = -100
        this.lastMissTick = -100
        this.lastClickType = null
        if (player != null) SilentHotbar.resetSlot(this, true)
        super.onEnable()
    }

    override fun onDisable() {
        this.prevTargetEntities.clear()
        target = null
        this.targets.clear()
        RotationManager.release()
        val currentPlayer = player
        if (currentPlayer != null) {
            currentPlayer.itemInUseCount = 0
            // C07 释放服务端格挡；Dual 可能把服务端槽位留在副剑上，resetSlot 会顺便把 C09 同步回
            // 客户端真实槽位（SilentHotbar 是唯一记账入口，避免 vanilla sync 察觉不到错位）。
            sendReleaseUseItem()
            SilentHotbar.resetSlot(this, true)
            blocking = false
        }
        super.onDisable()
    }

    @EventTarget
    fun onUpdate(event: MotionEvent) {
        displayName = attackMode
        if (event.motionType != MotionEvent.MotionType.PRE) return
        if (Oxygen.moduleManager.getModule("Scaffold")!!.toggle && scaffoldPass) {
            Notification.info("KillAura", "检测到Scaffold开启，已自动关闭")
            this.toggle = false
            return
        }

        runTimeTicks++
        loadTargets()

        target = selectTarget()

        rotatedThisTick = if (target != null) {
            updateRotation(target!!)
        } else {
            targets.clear()
            prevTargetEntities.clear()
            false
        }

        val attacked = rotatedThisTick && target != null && doAttack()
        if (attacked && attackMode.equals("Switch", true) && switchTimer.hasPassed(switchDelay)) {
            prevTargetEntities.add(target!!.entityId)
            switchTimer.reset()
        }
        updateBlock(target != null, attacked)
    }

    /**
     * Picks the entity to rotate to. Switch mode walks the priority-sorted list and skips
     * entities already hit in this cycle, so the index cannot drift when the list is re-sorted.
     */
    private fun selectTarget(): EntityLivingBase? {
        if (targets.isEmpty()) return null

        val pool: List<EntityLivingBase> = if (attackMode.equals("Switch", true)) {
            val fresh = targets.filter { it.entityId !in prevTargetEntities }
            fresh.ifEmpty {
                prevTargetEntities.clear()
                targets.toList()
            }
        } else {
            targets.toList()
        }

        val reach = attackRange()
        return pool.firstOrNull { mc.thePlayer.getDistanceToEntityBox(it) <= reach }
            ?: pool.firstOrNull()
    }

    @EventTarget
    fun onWorldChange(event: WorldChangeEvent) {
        if (this.autoDisable) {
            toggle = false
        }
    }

    @EventTarget
    fun onRender3D(event: Render3DEvent) {
        val victim = target ?: return
        if (!esp || victim.isDead || victim.health <= 0f) {
            return
        }
        renderAuraEsp(victim, event.partialTicks)
    }

    private fun renderAuraEsp(victim: EntityLivingBase, partialTicks: Float) {
        val phase = (System.currentTimeMillis() % AURA_PERIOD_MS).toDouble() / AURA_PERIOD_MS
        val rising = phase <= 0.5
        val t = if (rising) phase * 2.0 else 1.0 - phase * 2.0 % 1.0
        val wave = sin(t * Math.PI)
        val bandHeight = (AURA_BAND_HEIGHT * wave).toFloat()
        val lift = ((victim.height + 0.4f) * t).toFloat()

        val rm = mc.renderManager
        val x = victim.lastTickPosX + (victim.posX - victim.lastTickPosX) * partialTicks - rm.viewerPosX
        val y = victim.lastTickPosY + (victim.posY - victim.lastTickPosY) * partialTicks - rm.viewerPosY
        val z = victim.lastTickPosZ + (victim.posZ - victim.lastTickPosZ) * partialTicks - rm.viewerPosZ
        val baseY = y + lift

        val alpha = (0.35 * wave * 250.0).coerceAtMost(1.0).toFloat()
        if (alpha <= 0.001f) {
            return
        }

        val color = espColorValue()
        val rgb = (color.red shl 16) or (color.green shl 8) or color.blue
        fun withAlpha(a: Float): Int =
            rgb or ((a.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24)

        val strip = WorldRenderer3D.mesh(GL11.GL_TRIANGLE_STRIP, depthTest = false)
        var deg = 0
        while (deg <= 360) {
            val angle = Math.toRadians(deg.toDouble())
            val vx = (x + sin(angle) * AURA_RADIUS).toFloat()
            val vz = (z + cos(angle) * AURA_RADIUS).toFloat()
            strip.vertex(vx, baseY.toFloat(), vz, withAlpha(if (rising) 0f else alpha))
            strip.vertex(vx, (baseY + bandHeight).toFloat(), vz, withAlpha(if (rising) alpha else 0f))
            deg += AURA_RING_STEP_DEG
        }

        val ringY = (if (rising) baseY + bandHeight else baseY).toFloat()
        val ring = WorldRenderer3D.mesh(GL11.GL_LINE_LOOP, depthTest = false, lineWidth = AURA_RING_WIDTH)
        var ringDeg = 0
        while (ringDeg < 360) {
            val angle = Math.toRadians(ringDeg.toDouble())
            ring.vertex(
                (x + sin(angle) * AURA_RADIUS).toFloat(),
                ringY,
                (z + cos(angle) * AURA_RADIUS).toFloat(),
                withAlpha(1f)
            )
            ringDeg += AURA_RING_STEP_DEG
        }
    }

    private val espColorList = LinkedHashMap(ColorUtils.defaultColors)

    private fun espColorValue(): Color {
        var color = espColorList[espColor]
        if (color == null) {
            color = Color(255, 255, 255)
        }
        return color
    }

    private fun updateBlock(hasTarget: Boolean, attacked: Boolean) {
        val player = mc.thePlayer
        val held = player.heldItem
        val sword = held?.item is ItemSword
        val moving = player.movementInput.moveForward != 0f || player.movementInput.moveStrafe != 0f
                || PlayerUtils.MovementInput()
        val want = hasTarget && autoblock && sword
                && (!blockOnlyStill || !moving)

        if (!want) {
            if (blocking) stopBlocking()
            return
        }

        val lost = !blocking
                || blockSlot != player.inventory.currentItem
                || blockItem !== held
                || blockRefreshTimer.hasPassed(BLOCK_REFRESH_MS)

        if (attacked || lost) {
            doBlock(true)
            blockSlot = player.inventory.currentItem
            blockItem = held
            blockRefreshTimer.reset()
        }
    }

    private fun doBlock(setItemUseInCount: Boolean) {
        val player = mc.thePlayer
        if (setItemUseInCount) {
            player.itemInUseCount = player.heldItem.maxItemUseDuration
        }

        // Without an interact packet the server may not register the block at all.
        val victim = target
        if (interactBlock && victim != null && !victim.isDead) {
            val eye = player.getPositionEyes(1.0f)
            val rotation = if (RotationManager.isActive()) RotationManager.getLastRotation()
            else RotationManager.getRotation()
            val look = RotationUtils.getVectorForRotation(rotation)
            val reach = attackRange()
            val end = eye.addVector(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach)
            val hit = victim.entityBoundingBox.calculateIntercept(eye, end)
            if (hit != null) {
                mc.netHandler.addToSendQueue(C02PacketUseEntity(victim, hit.hitVec.subtract(victim.positionVector)))
                mc.netHandler.addToSendQueue(C02PacketUseEntity(victim, C02PacketUseEntity.Action.INTERACT))
            }
        }

        mc.netHandler.addToSendQueue(
            C08PacketPlayerBlockPlacement(BlockPos(-1, -1, -1), 255, player.heldItem, 0f, 0f, 0f)
        )
        blocking = true
    }

    /** Releases the server-side block with C07 and, in Dual mode, gives the hotbar slot back to the player. */
    private fun stopBlocking() {
        mc.thePlayer.itemInUseCount = 0
        sendReleaseUseItem()
        if (unblockMode.equals("Dual", true)) {
            SilentHotbar.resetSlot(this, true)
        }
        blocking = false
    }

    /**
     * Picks which sword to hold for the next Dual attack.
     *
     * Dual never swaps to an empty or non-sword slot: the C02 right after the C09 is resolved by
     * the server against whatever slot is currently held, so switching to an empty slot or an
     * unrelated item produced a weakened/bare-hand attack — that was the old Switch/Empty
     * "no damage" bug. Switching to the other sword keeps sword damage while still giving the
     * server a different `InventoryPlayer.getCurrentItem()` reference for `itemInUse`.
     *
     * Returns -1 if a second sword does not exist (caller falls back to C07).
     */
    private fun otherSwordSlot(): Int {
        val inventory = mc.thePlayer.inventory
        val current = SilentHotbar.currentSlot
        var best = -1
        var second = -1
        var bestScore = -1.0
        var secondScore = -1.0
        for (i in 0 until 9) {
            val stack = inventory.getStackInSlot(i) ?: continue
            if (stack.item !is ItemSword) continue
            val score = AutoSword.swordScore(stack)
            if (score > bestScore) {
                second = best
                secondScore = bestScore
                best = i
                bestScore = score
            } else if (score > secondScore) {
                second = i
                secondScore = score
            }
        }
        if (best < 0 || second < 0) return -1
        return if (best != current) best else second
    }

    private fun sendReleaseUseItem() {
        mc.netHandler.addToSendQueue(
            C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.RELEASE_USE_ITEM,
                BlockPos.ORIGIN,
                EnumFacing.DOWN
            )
        )
    }

    private fun hurtTimeOk(entity: EntityLivingBase): Boolean {
        return entity.hurtTime <= hurtTime.toInt()
    }

    private fun doAttack(): Boolean {
        val aps: Int = this.aps.toInt()
        val delayValue = 1000.0F / (aps + getRandomDoubleInRange(-1.0, 1.0))

        if (!this.delayTimer.hasPassed(delayValue) && !(aps == 15 && this.mc.thePlayer.ticksExisted % 3 == 0)) {
            return false
        }

        // Vanilla applies a 10 tick cool-down when a click misses, which caps a human at roughly
        // 10 CPS while missing. Keep the same ceiling instead of retrying every tick.
        if (missCooldown && runTimeTicks - lastMissTick <= 1) {
            return false
        }

        if (this.attackMode.equals("Multi", true)) {
            // targets is already priority-sorted, so taking the head keeps the best ones.
            val limit = multiTargets.toInt()
            val hittable = targets
                .filter { hurtTimeOk(it) && serverSideCanHit(it) }
                .let { if (limit > 0 && it.size > limit) it.subList(0, limit) else it }
            if (hittable.isEmpty()) {
                markMiss()
                return false
            }
            if (shouldDelayClick(MovingObjectPosition.MovingObjectType.ENTITY)) return false
            unBlockForAttack()
            hittable.forEach { attackEntity(it) }
            markClick(MovingObjectPosition.MovingObjectType.ENTITY)
            delayTimer.reset()
            return true
        }

        val t = target ?: return false
        if (!hurtTimeOk(t)) return false
        if (!serverSideCanHit(t)) {
            markMiss()
            return false
        }
        if (shouldDelayClick(MovingObjectPosition.MovingObjectType.ENTITY)) return false

        unBlockForAttack()
        attackEntity(t)
        markClick(MovingObjectPosition.MovingObjectType.ENTITY)
        delayTimer.reset()
        return true
    }

    private fun markMiss() {
        lastMissTick = runTimeTicks
    }

    private fun markClick(type: MovingObjectPosition.MovingObjectType) {
        lastClickType = type
        lastClickTick = runTimeTicks
    }

    /** Vanilla needs at least 1 tick of cool-down when the raycast object type changes. */
    private fun shouldDelayClick(type: MovingObjectPosition.MovingObjectType): Boolean {
        val ticks = hitDelayTicks.toInt()
        if (ticks <= 0) return false
        val last = lastClickType ?: return false
        return last != type && runTimeTicks - lastClickTick <= ticks
    }

    private fun unBlockForAttack() {
        if (!blocking) return
        val player = mc.thePlayer
        player.itemInUseCount = 0

        if (unblockMode.equals("Dual", true)) {
            val other = otherSwordSlot()
            if (other >= 0) {
                // Single C09 to the other sword: the server evaluates the C02 in this same tick
                // against that sword (not an empty/non-sword slot), and EntityPlayer.onUpdate sees
                // a different ItemStack reference, which clears itemInUse.
                SilentHotbar.selectSlotSilently(this, other, immediate = true, resetManually = true)
                blocking = false
                return
            }
        }

        stopBlocking()
    }

    /**
     * Server reach shrinks while sprinting, so subtract [rangeSprintReduction] before deciding
     * whether a hit can land.
     */
    private fun attackRange(): Double =
        (range - if (mc.thePlayer.isSprinting) rangeSprintReduction else 0.0).coerceAtLeast(0.1)

    private fun serverSideCanHit(entity: EntityLivingBase): Boolean {
        val dist = attackRange()
        if (mc.thePlayer.getDistanceToEntityBox(entity) > dist) return false
        if (!raycastCheck) return true
        val rotation = if (RotationManager.isActive()) RotationManager.getLastRotation() else RotationManager.getRotation()
        return raycast(rotation, dist) === entity
    }

    private fun attackEntity(entity: EntityLivingBase) {
        mc.thePlayer.swingItem()
        AttackEvent(entity).call()
        mc.thePlayer.sendQueue.addToSendQueue(C02PacketUseEntity(entity, C02PacketUseEntity.Action.ATTACK))
        val player = mc.thePlayer
        if (entity is EntityPlayer && player.isSprinting) {
            val keepSprint = KeepSprint.isActive()
            val factor = if (keepSprint) KeepSprint.motionAfterAttack(player.onGround) else 0.6
            player.motionX *= factor
            player.motionZ *= factor
            if (!keepSprint) {
                player.isSprinting = false
            }
        }
    }

    private fun updateRotation(entity: EntityLivingBase): Boolean {
        val dist = attackRange()
        val rotation = adaptiveAim(entity)
        if (raycastCheck && raycast(rotation, dist) !== entity) {
            return false
        }

        val speed = Math.random() * (maxTurnSpeed - minTurnSpeed) + minTurnSpeed
        val hold = holdTicks.toInt().coerceAtLeast(1)
        try {
            if (raycastCheck) {
                RotationManager.setRotations(
                    rotation,
                    speed,
                    { rot -> raycast(rot, dist) === entity },
                    RotationPriority.High,
                    hold
                )
            } else {
                RotationManager.setRotations(rotation, speed, RotationPriority.High, hold)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return true
    }

    private fun adaptiveAim(entity: EntityLivingBase): Rotation {
        val dist = attackRange()
        val normal = aimAt(entity)
        if (!raycastCheck || raycast(normal, dist) === entity) return normal

        val box = entity.entityBoundingBox
        val width = box.maxX - box.minX
        val height = box.maxY - box.minY
        val depth = box.maxZ - box.minZ
        val dx = if (prediction) entity.posX - entity.lastTickPosX else 0.0
        val dyOff = if (prediction) entity.posY - entity.lastTickPosY else 0.0
        val dz = if (prediction) entity.posZ - entity.lastTickPosZ else 0.0
        if (dx * dx + dz * dz > 16.0 || Math.abs(dyOff) > 4.0) {
            return normal
        }

        var yPercent = 1.0
        while (yPercent >= 0.0) {
            var xPercent = 1.0
            while (xPercent >= -0.5) {
                var zPercent = 1.0
                while (zPercent >= -0.5) {
                    val point = Vec3(
                        entity.posX + dx + width * xPercent,
                        entity.posY + dyOff + height * yPercent,
                        entity.posZ + dz + depth * zPercent
                    )
                    val candidate = rotationTo(point)
                    if (raycast(candidate, dist) === entity) return candidate
                    zPercent -= 0.5
                }
                xPercent -= 0.5
            }
            yPercent -= 0.25 + Math.random() * 0.1
        }
        return normal
    }

    private fun aimAt(entity: EntityLivingBase): Rotation {
        val box = entity.entityBoundingBox
        val player = mc.thePlayer
        var dx = if (prediction) entity.posX - entity.lastTickPosX else 0.0
        var dyOff = if (prediction) entity.posY - entity.lastTickPosY else 0.0
        var dz = if (prediction) entity.posZ - entity.lastTickPosZ else 0.0
        if (dx * dx + dz * dz > 16.0 || Math.abs(dyOff) > 4.0) {
            dx = 0.0; dyOff = 0.0; dz = 0.0
        }
        val px = entity.posX + dx
        val py = entity.posY + dyOff
        val pz = entity.posZ + dz
        val dy = (player.posY + player.eyeHeight - py)
            .coerceIn(0.0, (box.maxY - box.minY) * 0.9)
        return rotationTo(Vec3(px, py + dy, pz))
    }

    private fun rotationTo(point: Vec3): Rotation {
        val eye = mc.thePlayer.getPositionEyes(1.0f)
        val dx = point.xCoord - eye.xCoord
        val dy = point.yCoord - eye.yCoord
        val dz = point.zCoord - eye.zCoord
        val yaw = Math.toDegrees(atan2(dz, dx)) - 90.0
        val pitch = -Math.toDegrees(atan2(dy, sqrt(dx * dx + dz * dz)))
        return Rotation(yaw.toFloat(), pitch.toFloat())
    }

    private fun raycast(rotation: Rotation, range: Double): Entity? {
        val player = mc.thePlayer
        val world = this.world ?: return null
        val eye = player.getPositionEyes(1.0f)
        val look = RotationUtils.getVectorForRotation(rotation)
        val end = eye.addVector(look.xCoord * range, look.yCoord * range, look.zCoord * range)

        val blockHit = if (hitThroughBlocks) null else world.rayTraceBlocks(eye, end, false, true, false)
        var nearest = if (blockHit == null) range else minOf(range, eye.distanceTo(blockHit.hitVec))

        var hit: Entity? = null
        val search = player.entityBoundingBox
            .addCoord(look.xCoord * range, look.yCoord * range, look.zCoord * range)
            .expand(1.0, 1.0, 1.0)
        for (candidate in world.getEntitiesWithinAABBExcludingEntity(player, search)) {
            if (!candidate.canBeCollidedWith()) continue
            val border = candidate.getCollisionBorderSize().toDouble()
            val box = candidate.entityBoundingBox.expand(border, border, border)
            val distance = when {
                box.isVecInside(eye) -> 0.0
                else -> {
                    val intercept = box.calculateIntercept(eye, end) ?: continue
                    eye.distanceTo(intercept.hitVec)
                }
            }
            if (distance <= nearest) {
                nearest = distance
                hit = candidate
            }
        }
        return hit
    }

    private fun loadTargets() {
        val cache = ArrayList<EntityLivingBase>()
        val scanLimit = range + scanRange
        val f = fov

        for (ent in mc.theWorld.loadedEntityList) {
            if (ent !is EntityLivingBase || !EntityUtils.isSelected(ent, true)) {
                continue
            }

            val distance = mc.thePlayer.getDistanceToEntityBox(ent)
            if (distance > scanLimit) continue
            if (!hitThroughBlocks && distance > 3.0 && !mc.thePlayer.canEntityBeSeen(ent)) {
                continue
            }
            val entFov = RotationUtils.getRotationDifference(ent)
            if (f == 180.0 || entFov <= f) {
                cache.add(ent)
            }
        }

        // Sort the full candidate list before truncating, otherwise the priority mode only ever
        // reorders whichever entities happened to come first in loadedEntityList.
        cache.sortWith(priorityComparator())

        val size = when (attackMode) {
            "Switch" -> SWITCH_TARGETS
            "Multi" -> Int.MAX_VALUE
            else -> 1
        }
        if (cache.size > size) {
            cache.subList(size, cache.size).clear()
        }

        this.targets.clear()
        this.targets.addAll(cache)
    }

    /** Distance is always the tie-breaker so the order stays stable between ticks. */
    private fun priorityComparator(): Comparator<EntityLivingBase> {
        val player = mc.thePlayer
        return Comparator { a, b ->
            val primary = when (priority) {
                "Health" -> a.health.compareTo(b.health)
                "Fov" -> RotationUtils.getRotationDifference(a)
                    .compareTo(RotationUtils.getRotationDifference(b))
                "Armor" -> a.totalArmorValue.compareTo(b.totalArmorValue)
                "HurtTime" -> a.hurtTime.compareTo(b.hurtTime)
                else -> 0
            }
            if (primary != 0) {
                primary
            } else {
                player.getDistanceToEntityBox(a).compareTo(player.getDistanceToEntityBox(b))
            }
        }
    }

    private fun getRandomDoubleInRange(minDouble: Double, maxDouble: Double): Double {
        return if (minDouble >= maxDouble) minDouble else Random().nextDouble() * (maxDouble - minDouble) + minDouble
    }
}
