package org.oxygen.module.modules.world

import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.MoveEvent
import org.oxygen.event.events.Render3DEvent
import org.oxygen.event.events.UpdateEvent
import org.oxygen.injection.mixins.IPlayerControllerMP
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.setting.BooleanValue
import org.oxygen.module.setting.ItemSetting
import org.oxygen.module.setting.ItemType
import org.oxygen.module.setting.ModeValue
import org.oxygen.module.setting.NumberValue
import org.oxygen.utils.MoveUtils
import org.oxygen.utils.ScaffoldUtils
import org.oxygen.utils.block.BlockUtils
import org.oxygen.utils.render.RenderUtil
import org.oxygen.utils.rotation.Rotation
import org.oxygen.utils.rotation.RotationManager
import org.oxygen.utils.rotation.RotationPriority
import org.oxygen.utils.rotation.RotationUtil
import net.minecraft.block.Block
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.init.Blocks
import net.minecraft.item.Item
import net.minecraft.item.ItemBlock
import net.minecraft.item.ItemStack
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.BlockPos
import net.minecraft.util.EnumFacing
import net.minecraft.util.MathHelper
import net.minecraft.util.MovingObjectPosition
import net.minecraft.util.Vec3
import org.lwjgl.input.Keyboard
import org.lwjgl.opengl.GL11
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sign
import kotlin.math.sin

@ModuleInfo(name = "Scaffold", category = Category.World)
class Scaffold : Module() {

    private val rotationSetting by setting(
        ModeValue("Rotation", "Strict", arrayOf("None", "Strict", "Smooth", "Simple", "Lazy", "Offset"))
    )
    private val fastSetting by setting(
        ModeValue("FastScaffold", "Disabled", arrayOf("Disabled", "Vanilla", "Constant_A", "Constant_B", "Keep_Y_A"))
    )
    private val precisionSetting by setting(
        ModeValue("Precision", "High", arrayOf("Low", "Medium", "High", "VeryHigh"))
    )

    private val motion by setting(NumberValue("Motion", 1.0, 0.6, 1.2, 0.1))
    private val fastMotion by setting(NumberValue("FastMotion", 1.0, 0.6, 1.2, 0.1))

    private val autoSwap by setting(BooleanValue("AutoSwap", false))
    private val highlightBlocks by setting(BooleanValue("HighlightBlocks", true))
    private val safeWalk by setting(BooleanValue("SafeWalk", false))
    private val noSwing by setting(BooleanValue("NoSwing", true))
    private val rayCast by setting(BooleanValue("RayCast", true))

    private val towerMode by setting(ModeValue("Tower", "None", arrayOf("None", "Normal")))

    private val sprint by setting(BooleanValue("Sprint", true))
    private val sneak by setting(BooleanValue("Sneak", false))
    private val sneakAfter by setting(NumberValue("SneakTick", 1.0, 1.0, 10.0, 1.0))

    private val blackList = setting(
        ItemSetting(
            "BlockBlacklist", ItemType.BLOCK, blockStacks(
                Blocks.air, Blocks.water, Blocks.flowing_water, Blocks.lava, Blocks.flowing_lava,
                Blocks.enchanting_table, Blocks.carpet, Blocks.glass_pane, Blocks.stained_glass_pane,
                Blocks.iron_bars, Blocks.snow_layer, Blocks.ice, Blocks.packed_ice, Blocks.coal_ore,
                Blocks.diamond_ore, Blocks.emerald_ore, Blocks.chest, Blocks.trapped_chest, Blocks.torch,
                Blocks.anvil, Blocks.noteblock, Blocks.jukebox, Blocks.tnt, Blocks.gold_ore, Blocks.lapis_ore,
                Blocks.lit_redstone_ore, Blocks.quartz_ore, Blocks.redstone_ore,
                Blocks.wooden_pressure_plate, Blocks.stone_pressure_plate,
                Blocks.light_weighted_pressure_plate, Blocks.heavy_weighted_pressure_plate,
                Blocks.stone_button, Blocks.wooden_button, Blocks.lever, Blocks.tallgrass, Blocks.tripwire,
                Blocks.tripwire_hook, Blocks.rail, Blocks.waterlily, Blocks.red_flower, Blocks.red_mushroom,
                Blocks.brown_mushroom, Blocks.vine, Blocks.trapdoor, Blocks.yellow_flower, Blocks.ladder,
                Blocks.furnace, Blocks.sand, Blocks.gravel, Blocks.ender_chest, Blocks.cactus,
                Blocks.dispenser, Blocks.dropper, Blocks.crafting_table, Blocks.web, Blocks.pumpkin,
                Blocks.sapling, Blocks.cobblestone_wall, Blocks.oak_fence, Blocks.redstone_torch
            )
        )
    )

