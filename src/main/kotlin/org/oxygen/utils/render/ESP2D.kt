package org.oxygen.utils.render

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import org.oxygen.Oxygen
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render3d.WorldToScreen
import org.oxygen.module.modules.render.ESP
import org.oxygen.utils.EntityUtils.isSelected
import java.awt.Color
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 2D ESP overlay (`ESP` module "2D" mode).
 *
 * `updatePositions` runs during `Render3DEvent` and projects the 8 corners of every living entity's
 * box with the cached [WorldToScreen] camera snapshot into `ScaledResolution` logical coordinates.
 * `renderBox` runs during `Render2DEvent`, converts those logical bounds into the 1920x1080 virtual
 * canvas and records frames/health bars/armor bars/durability labels on a reusable [Canvas2D].
 */
object ESP2D {

    /** entity -> [minX, minY, maxX, maxY] in ScaledResolution logical coordinates. */
    var entityConvertedPointsMap = HashMap<EntityLivingBase, DoubleArray>()

    private val canvas = Canvas2D()
    private val projected = FloatArray(3)

    private const val BOX_HALF = 0.36
    private const val BOX_BOTTOM = 0.05
    private const val BOX_TOP_PAD = 0.15

    private const val HP_TEXT_SIZE = 16
    private const val ARMOR_TEXT_SIZE = 12

    private const val HP_FRAME_ALPHA = 0x64000000
    private const val HP_FRAME_BORDER = 0x96000000.toInt()
    private const val ARMOR_FILL_BG = 0x641C9CB3
    private const val ARMOR_FILL_BAR = 0xFF4ECEE5.toInt()
    private const val FRAME_DARK = 0x96000000.toInt()
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun updatePositions(mc: Minecraft) {
        entityConvertedPointsMap.clear()
        val world = mc.theWorld ?: return
        val player = mc.thePlayer ?: return
        if (!WorldToScreen.valid) return
        val pTicks = mc.timer.renderPartialTicks.toDouble()
        for (entity in world.loadedEntityList) {
            if (entity !is EntityLivingBase || entity === player) continue
            val wx = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * pTicks
            val wy = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * pTicks
            val wz = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * pTicks
            val y0 = wy - BOX_BOTTOM
            val y1 = wy + entity.height + BOX_TOP_PAD

            var minX = Double.MAX_VALUE
            var minY = Double.MAX_VALUE
            var maxX = -Double.MAX_VALUE
            var maxY = -Double.MAX_VALUE
            var ok = true
            for (ix in 0..1) {
                val x = wx + if (ix == 0) -BOX_HALF else BOX_HALF
                for (iy in 0..1) {
                    val y = if (iy == 0) y0 else y1
                    for (iz in 0..1) {
                        val z = wz + if (iz == 0) -BOX_HALF else BOX_HALF
                        if (!WorldToScreen.projectWorldInto(x, y, z, projected)) {
                            ok = false
                            break
                        }
                        val depth = projected[2]
                        if (depth <= 0f || depth > 1f) {
                            ok = false
                            break
                        }
                        val sx = projected[0].toDouble()
                        val sy = projected[1].toDouble()
                        if (sx < minX) minX = sx
                        if (sx > maxX) maxX = sx
                        if (sy < minY) minY = sy
                        if (sy > maxY) maxY = sy
                    }
                    if (!ok) break
                }
                if (!ok) break
            }
            if (!ok) continue
            // Very close entities whose box top leaves the viewport are skipped (legacy guard).
            if (player.getDistanceToEntity(entity) < 2.5 && minY < 0.0) continue
            entityConvertedPointsMap[entity] = doubleArrayOf(minX, minY, maxX, maxY)
        }
    }

    fun renderBox(mc: Minecraft) {
        val esp = Oxygen.moduleManager.getModule(ESP::class.java) as? ESP ?: return
        val sr = ScaledResolution(mc)
        val t = VirtualCanvas.transform(sr)
        val sf = sr.scaleFactor.toFloat().coerceAtLeast(1f)
        // Virtual units per physical pixel; legacy bars/frames are sized in display pixels.
        val px = 1f / (t.scale * sf)

        canvas.begin(sr)
        try {
            for ((entity, bounds) in entityConvertedPointsMap) {
                if (!entity.isEntityAlive || !isSelected(entity, false)) continue
                val x = (bounds[0].toFloat() - t.originX) / t.scale
                val y = (bounds[1].toFloat() - t.originY) / t.scale
                val endX = (bounds[2].toFloat() - t.originX) / t.scale
                val endY = (bounds[3].toFloat() - t.originY) / t.scale
                if (endX - x < 1f || endY - y < 1f) continue
                drawEntity(canvas, esp, entity, x, y, endX, endY, px)
            }
            canvas.flush()
        } finally {
            canvas.end()
        }
    }

    private fun drawEntity(
        canvas: Canvas2D, esp: ESP, entity: EntityLivingBase,
        x: Float, y: Float, endX: Float, endY: Float, px: Float
    ) {
        val w = endX - x
        val h = endY - y

        if (esp.box) {
            // coloured 1px inner frame + two dark through-wall frames (legacy offsets in physical px)
            canvas.outline(x + 0.5f * px, y + 0.5f * px, w - px, h - px, 0f, ESP.espColours.rgb, px)
            canvas.outline(x - 0.5f * px, y - 0.5f * px, w + px, h + px, 0f, FRAME_DARK, px)
            canvas.outline(x + 1.5f * px, y + 1.5f * px, w - 3f * px, h - 3f * px, 0f, FRAME_DARK, px)
        }

        if (esp.health) drawHealth(canvas, esp, entity, x, y, endY, px)
        if (esp.armor) drawArmor(canvas, esp, entity, endX, y, endY, px)
    }

