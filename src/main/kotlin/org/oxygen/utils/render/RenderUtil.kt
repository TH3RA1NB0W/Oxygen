package org.oxygen.utils.render

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.ResourceLocation
import org.oxygen.event.events.Render3DEvent
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render3d.WorldRenderer3D
import java.awt.Color

/** Remaining legacy helpers: full-screen backdrop blit, entity ESP box bridge and alpha recoloring. */
object RenderUtil {

    private val imageCanvas = Canvas2D()

    @JvmStatic
    fun reAlpha(color: Int, alpha: Float): Int {
        try {
            val c = Color(color)
            val r = (1f / 255) * c.red
            val g = (1f / 255) * c.green
            val b = (1f / 255) * c.blue
            return Color(r, g, b, alpha).rgb
        } catch (e: Throwable) {
            e.printStackTrace()
        }
        return color
    }

    @JvmStatic
    fun renderImage(src: ResourceLocation, x: Int, y: Int, w: Int, h: Int) {
        val mc = Minecraft.getMinecraft()
        val sr = ScaledResolution(mc)
        val t = VirtualCanvas.transform(sr)
        val scale = t.scale
        if (scale <= 0f) return
        val textureId = try {
            mc.textureManager.bindTexture(src)
            mc.textureManager.getTexture(src)?.glTextureId ?: 0
        } catch (_: Throwable) {
            0
        }
        if (textureId == 0) return
        imageCanvas.begin(sr)
        try {
            imageCanvas.texture(
                (x - t.originX) / scale, (y - t.originY) / scale, w / scale, h / scale, 0f,
                0f, 0f, 1f, 1f, textureId, 0xFFFFFFFF.toInt()
            )
            imageCanvas.flush()
        } finally {
            imageCanvas.end()
        }
    }

    /** Computes the camera-relative bounding box and forwards the draw to [WorldRenderer3D]. */
    fun entityESPBox(e: Entity, color: Color, event: Render3DEvent) {
        val rm = Minecraft.getMinecraft().renderManager
        val posX = e.lastTickPosX + (e.posX - e.lastTickPosX) * event.partialTicks.toDouble() - rm.viewerPosX
        val posY = e.lastTickPosY + (e.posY - e.lastTickPosY) * event.partialTicks.toDouble() - rm.viewerPosY
        val posZ = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * event.partialTicks.toDouble() - rm.viewerPosZ
        var box = AxisAlignedBB.fromBounds(
            posX - e.width.toDouble(),
            posY,
            posZ - e.width.toDouble(),
            posX + e.width.toDouble(),
            posY + e.height.toDouble() + 0.2,
            posZ + e.width.toDouble()
        )
        if (e is EntityLivingBase) {
            box = AxisAlignedBB.fromBounds(
                posX - e.width.toDouble() + 0.2,
                posY,
                posZ - e.width.toDouble() + 0.2,
                posX + e.width.toDouble() - 0.2,
                posY + e.height.toDouble() + (if (e.isSneaking) 0.02 else 0.2),
                posZ + e.width.toDouble() - 0.2
            )
        }
        val argb = (color.rgb and 0xFFFFFF) or (0xFF shl 24)
        WorldRenderer3D.outlinedBox(box, argb, 1.0f, false)
    }
}