    private val placed = HashMap<BlockPos, Long>()
    private val scratch = BlockPos.MutableBlockPos()
    private val candidates = ArrayList<Vec3>()

    private var active = false
    private var placeThisTick = false
    private var keptY = -1
    private var searchMode = 0
    private var delayTicks = 0
    private var airBelowTicks = 0
    private var forcePlace = false
    private var placedAhead = false
    private var startTick = 0
    private var jumpTick = 0
    private var placedCount = 0
    private var sneakTicksLeft = 0
    private var smoothSnap = false

    private var fastState = 0
    private var fastTicks = 0
    private var fastEnabled = false
    private var fastStrafeSpeed = 0.0
    private var fastMotionMul = 1.0

    private var lastPlaced: BlockPos? = null
    private var aimYaw = 0f
    private var aimPitch = 100.0f
    private var aimVersion = 0
    private var aimPending = false
    private var rotationRequested = false
    private var curYaw = 0f
    private var curPitch = 0f
    private var restPitch = 86.0f
    private var smoothLimit = 35.0f
    private var yawOffset = 0.0
    private var placedAt = 0L
    private var groundTicks = 0L

    private var side = 0f
    private var sideJitter = 0f
    private var groundSide = 0f

    private var swapBackSlot = -1
    private var swappedTo = -1

    private var sneakForced = false
    private var sneakReleaseTicks = 0

    private var towerDownTime = 0L
    private var towerBelowOpen = false

    @EventTarget
    fun onUpdate(event: UpdateEvent) {
        if (!inGame) {
            return
        }
        val player = player ?: return
        if (player.onGround) {
            ++groundTicks
        } else {
            groundTicks = 0
        }
        placedAhead = false
        update()

        var wantSneak = false
        if (sneakTicksLeft > 0) {
            wantSneak = true
            --sneakTicksLeft
        }
        if (safeWalk) {
            wantSneak = wantSneak or safeWalkSneak()
        }
        applySneak(wantSneak)

        if (active && placeThisTick) {
            placeThisTick = false
            placeNow()
        }

        if (towerActive()) {
            towerTick()
        } else {
            towerDownTime = System.currentTimeMillis()
        }
        if (!rotationRequested) {
            requestRotation()
        }
    }

    @EventTarget
    fun onRender3D(event: Render3DEvent) {
        if (!inGame || placed.isEmpty()) {
            return
        }
        if (!highlightBlocks) {
            return
        }
        val now = System.currentTimeMillis()

        val wasBlend = GL11.glIsEnabled(GL11.GL_BLEND)
        val wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
        val wasTexture = GL11.glIsEnabled(GL11.GL_TEXTURE_2D)
        val wasLineSmooth = GL11.glIsEnabled(GL11.GL_LINE_SMOOTH)
        val wasLighting = GL11.glIsEnabled(GL11.GL_LIGHTING)
        val wasDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
        val wasLineWidth = GL11.glGetFloat(GL11.GL_LINE_WIDTH)

        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.disableTexture2D()
        GlStateManager.disableDepth()
        GlStateManager.depthMask(false)
        GlStateManager.disableLighting()
        GlStateManager.color(1f, 1f, 1f, 1f)
        GL11.glEnable(GL11.GL_LINE_SMOOTH)
        GL11.glHint(GL11.GL_LINE_SMOOTH_HINT, GL11.GL_NICEST)
        GL11.glLineWidth(2.0f)

        val rm = mc.renderManager
        val viewerX = rm.viewerPosX
        val viewerY = rm.viewerPosY
        val viewerZ = rm.viewerPosZ

        val iterator = placed.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val since = now - abs(entry.value)
            if (since >= HIGHLIGHT_MS) {
                iterator.remove()
                continue
            }
            val pos = entry.key
            val alpha = 1.0f - since.toFloat() / HIGHLIGHT_MS.toFloat()
            GlStateManager.color(1f, 1f, 1f, alpha)
            RenderUtil.drawOutlinedBoundingBox(
                AxisAlignedBB(
                    pos.x.toDouble() - viewerX,
                    pos.y.toDouble() - viewerY,
                    pos.z.toDouble() - viewerZ,
                    pos.x + 1.0 - viewerX,
                    pos.y + 1.0 - viewerY,
                    pos.z + 1.0 - viewerZ
                )
            )
        }

