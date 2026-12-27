package org.oxygen.utils

import net.minecraft.block.material.Material
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.entity.RenderItem
import net.minecraft.client.renderer.texture.TextureMap
import net.minecraft.client.resources.model.IBakedModel
import net.minecraft.entity.Entity
import net.minecraft.entity.item.EntityItem
import net.minecraft.item.ItemStack
import net.minecraft.util.BlockPos
import org.lwjgl.opengl.GL11
import java.util.Random
import kotlin.math.abs

/**
 * Item drop rendering with physics-style rotation, used by the ItemPhysic module through
 * `MixinRenderEntityItem`, which cancels the vanilla renderer and calls [doRenderItemPhysic].
 */
object ClientPhysic {

    private val mc: Minecraft = Minecraft.getMinecraft()

    private val random = Random()

    private val renderItem: RenderItem = mc.renderItem

    private var tick = 0L

    private var rotation = 0.0

    @JvmStatic
    fun doRenderItemPhysic(
        entity: Entity,
        x: Double,
        y: Double,
        z: Double,
        entityYaw: Float,
        partialTicks: Float
    ) {
        val item = entity as EntityItem
        val stack: ItemStack = item.entityItem
        if (stack.item == null) return

        rotation = if (mc.inGameHasFocus) (System.nanoTime() - tick) / 3000000.0 else 0.0
        random.setSeed(187L)

        var restoreMipmap = false
        if (TextureMap.locationBlocksTexture != null) {
            val engine = mc.renderManager.renderEngine
            engine.bindTexture(TextureMap.locationBlocksTexture)
            engine.getTexture(TextureMap.locationBlocksTexture).setBlurMipmap(false, false)
            restoreMipmap = true
        }

        GlStateManager.enableRescaleNormal()
        GlStateManager.alphaFunc(516, 0.1f)
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.pushMatrix()

        val model: IBakedModel = renderItem.itemModelMesher.getItemModel(stack)
        val layers = setupItemTransform(item, x, y - 0.1f, z, partialTicks, model)

        if (item.rotationPitch > 360f) {
            item.rotationPitch = 0f
        }

        val pos = BlockPos(item)
        if (item.onGround) {
            // Settle onto the nearest flat orientation instead of spinning freely on the ground.
            val pitch = item.rotationPitch
            if (pitch != 0f && pitch != 90f && pitch != 180f && pitch != 270f) {
                val to0 = abs(pitch)
                val to90 = abs(pitch - 90f)
                val to180 = abs(pitch - 180f)
                val to270 = abs(pitch - 270f)
                val delta = rotation.toFloat()
                when {
                    to0 <= to90 && to0 <= to180 && to0 <= to270 ->
                        item.rotationPitch = if (pitch < 0f) pitch + delta else pitch - delta
                    to90 < to0 && to90 <= to180 && to90 <= to270 ->
                        item.rotationPitch = if (pitch - 90f < 0f) pitch + delta else pitch - delta
                    to180 < to90 && to180 < to0 && to180 <= to270 ->
                        item.rotationPitch = if (pitch - 180f < 0f) pitch + delta else pitch - delta
                    to270 < to90 && to270 < to180 && to270 < to0 ->
                        item.rotationPitch = if (pitch - 270f < 0f) pitch + delta else pitch - delta
                }
            }
        } else {
            // The original probed a block 0.2 above via BlockPos.add, but discarded the returned
            // position, so both materials below were read from the same spot. Keep that.
            val at = item.worldObj.getBlockState(pos).block.material
            val inWater = item.isInsideOfMaterial(Material.water) || item.isInWater
            // Floats spin slowly in water and tumble quickly in air.
            item.rotationPitch += if (inWater || at == Material.water) {
                (rotation / 4.0).toFloat()
            } else {
                (rotation * 2.0).toFloat()
            }
        }

        GL11.glRotatef(item.rotationYaw, 0f, 1f, 0f)
        GL11.glRotatef(item.rotationPitch + 90f, 1f, 0f, 0f)

        for (layer in 0 until layers) {
            if (model.isAmbientOcclusion) {
                GlStateManager.pushMatrix()
                GlStateManager.scale(0.7f, 0.7f, 0.7f)
                renderItem.renderItem(stack, model)
                GlStateManager.popMatrix()
            } else {
                GlStateManager.pushMatrix()
                if (layer > 0) {
                    GlStateManager.translate(0f, 0f, 0.046875f * layer)
                }
                renderItem.renderItem(stack, model)
                GlStateManager.popMatrix()
            }
        }

        GlStateManager.popMatrix()
        GlStateManager.disableRescaleNormal()
        GlStateManager.disableBlend()
        mc.renderManager.renderEngine.bindTexture(TextureMap.locationBlocksTexture)
        if (restoreMipmap) {
            mc.renderManager.renderEngine
                .getTexture(TextureMap.locationBlocksTexture)
                .restoreLastBlurMipmap()
        }
    }

    /** Applies the shared item transform and returns how many stacked layers to draw. */
    private fun setupItemTransform(
        item: EntityItem,
        x: Double,
        y: Double,
        z: Double,
        partialTicks: Float,
        model: IBakedModel
    ): Int {
        val stack = item.entityItem
        if (stack.item == null) return 0

        val ambientOcclusion = model.isAmbientOcclusion
        val count = getModelCount(stack)

        GlStateManager.translate(x.toFloat(), y.toFloat() + 0.25f, z.toFloat())
        if (ambientOcclusion || mc.renderManager.renderEngine != null && mc.gameSettings.fancyGraphics) {
            GlStateManager.rotate(0f, 0f, 1f, 0f)
        }
        if (!ambientOcclusion) {
            GlStateManager.translate(0f, 0f, -0.046875f * (count - 1) * 0.5f)
        }
        GlStateManager.color(1f, 1f, 1f, 1f)
        return count
    }

    private fun getModelCount(stack: ItemStack): Int = when {
        stack.animationsToGo > 48 -> 5
        stack.animationsToGo > 32 -> 4
        stack.animationsToGo > 16 -> 3
        stack.animationsToGo > 1 -> 2
        else -> 1
    }
}