    private fun drawHealth(canvas: Canvas2D, esp: ESP, entity: EntityLivingBase, x: Float, y: Float, endY: Float, px: Float) {
        val health = entity.health
        val maxHealth = entity.maxHealth
        val progress = if (maxHealth <= 0f) 0f else (health / maxHealth).coerceIn(0f, 1f)
        var color = if (health >= 0f) healthColor(progress) else Color.RED
        if (esp.healthColor.equals("static", true)) color = ESP.healthColors

        val barLeft = x - 6.5f * px
        val barRight = x - 2.5f * px
        val barTop = y - 0.5f * px
        val barBottom = endY
        if (barBottom - barTop <= 0f) return

        bordered(canvas, barLeft, barTop, barRight, barBottom, px, HP_FRAME_ALPHA, HP_FRAME_BORDER)
        val innerTop = barTop + px
        val innerBottom = barBottom - px
        if (innerBottom > innerTop) {
            val fillTop = innerBottom - (innerBottom - innerTop) * progress
            fill(canvas, barLeft + px, fillTop, barRight - px, innerBottom, color.rgb)
            if (barBottom - barTop > 50f * px) {
                for (i in 1..9) {
                    val tickY = innerTop + (innerBottom - innerTop) * (i / 10f)
                    fill(canvas, barLeft, tickY, barRight, tickY + px, BLACK)
                }
            }
        }
    }

    private fun drawArmor(canvas: Canvas2D, esp: ESP, entity: EntityLivingBase, endX: Float, y: Float, endY: Float, px: Float) {
        val segH = (endY - y) / 4f
        if (segH <= 2f * px) return
        val left = endX + 1f * px
        val right = endX + 6f * px
        for (slot in 4 downTo 1) {
            val stack: ItemStack = entity.getEquipmentInSlot(slot) ?: continue
            val index = 4 - slot
            val top = y + segH * index
            val bottom = top + segH
            bordered(canvas, left, top, right, bottom, px, ARMOR_FILL_BG, WHITE)
            val maxDamage = stack.maxDamage
            if (maxDamage <= 0) continue
            val percent = (1.0 - stack.itemDamage.toDouble() / maxDamage.toDouble()).coerceIn(0.0, 1.0)
            val innerTop = top + px
            val innerBottom = bottom - px
            if (innerBottom > innerTop) {
                val fillTop = innerBottom - (innerBottom - innerTop) * percent.toFloat()
                fill(canvas, left + px, fillTop, right - px, innerBottom, ARMOR_FILL_BAR)
            }
            if (esp.tags) {
                shadowedText(canvas, right + 2f * px, (top + bottom) * 0.5f, (maxDamage - stack.itemDamage).toString(), ARMOR_TEXT_SIZE)
            }
        }
    }

    private fun shadowedText(canvas: Canvas2D, x: Float, y: Float, text: String, size: Int, color: Int = WHITE) {
        canvas.text(x, y, text, size, color, shadow = true)
    }

    private fun fill(canvas: Canvas2D, x0: Float, y0: Float, x1: Float, y1: Float, argb: Int) {
        val l = min(x0, x1)
        val t = min(y0, y1)
        val w = abs(x1 - x0)
        val h = abs(y1 - y0)
        if (w <= 0f || h <= 0f || (argb ushr 24) == 0) return
        canvas.rect(l, t, w, h, argb)
    }

    private fun bordered(
        canvas: Canvas2D, x0: Float, y0: Float, x1: Float, y1: Float,
        thickness: Float, internal: Int, border: Int
    ) {
        val l = min(x0, x1)
        val t = min(y0, y1)
        val w = abs(x1 - x0)
        val h = abs(y1 - y0)
        if (w <= 0f || h <= 0f) return
        if ((internal ushr 24) != 0 && w > thickness * 2f && h > thickness * 2f) {
            canvas.rect(l + thickness, t + thickness, w - thickness * 2f, h - thickness * 2f, internal)
        }
        if ((border ushr 24) != 0) {
            canvas.outline(l, t, w, h, 0f, border, thickness)
        }
    }

    /** Red (0%) -> yellow (50%) -> green (100%) continuous health palette. */
    private fun healthColor(progress: Float): Color {
        val p = progress.coerceIn(0f, 1f)
        return if (p <= 0.5f) lerpColor(Color.RED, Color.YELLOW, p / 0.5f)
        else lerpColor(Color.YELLOW, Color.GREEN, (p - 0.5f) / 0.5f)
    }

    private fun lerpColor(a: Color, b: Color, t: Float): Color {
        val r = (a.red + (b.red - a.red) * t).roundToInt().coerceIn(0, 255)
        val g = (a.green + (b.green - a.green) * t).roundToInt().coerceIn(0, 255)
        val bl = (a.blue + (b.blue - a.blue) * t).roundToInt().coerceIn(0, 255)
        return Color(r, g, bl).brighter()
    }

    fun convertTo2D(x: Double, y: Double, z: Double): DoubleArray? = convertTo2D2(x, y, z)

    /** Projects a camera-relative point into [WorldToScreen] scaled logical coords + depth. */
    fun convertTo2D2(x: Double, y: Double, z: Double): DoubleArray? {
        if (!WorldToScreen.valid) return null
        if (!WorldToScreen.projectCameraRelInto(x, y, z, projected)) return null
        val depth = projected[2]
        if (depth <= 0f || depth > 1f) return null
        return doubleArrayOf(projected[0].toDouble(), projected[1].toDouble(), depth.toDouble())
    }

    /** Diagnostics for gates: last [renderBox] Canvas2D stats. */
    fun stats(): org.oxygen.graphics.render2d.Render2DStats = canvas.renderer.stats

    fun statsSummary(): String = canvas.renderer.stats.summary()
}
