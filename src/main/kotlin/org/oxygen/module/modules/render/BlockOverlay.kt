package org.oxygen.module.modules.render

import org.oxygen.utils.MinecraftWrapper

import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.Render2DEvent
import org.oxygen.event.events.Render3DEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.graphics.core.ColorUtil
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render3d.WorldRenderer3D
import org.oxygen.gui.hud.HudSpace
import org.oxygen.utils.render.ColorUtils
import net.minecraft.block.Block
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.BlockPos
import net.minecraft.util.MovingObjectPosition
import net.minecraft.util.Vec3
import java.awt.Color
import kotlin.math.abs
import kotlin.math.exp

@ModuleInfo(name = "BlockOverlay", category = Category.Render)
class BlockOverlay : Module() {
    val blockColor = colorSetting("BlockColor", Color.WHITE.rgb, false)
    private val renderString by booleanSetting("RenderString", true)

    private companion object {
        const val HOLD_MS = 70f
        const val LINGER_MS = 90f
        const val MOVE_SPEED = 18f
        const val FADE_SPEED = 16f
    }

    private var target: BlockPos? = null
    private var candidate: BlockPos? = null
    private var holdTimer = 0f
    private var lingerTimer = 0f
    private var alpha = 0f

    private val bounds = FloatArray(6)
    private var boundsPlaced = false
    private var lastFrameNanos = 0L
    private val canvas = Canvas2D()

    override fun onEnable() = clear()
    override fun onDisable() = clear()

    private fun clear() {
        target = null
        candidate = null
        holdTimer = 0f
        lingerTimer = 0f
        alpha = 0f
        boundsPlaced = false
        lastFrameNanos = 0L
    }

    @EventTarget
    private fun onRender(event: Render2DEvent?) {
        if (!inGame) return
        if (!this.renderString || alpha <= 0.35f) return
        val pos = target ?: return
        val block = this.mc.theWorld.getBlockState(pos).block
        val id = Block.getIdFromBlock(block)
        val name = block.localizedName
        val suffix = " ID:$id"
        val sr = event?.sr ?: ScaledResolution(this.mc)
        val x = sr.scaledWidth / 2 + 10f
        val y = sr.scaledHeight / 2 + 2f
        val space = HudSpace(sr)
        val textPx = 18f
        val textH = space.textHeight(textPx)
        val nameW = space.textWidth(name, textPx)
        val suffixW = space.textWidth(suffix, textPx)
        val boxW = nameW + suffixW + 5f
        val boxH = textH + 1f

        canvas.begin(sr)
        try {
            canvas.rect(
                space.vx(x), space.vy(y), space.vs(boxW), space.vs(boxH),
                ColorUtil.withAlpha(ColorUtils.BLACK.color, 0.7f * alpha)
            )
            space.drawText(canvas, name, x + 2f, y + 1f, textPx, ColorUtils.WHITE.color)
            space.drawText(canvas, suffix, x + 2f + nameW, y + 1f, textPx, ColorUtils.GREY.color)
            canvas.flush()
        } finally {
            canvas.end()
        }
    }

    @EventTarget
    private fun onRender(event: Render3DEvent?) {
        if (!inGame) return
        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 1f / 60f
        else ((now - lastFrameNanos) / 1.0e9f).coerceIn(0f, 0.05f)
        lastFrameNanos = now

        updateTarget(event?.partialTicks ?: mc.timer.renderPartialTicks, dt)
        if (alpha <= 0.004f || !boundsPlaced) return

        val rm = mc.renderManager
        val x0 = bounds[0] - rm.viewerPosX
        val y0 = bounds[1] - rm.viewerPosY
        val z0 = bounds[2] - rm.viewerPosZ
        val x1 = bounds[3] - rm.viewerPosX
        val y1 = bounds[4] - rm.viewerPosY
        val z1 = bounds[5] - rm.viewerPosZ

        val color = blockColor.toAwtColor()
        val box = AxisAlignedBB(x0, y0, z0, x1, y1, z1)

        val rgb = (color.red shl 16) or (color.green shl 8) or color.blue
        WorldRenderer3D.filledBox(box, argb(rgb, 0.15f * alpha), false)
        WorldRenderer3D.outlinedBox(box, argb(rgb, alpha), 0.5f, false)
    }

    private fun argb(rgb: Int, alpha: Float): Int =
        (rgb and 0xFFFFFF) or ((alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24)

    private fun updateTarget(partialTicks: Float, dt: Float) {
        val raw = targetBlockPos(partialTicks)
        if (raw != null) {
            lingerTimer = 0f
            if (raw != target) {
                if (raw != candidate) {
                    candidate = raw
                    holdTimer = 0f
                }
                holdTimer += dt * 1000f
                if (target == null || holdTimer >= HOLD_MS) {
                    switchTarget(raw)
                }
            } else {
                candidate = null
                holdTimer = 0f
            }
        } else {
            candidate = null
            holdTimer = 0f
            if (target != null) {
                lingerTimer += dt * 1000f
                if (lingerTimer >= LINGER_MS) {
                    target = null
                }
            }
        }

        val t = target
        if (t != null && boundsPlaced) {
            val k = 1f - exp(-dt * MOVE_SPEED)
            val gx0 = t.x.toFloat()
            val gy0 = t.y.toFloat()
            val gz0 = t.z.toFloat()
            val gx1 = t.x + 1f
            val gy1 = t.y + 1f
            val gz1 = t.z + 1f
            bounds[0] += (gx0 - bounds[0]) * k
            bounds[1] += (gy0 - bounds[1]) * k
            bounds[2] += (gz0 - bounds[2]) * k
            bounds[3] += (gx1 - bounds[3]) * k
            bounds[4] += (gy1 - bounds[4]) * k
            bounds[5] += (gz1 - bounds[5]) * k
        }

        val active = target != null && lingerTimer == 0f
        val kf = 1f - exp(-dt * FADE_SPEED)
        alpha += ((if (active) 1f else 0f) - alpha) * kf
        if (target == null && alpha < 0.004f) {
            alpha = 0f
            boundsPlaced = false
        }
    }

    private fun switchTarget(next: BlockPos) {
        val old = target
        if (!boundsPlaced || old == null) {
            snapBounds(next)
        } else if (abs(next.x - old.x) + abs(next.y - old.y) + abs(next.z - old.z) > 4) {
            snapBounds(next)
        }
        target = next
        candidate = null
        holdTimer = 0f
        lingerTimer = 0f
    }

    private fun snapBounds(pos: BlockPos) {
        bounds[0] = pos.x.toFloat()
        bounds[1] = pos.y.toFloat()
        bounds[2] = pos.z.toFloat()
        bounds[3] = pos.x + 1f
        bounds[4] = pos.y + 1f
        bounds[5] = pos.z + 1f
        boundsPlaced = true
    }

    private fun targetBlockPos(partialTicks: Float): BlockPos? {
        val player = this.player ?: return null
        val world = this.world ?: return null
        val eye = player.getPositionEyes(partialTicks)
        val look = player.getLook(partialTicks)
        val reach = mc.playerController.blockReachDistance.toDouble()
        val end = Vec3(
            eye.xCoord + look.xCoord * reach,
            eye.yCoord + look.yCoord * reach,
            eye.zCoord + look.zCoord * reach
        )
        val hit = world.rayTraceBlocks(eye, end, false, false, true) ?: return null
        return if (hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) hit.blockPos else null
    }
}