        GlStateManager.color(1f, 1f, 1f, 1f)
        GL11.glLineWidth(wasLineWidth)
        if (wasLighting) {
            GlStateManager.enableLighting()
        } else {
            GlStateManager.disableLighting()
        }
        if (wasLineSmooth) {
            GL11.glEnable(GL11.GL_LINE_SMOOTH)
        } else {
            GL11.glDisable(GL11.GL_LINE_SMOOTH)
        }
        GlStateManager.depthMask(wasDepthMask)
        if (wasDepth) {
            GlStateManager.enableDepth()
        } else {
            GlStateManager.disableDepth()
        }
        if (wasTexture) {
            GlStateManager.enableTexture2D()
        } else {
            GlStateManager.disableTexture2D()
        }
        if (wasBlend) {
            GlStateManager.enableBlend()
        } else {
            GlStateManager.disableBlend()
        }
    }

    @EventTarget
    fun onMove(event: MoveEvent) {
        if (!active) {
            return
        }
        val player = player ?: return
        val fastApplied = fastStrafeSpeed > 0.0 || fastMotionMul != 1.0
        if (fastStrafeSpeed > 0.0) {
            val rad = Math.toRadians(ScaffoldUtils.movementAngle().toDouble())
            val vx = -sin(rad) * fastStrafeSpeed
            val vz = cos(rad) * fastStrafeSpeed
            player.motionX = vx
            player.motionZ = vz
            event.x = vx
            event.z = vz
        }
        if (fastMotionMul != 1.0) {
            event.x = event.x * fastMotionMul
            event.z = event.z * fastMotionMul
        }
        fastStrafeSpeed = 0.0
        fastMotionMul = 1.0

        if (fastApplied || !player.onGround || !ScaffoldUtils.isMoving()) {
            return
        }

        var d = motion
        if (d == 1.0) {
            return
        }
        if (ScaffoldUtils.isDiagonal()) {
            d -= 0.02
        }
        if (player.ticksExisted - startTick <= 2) {
            d -= 0.05
        }
        event.x = event.x * d
        event.z = event.z * d
    }

    /** True while Scaffold is enabled and actively handling blocks in hand. */
    fun isBridging(): Boolean {
        return toggle && active
    }

    /** The block Scaffold would place right now: held block, or the auto-swap target. */
    val currentBlock: ItemStack?
        get() {
            val player = player ?: return null
            val held = player.heldItem
            if (isScaffoldBlock(held)) {
                return held
            }
            if (!autoSwap) {
                return null
            }
            val slot = findBlockSlot()
            return if (slot < 0) null else player.inventory.mainInventory[slot]
        }

    override fun onEnable() {
        val player = player ?: return
        curYaw = player.rotationYaw
        curPitch = player.rotationPitch
        swapBackSlot = -1
        swappedTo = -1
        placed.clear()
        keptY = -1
        active = false
        delayTicks = 0
        airBelowTicks = 0
        towerDownTime = System.currentTimeMillis()
    }

    override fun onDisable() {
        stop()
        if (mc.gameSettings != null) {
            applySneak(false)
        }
    }

    private fun safeWalkSneak(): Boolean {
        if (!active || !inGame) {
            return false
        }
        if (towerActive()) {
            sneakReleaseTicks = SNEAK_RELEASE_TICKS
            return false
        }
        val player = player ?: return false
        val canSneak = player.onGround &&
                !player.capabilities.isFlying &&
                !player.isInWater &&
                !player.isRiding &&
                ScaffoldUtils.isMoving()
        if (canSneak && willStepOff()) {
            if (placedAhead) {
                sneakReleaseTicks = 0
                return false
            }
            sneakReleaseTicks = 0
            return true
        }
        if (sneakForced && ++sneakReleaseTicks < SNEAK_RELEASE_TICKS) {
            return true
        }
        return false
    }

    private fun willStepOff(): Boolean {
        val player = player ?: return false
        val world = world ?: return false
        var dx = player.motionX * (if (sneakForced) 1.0 / 0.3 else 1.0)
        var dz = player.motionZ * (if (sneakForced) 1.0 / 0.3 else 1.0)
        val len = Math.sqrt(dx * dx + dz * dz)
        val step = max(0.3, len)
        if (len > 1.0e-4) {
            dx = dx / len * step
            dz = dz / len * step
        } else {
            dx = 0.0
            dz = 0.0
        }
        val nextX = player.posX + dx
        val nextZ = player.posZ + dz
        val belowY = MathHelper.floor_double(player.entityBoundingBox.minY - 0.01)
        val half = player.width.toDouble() / 2.0
        for (sx in -1..1 step 2) {
            for (sz in -1..1 step 2) {
                val x = MathHelper.floor_double(nextX + sx * half)
                val z = MathHelper.floor_double(nextZ + sz * half)
                if (world.getBlockState(scratch.set(x, belowY, z)).block.material.isSolid) {
                    return false
                }
            }
        }
        return true
    }

    private fun applySneak(wanted: Boolean) {
        if (wanted == sneakForced) {
            return
        }
        sneakForced = wanted
        val keyCode = mc.gameSettings.keyBindSneak.keyCode
        if (wanted) {
            mc.gameSettings.keyBindSneak.pressed = true
            sneakReleaseTicks = 0
        } else if (keyCode > 0) {
            mc.gameSettings.keyBindSneak.pressed = Keyboard.isKeyDown(keyCode)
        } else {
            mc.gameSettings.keyBindSneak.pressed = false
        }
    }

    private fun update() {
        placeThisTick = false
        rotationRequested = false
        towerBelowOpen = false
        val player = player
        if (currentScreen != null || player == null || !player.capabilities.allowEdit) {
            stop()
            return
        }

        if (autoSwap) {
            doAutoSwap()
        }

        val stack = player.heldItem
        if (!isScaffoldBlock(stack)) {
            if (!autoSwap || findBlockSlot() == -1) {
                stop()
            }
            return
        }

        if (!active) {
            startTick = player.ticksExisted
            restPitch = randomFloat(84.5f, 87.5f)
            yawOffset = ScaffoldUtils.randomOffset().toDouble()
            placedCount = 0
            delayTicks = 0
            active = true
        }
        active = true

        if (sprint && ScaffoldUtils.forwardHeld() && !player.isSneaking) {
            player.isSprinting = true
        }

        fastScaffoldTick()

        if (delayTicks > 0) {
            --delayTicks
            return
        }
        placeThisTick = true
    }

    private fun placeNow() {
        val player = player ?: return
        val stack = player.heldItem
        if (!isScaffoldBlock(stack)) {
            return
        }
        val below = ScaffoldUtils.below(1.0)
        airBelowTicks = if (BlockUtils.isReplaceable(below)) ++airBelowTicks else 0
        towerBelowOpen = airBelowTicks > 0

        forcePlace = false
        if (airBelowTicks <= 0 &&
            safeWalk &&
            !towerActive() &&
            player.onGround &&
            ScaffoldUtils.isMoving() &&
            willStepOff()
        ) {
            forcePlace = true
        }

        val now = System.currentTimeMillis()
        placed.values.removeAll { t -> now - abs(t) > HIGHLIGHT_MS }

        val pos = place(null, stack)
        forcePlace = false
        if (pos == null) {
            return
        }
        ++placedCount
        if (sneak && !towerActive()) {
            sneakTicksLeft = sneakAfter.toInt()
        }
    }

    private fun requestRotation(): Rotation? {
        rotationRequested = true
        if (!active) {
            return null
        }
        if (RotationManager.isActive()) {
            val rotation = RotationManager.getRotation()
            curYaw = rotation.yaw
            curPitch = rotation.pitch
        }
        val r = rotations(curYaw, curPitch) ?: return null
        curYaw = r[0]
        curPitch = r[1]
        val requested = Rotation(curYaw, curPitch)
        RotationManager.setRotations(
            requested,
            ROTATION_SPEED,
            null,
            RotationPriority.Highest,
            2
        )
        return requested
    }

    private fun place(last: BlockPos?, stack: ItemStack): BlockPos? {
        val target = search(last) ?: return null
        val facing = faceFor(target, null) ?: return null
        val against = target.offset(facing.opposite)

        if (airBelowTicks <= 0 && !forcePlace) {
            aimPending = false
            return null
        }

        val prevYaw = aimYaw
        val prevPitch = aimPitch

        val version = aimVersion
        val aimHit = aim(against, facing, -170.0f, curYaw)
        aimPending = aimVersion != version
        if (aimHit == null) {
            return null
        }

        when (rotationSetting) {
            "Simple" -> {
                val moveAngle = ScaffoldUtils.movementAngle()
                if (abs(moveAngle - aimYaw) < 100.0f) {
                    var diff = aimYaw - moveAngle
                    diff = (diff + 540.0f) % 360.0f - 180.0f
                    var step = 0.0f
                    if (abs(diff) >= 10.0f) {
                        step = max(-10.0f, Math.min(diff, 10.0f))
                    }
                    aimYaw = moveAngle + step
                    if (mc.thePlayer.onGround) {
                        aimPitch = 82.5f
                    }
                }
            }
            "Lazy" -> {
                if (prevPitch != 100.0f && ScaffoldUtils.rayTraceBlock(
                        against, null,
                        reachDistance(), prevYaw, prevPitch
                    ) != null
                ) {
                    aimYaw = prevYaw
                    aimPitch = prevPitch
                }
            }
        }

        val requested = requestRotation() ?: return null
        var hit = ScaffoldUtils.rayTraceBlock(
            against, facing, reachDistance(), requested.yaw, requested.pitch
        )
        if (hit == null) {
            val dyaw = abs(MathHelper.wrapAngleTo180_float(requested.yaw - aimYaw))
            val dpitch = abs(requested.pitch - aimPitch)
            if (dyaw > 2.0f || dpitch > 2.0f) {
                return null
            }
            hit = aimHit
        }

        val player = player ?: return null
        val world = world ?: return null
        val finalHit = hit
        val hitVec = finalHit.hitVec
        if (mc.playerController.onPlayerRightClick(
                player, world, stack, against, facing, clampCursor(hitVec, against)
            )
        ) {
            ScaffoldUtils.swing(noSwing)
            lastPlaced = target
            placedAt = System.currentTimeMillis()
            placed[target] = placedAt
            airBelowTicks = 0
            if (forcePlace) {
                placedAhead = true
            }
            return target
        }
        return null
    }

    private fun aim(pos: BlockPos, facing: EnumFacing, offset: Float, lastYaw: Float): MovingObjectPosition? {
        if (!rayCast) {
            val center = RotationUtil.getRotations(pos, facing) ?: return null
            aimYaw = center[0]
            aimPitch = center[1]
            ++aimVersion
            val point = Vec3(
                pos.x + 0.5 + facing.frontOffsetX * 0.5,
                pos.y + 0.5 + facing.frontOffsetY * 0.5,
                pos.z + 0.5 + facing.frontOffsetZ * 0.5
            )
            return MovingObjectPosition(MovingObjectPosition.MovingObjectType.BLOCK, point, facing, pos)
        }

        val r = ScaffoldUtils.searchBlockRotation(pos, facing, offset, precision(), lastYaw, false) ?: return null
        aimYaw = r[0]
        aimPitch = r[1]
        ++aimVersion

        if ("Smooth" == rotationSetting && lastPlaced != null && groundTicks <= 3) {
            smoothLimit = 35.0f + Math.random().toFloat()
            val diff = MathHelper.wrapAngleTo180_float(aimYaw - lastYaw)
            if (abs(diff) > smoothLimit) {
                return null
            }
        }

        return ScaffoldUtils.rayTraceBlock(pos, facing, reachDistance(), aimYaw, aimPitch)
    }

    private fun search(last: BlockPos?): BlockPos? {
        searchMode = 0
        val fast = fastSetting
        if (keptY != -1 && canFastScaffold(fast)) {
            if ("Keep_Y_A" == fast) {
                searchMode = 2
            }
        }
        return if (candidates(searchMode, keptY)) firstPlaceable(last) else null
    }

    private fun candidates(mode: Int, y: Int): Boolean {
        candidates.clear()
        val player = player ?: return false

        for (i in -5..5) {
            for (j in -5..5) {
                for (k in -3..-1) {
                    val by = MathHelper.floor_double(player.posY) + k
                    if (mode > 0 && by != y) {
                        continue
                    }
                    val px = player.posX + i
                    val pz = player.posZ + j
                    scratch.set(MathHelper.floor_double(px), by, MathHelper.floor_double(pz))
                    if (BlockUtils.isReplaceable(scratch)) {
                        continue
                    }
                    for (n in -1..1 step 2) {
                        when (mode) {
                            0 -> {
                                candidates.add(Vec3(px + n, by.toDouble(), pz))
                                candidates.add(Vec3(px, by.toDouble(), pz + n))
                                candidates.add(Vec3(px, (by + n).toDouble(), pz))
                            }
                            1 -> candidates.add(Vec3(px, (by + n).toDouble(), pz))
                            2 -> {
                                candidates.add(Vec3(px + n, by.toDouble(), pz))
                                candidates.add(Vec3(px, by.toDouble(), pz + n))
                            }
                        }
                    }
                }
            }
        }

        if (candidates.isEmpty()) {
            return false
        }

        val seen = HashSet<Long>(candidates.size * 2)
        val unique = ArrayList<Vec3>(candidates.size)
        for (vec in candidates) {
            val key = java.lang.Double.doubleToLongBits(vec.xCoord) xor
                    (java.lang.Double.doubleToLongBits(vec.yCoord) * 31L) xor
                    (java.lang.Double.doubleToLongBits(vec.zCoord) * 31L * 31L)
            if (seen.add(key)) {
                unique.add(vec)
            }
        }
        candidates.clear()
        candidates.addAll(unique)

        val x = player.posX
        val z = player.posZ
        var fy = player.posY - 1.0
        if (!player.onGround && !ScaffoldUtils.jumpKeyDown() && !canFastScaffold(fastSetting)) {
            fy -= 1.0
        }
        val feetY = fy

        var comparator = compareBy<Vec3> { p ->
            (p.xCoord - x) * (p.xCoord - x) + (p.yCoord - feetY) * (p.yCoord - feetY) +
                    (p.zCoord - z) * (p.zCoord - z)
        }

        if (forcePlace) {
            val footY = MathHelper.floor_double(player.posY) - 1
            candidates.removeAll { p ->
                abs(p.yCoord - footY) > 0.01 || abs(p.xCoord - x) > 2.05 || abs(p.zCoord - z) > 2.05
            }
            val rad = Math.toRadians(ScaffoldUtils.movementAngle().toDouble())
            val dirX = -sin(rad)
            val dirZ = cos(rad)
            comparator = compareBy<Vec3> { p ->
                -((p.xCoord - x) * dirX + (p.zCoord - z) * dirZ)
            }.thenBy { p ->
                (p.xCoord - x) * (p.xCoord - x) + (p.yCoord - feetY) * (p.yCoord - feetY) +
                        (p.zCoord - z) * (p.zCoord - z)
            }
        } else if (player.ticksExisted - startTick <= 3) {
            val yaw = player.rotationYaw * (Math.PI.toFloat() / 180)
            val dirX = -sin(yaw.toDouble())
            val dirZ = cos(yaw.toDouble())
            comparator = comparator.thenBy { p ->
                -((p.xCoord - x) * dirX + (p.zCoord - z) * dirZ)
            }
        }
        candidates.sortWith(comparator)
        return true
    }

    private fun firstPlaceable(last: BlockPos?): BlockPos? {
        for (vec in candidates) {
            scratch.set(
                MathHelper.floor_double(vec.xCoord),
                MathHelper.floor_double(vec.yCoord),
                MathHelper.floor_double(vec.zCoord)
            )
            if (!BlockUtils.isReplaceable(scratch) || faceFor(scratch, last) == null) {
                continue
            }
            return BlockPos(scratch)
        }
        return null
    }

    fun faceFor(pos: BlockPos, only: BlockPos?): EnumFacing? {
        val down = pos.down()
        if (canPlaceAgainst(down) && (only == null || down == only)) {
            return EnumFacing.UP
        }
        val dx = mc.thePlayer.posX - (pos.x + 0.5)
        val dz = mc.thePlayer.posZ - (pos.z + 0.5)
        val facing = if (abs(dx) > abs(dz)) {
            if (dx > 0.0) EnumFacing.EAST else EnumFacing.WEST
        } else {
            if (dz > 0.0) EnumFacing.SOUTH else EnumFacing.NORTH
        }
        val toward = pos.offset(facing)
        if (canPlaceAgainst(toward) && (only == null || toward == only)) {
            return facing.opposite
        }
        for (side in SIDES) {
            if (side == facing) {
                continue
            }
            val other = pos.offset(side)
            if (!canPlaceAgainst(other)) {
                continue
            }
            if (only != null && other != only) {
                continue
            }
            return side.opposite
        }
        return null
    }

    private fun canPlaceAgainst(pos: BlockPos): Boolean {
        return ScaffoldUtils.canPlaceAgainst(pos, placed, sincePlace())
    }

    private fun rotations(f: Float, f2: Float): FloatArray? {
        val mode = rotationSetting
        val player = player ?: return null
        if (!active || "None" == mode) {
            return null
        }

        if ("Offset" == mode) {
            val signed = Math.toDegrees(
                atan2((-ScaffoldUtils.strafeInput()).toDouble(), ScaffoldUtils.forwardInput().toDouble())
            ).toFloat()
            val raw = player.rotationYaw + signed
            val wrapped = (raw % 360.0f + 360.0f) % 360.0f
            val within = wrapped % 90.0f
            var target: Float
            if (!(within >= 80.0f) && !(within < 10.0f)) {
                target = if (within >= 10.0f && within < 45.0f) 45.0f else -45.0f
            } else {
                target = -45.0f
            }
            if (!player.onGround && groundSide != 0.0f) {
                target = groundSide
            } else {
                groundSide = target
            }
            if (target != side) {
                side = target
                sideJitter = (sign(target) * randomBetween(0.02, 0.08)).toFloat()
            }
            aimYaw = ScaffoldUtils.movementAngle() + (target + sideJitter)
        }

        val since = sincePlace()

        if ("Smooth" == mode && lastPlaced != null && groundTicks <= 3) {
            var yaw = aimYaw
            val pitch = aimPitch
            var limit = smoothLimit
            if (smoothSnap) {
                smoothSnap = false
                limit = 81.0f + randomFloat(-2.0f, 2.0f)
            }
            val diff = MathHelper.wrapAngleTo180_float(yaw - f)
            if (abs(diff) > limit) {
                yaw = f + (if (diff > 0.0f) limit else -limit)
            }
            return ScaffoldUtils.fixSensitivity(yaw, pitch, f, f2)
        }

        if (aimPitch != 100.0f && (aimPending || since < holdTime())) {
            var yaw = aimYaw
            var pitch = aimPitch
            if (since > 5L && ScaffoldUtils.isMoving() && Math.random() > 0.3) {
                yaw = (yaw.toDouble() + randomBetween(0.05, 0.5) * (if (Math.random() < 0.5) 1 else -1)).toFloat()
                pitch += ScaffoldUtils.randomOffset()
            }
            return ScaffoldUtils.fixSensitivity(yaw, pitch, f, f2)
        }

        if (aimPitch != 100.0f) {
            aimPitch = 100.0f
        }

        val n = player.ticksExisted - startTick
        var targetYaw = ScaffoldUtils.movementAngle()
        var targetPitch = if ("Simple" == mode) 82.5f else restPitch
        targetYaw += yawOffset.toFloat()
        targetPitch += ScaffoldUtils.randomOffset()

        if (n <= 2 && !player.onGround && player.ticksExisted - jumpTick > 3) {
            val target = search(null)
            if (target != null) {
                val facing = faceFor(target, null)
                if (facing != null && facing != EnumFacing.UP) {
                    val against = target.offset(facing.opposite)
                    val r = ScaffoldUtils.searchBlockRotation(against, facing, -170.0f, precision(), f, false)
                    if (r != null) {
                        targetYaw = r[0]
                        targetPitch = r[1]
                    }
                }
            }
        } else if ("Offset" == mode) {
            targetYaw = aimYaw
        }

        var yaw = targetYaw
        var pitch = targetPitch
        if (n <= 2) {
            var t = if (n != 0) (if (n != 2) 0.8f else 0.55f) else 0.3f
            t = (t.toDouble() + randomBetween(-0.02, 0.02)).toFloat()
            yaw = f + t * (targetYaw - f)
            pitch = f2 + t * (targetPitch - f2)
            if (abs(yaw - targetYaw) < 5.0f) {
                delayTicks = 0
            }
        }

        val r = ScaffoldUtils.fixSensitivity(yaw, pitch, f, f2)
        yaw = r[0]
        if (yaw != f) {
            pitch = r[1]
            yawOffset = ScaffoldUtils.randomOffset().toDouble()
        } else {
            pitch = f2
        }
        return floatArrayOf(yaw, pitch)
    }

    private fun holdTime(): Long {
        val player = player
        if (player?.isSprinting == true) {
            return 710L
        }
        if (!ScaffoldUtils.isMoving()) {
            return 460L
        }
        return 110L
    }

    private fun fastScaffoldTick() {
        val mode = fastSetting
        val player = player ?: return
        val moving = ScaffoldUtils.isMoving()
        val groundMoving = player.onGround && moving
        val can = canFastScaffold(mode)

        fastStrafeSpeed = 0.0
        fastMotionMul = 1.0

        if (!can) {
            if (fastEnabled) {
                fastEnabled = false
                fastState = 0
            }
            return
        }
        if (!fastEnabled) {
            fastEnabled = true
            fastState = 0
            fastTicks = player.ticksExisted
        }

        when (mode) {
            "Constant_A" -> {
                if (groundMoving) {
                    var d = 0.153 + ScaffoldUtils.perSpeedLevel(0.034)
                    if (ScaffoldUtils.speedLevel() == 0 && ScaffoldUtils.isDiagonal()) {
                        d *= 0.87
                    }
                    fastStrafeSpeed = d
                    fastMotionMul = fastMotion
                }
            }
            "Constant_B" -> {
                if (groundMoving) {
                    fastStrafeSpeed = 0.181
                    fastMotionMul = fastMotion
                }
            }
            "Keep_Y_A" -> {
                if (groundMoving) {
                    if (fastState != 2) {
                        var newY = false
                        if (player.ticksExisted - fastTicks > 10) {
                            keptY = floor(player.posY).toInt() - 1
                            newY = true
                        }
                        if (fastState == 0) {
                            val speed = if (!ScaffoldUtils.forwardHeld()) {
                                if (!newY) 0.545 else 0.54
                            } else {
                                if (!newY) 0.3 else 0.25
                            }
                            player.jump()
                            jumpTick = player.ticksExisted
                            fastStrafeSpeed = speed
                        }
                    } else {
                        fastState = 0
                    }
                    fastMotionMul = 0.95 * fastMotion
                }
            }
        }
    }

    private fun canFastScaffold(mode: String): Boolean {
        if (!active || "Disabled" == mode) {
            return false
        }
        if (ScaffoldUtils.jumpKeyDown()) {
            return false
        }
        val player = player ?: return false
        if (!ScaffoldUtils.isMoving() || player.isSneaking) {
            return false
        }
        return true
    }

    private fun towerActive(): Boolean {
        val player = player ?: return false
        return active &&
                "None" != towerMode &&
                ScaffoldUtils.jumpKeyDown() &&
                !player.capabilities.isFlying &&
                !player.isRiding
    }

    private fun towerTick() {
        if (!towerActive()) {
            return
        }
        if ("Normal" != towerMode) {
            return
        }
        val player = player ?: return
        if (MoveUtils.getJumpEffect() != 0) {
            return
        }
        if (!isScaffoldBlock(player.heldItem)) {
            return
        }
        if (player.isInWater || player.isInLava) {
            return
        }
        if (player.isSneaking) {
            return
        }
        val now = System.currentTimeMillis()
        if (player.onGround) {
            towerDownTime = now
            if (towerBelowOpen) {
                player.motionX = 0.0
                player.motionZ = 0.0
                player.motionY = 0.42
            }
            return
        }

        // 计时按空中时间累计；到点即下拉一次，不再被 towerBelowOpen 挡住，
        // 也不覆盖已经更快的下落速度。
        var pulledDown = false
        if (now - towerDownTime > TOWER_DOWN_INTERVAL_MS) {
            if (player.motionY > TOWER_DOWN_MOTION) {
                player.motionY = TOWER_DOWN_MOTION
            }
            towerDownTime = now
            pulledDown = true
        }

        if (towerBelowOpen) {
            player.motionX = 0.0
            player.motionZ = 0.0
            if (!pulledDown) {
                player.motionY = 0.42
            }
        }
    }

    private fun doAutoSwap() {
        val player = player ?: return
        if (isScaffoldBlock(player.heldItem)) {
            return
        }
        val slot = findBlockSlot()
        if (slot == -1) {
            return
        }
        if (swapBackSlot == -1) {
            swapBackSlot = player.inventory.currentItem
        }
        if (slot != player.inventory.currentItem) {
            player.inventory.currentItem = slot
            swappedTo = slot
            syncSlot()
        }
    }

    private fun syncSlot() {
        if (mc.playerController != null) {
            (mc.playerController as IPlayerControllerMP).`oxygen$syncCurrentPlayItem`()
        }
    }

    private fun findBlockSlot(): Int {
        val player = player ?: return -1
        for (i in 0 until 9) {
            val stack = player.inventory.mainInventory[i]
            if (isScaffoldBlock(stack)) {
                return i
            }
        }
        return -1
    }

    private fun isScaffoldBlock(stack: ItemStack?): Boolean {
        if (stack == null || stack.stackSize < 1) {
            return false
        }
        val item = stack.item as? ItemBlock ?: return false
        return !blackList.containsBlock(item.block)
    }

    private fun stop() {
        if (!active) {
            restoreSlot()
            return
        }
        active = false
        keptY = -1
        lastPlaced = null
        aimPitch = 100.0f
        aimPending = false
        fastEnabled = false
        fastState = 0
        fastStrafeSpeed = 0.0
        fastMotionMul = 1.0
        sneakTicksLeft = 0
        smoothSnap = false
        applySneak(false)
        restoreSlot()
    }

    private fun restoreSlot() {
        val player = player
        if (swapBackSlot != -1 && player != null && currentScreen == null &&
            player.inventory.currentItem == swappedTo
        ) {
            player.inventory.currentItem = swapBackSlot
            syncSlot()
        }
        swapBackSlot = -1
        swappedTo = -1
    }

    private fun sincePlace(): Long {
        return abs(System.currentTimeMillis() - placedAt)
    }

    private fun precision(): ScaffoldUtils.Precision {
        return when (precisionSetting) {
            "Low" -> ScaffoldUtils.Precision.Low
            "Medium" -> ScaffoldUtils.Precision.Medium
            "VeryHigh" -> ScaffoldUtils.Precision.VeryHigh
            else -> ScaffoldUtils.Precision.High
        }
    }

    private fun reachDistance(): Double = mc.playerController.blockReachDistance.toDouble()

    private companion object {
        private val SIDES = arrayOf(
            EnumFacing.EAST, EnumFacing.SOUTH, EnumFacing.NORTH, EnumFacing.WEST
        )

        private const val ROTATION_SPEED = 720.0

        private const val HIGHLIGHT_MS = 500L

        private const val SNEAK_RELEASE_TICKS = 2

        private const val TOWER_DOWN_INTERVAL_MS = 1500L
        private const val TOWER_DOWN_MOTION = -0.28

        private fun blockStacks(vararg blocks: Block): List<ItemStack> {
            val list = ArrayList<ItemStack>()
            for (block in blocks) {
                val item = Item.getItemFromBlock(block)
                if (item != null) {
                    list.add(ItemStack(item))
                }
            }
            return list
        }

        private fun clampCursor(hitVec: Vec3, against: BlockPos): Vec3 {
            return Vec3(
                clampCursorAxis(hitVec.xCoord - against.x.toDouble()) + against.x.toDouble(),
                clampCursorAxis(hitVec.yCoord - against.y.toDouble()) + against.y.toDouble(),
                clampCursorAxis(hitVec.zCoord - against.z.toDouble()) + against.z.toDouble()
            )
        }

        private fun clampCursorAxis(d: Double): Double {
            return if (d < 0.001) 0.001 else d.coerceAtMost(0.999)
        }

        private fun randomFloat(a: Float, b: Float): Float {
            return (a.toDouble() + (b - a).toDouble() * Math.random()).toFloat()
        }

        private fun randomBetween(a: Double, b: Double): Double {
            return a + (b - a) * Math.random()
        }
    }
}
