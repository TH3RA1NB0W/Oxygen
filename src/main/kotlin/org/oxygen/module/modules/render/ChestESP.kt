package org.oxygen.module.modules.render

import org.oxygen.annotations.EventTarget
import org.oxygen.event.events.Render3DEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo
import org.oxygen.graphics.render3d.WorldRenderer3D
import org.oxygen.utils.render.RenderUtil
import net.minecraft.block.BlockChest
import net.minecraft.client.model.ModelChest
import net.minecraft.client.model.ModelLargeChest
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.tileentity.TileEntityChest
import net.minecraft.tileentity.TileEntityEnderChest
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.Vec3
import org.oxygen.utils.render.ColorUtils
import java.awt.Color

@ModuleInfo(name = "ChestESP", category = Category.Render)
class ChestESP : Module() {

    val modeValue by modeSetting("Mode", "Glow", arrayOf("2D", "Box", "Glow"))
    val enderChest by booleanSetting( "EnderChest", true)
    private var espColor = Color.WHITE
    private val customColor by colorSetting("CustomColor", Color.WHITE.rgb, allowAlpha = false,
        visible = {
            espColors.equals("custom", true)
        },
        onChanged = { value ->
            espColor = Color(value)
        })

    private val espColors by modeSetting("Color", "White", ColorUtils.defaultColors.keys.toTypedArray(),
        onChanged = { value -> run {
            if (!value.equals("custom", true)) {
                espColor = ColorUtils.defaultColors[value]
            }
        }})
    val glowOpacity by numberSetting("GlowOpacity", 100.0, 5.0, 100.0, 5.0, { modeValue.equals("Glow", true) })
    val glowRadius by numberSetting("GlowRadius", 5.0, 2.0, 16.0, 1.0, { modeValue.equals("Glow", true) })

    private val simpleChestModel = ModelChest()
    private val largeChestModel = ModelLargeChest()
    private val enderChestModel = ModelChest()

    @EventTarget
    private fun onEvent(e: Render3DEvent) {
        val world = mc.theWorld ?: return
        val mode = modeValue
        val is2D = mode.equals("2D", true)
        val isGlow = mode.equals("Glow", true)
        val rm = mc.renderManager
        val vx = rm.viewerPosX
        val vy = rm.viewerPosY
        val vz = rm.viewerPosZ

        val maxDist = mc.gameSettings.renderDistanceChunks * 16.0 + 16.0
        val maxDistSq = maxDist * maxDist
        for (tileEntity in world.loadedTileEntityList) {
            when (tileEntity) {
                is TileEntityChest -> {
                    val dx = tileEntity.pos.x + 0.5 - vx
                    val dz = tileEntity.pos.z + 0.5 - vz
                    if (dx * dx + dz * dz > maxDistSq) continue
                    if (is2D) {
                        drawESPOnStorage(
                            tileEntity,
                            tileEntity.pos.x.toDouble(), tileEntity.pos.y.toDouble(), tileEntity.pos.z.toDouble()
                        )
                    } else {
                        renderChestModel(tileEntity, e.partialTicks, isGlow)
                    }
                }
                is TileEntityEnderChest -> {
                    if (!enderChest) continue
                    val dx = tileEntity.pos.x + 0.5 - vx
                    val dz = tileEntity.pos.z + 0.5 - vz
                    if (dx * dx + dz * dz > maxDistSq) continue
                    if (!is2D) {
                        renderEnderChestModel(tileEntity, e.partialTicks, isGlow)
                    }
                }
            }
        }
    }

    private fun renderChestModel(te: TileEntityChest, partialTicks: Float, glow: Boolean) {
        if (!te.hasWorldObj()) return
        var meta = te.blockMetadata
        val block = te.blockType
        if (block is BlockChest && meta == 0) {
            block.checkForSurroundingChests(te.world, te.pos, te.world.getBlockState(te.pos))
            meta = te.blockMetadata
        }
        te.checkForAdjacentChests()
        if (te.adjacentChestZNeg != null || te.adjacentChestXNeg != null) return
        val isLarge = te.adjacentChestXPos != null || te.adjacentChestZPos != null
        val model = if (isLarge) largeChestModel else simpleChestModel
        val offsetX = if (meta == 2 && te.adjacentChestXPos != null) 1f else 0f
        val offsetZ = if (meta == 5 && te.adjacentChestZPos != null) -1f else 0f
        val lid = lidAngle(te.prevLidAngle, te.lidAngle, partialTicks)
        submitChestModel(model, te.pos.x, te.pos.y, te.pos.z, meta, offsetX, offsetZ, lid, glow)
    }

    private fun renderEnderChestModel(te: TileEntityEnderChest, partialTicks: Float, glow: Boolean) {
        if (!te.hasWorldObj()) return
        val lid = lidAngle(te.prevLidAngle, te.lidAngle, partialTicks)
        submitChestModel(enderChestModel, te.pos.x, te.pos.y, te.pos.z, te.blockMetadata, 0f, 0f, lid, glow)
    }

    private fun submitChestModel(
        model: ModelChest,
        blockX: Int, blockY: Int, blockZ: Int,
        meta: Int, offsetX: Float, offsetZ: Float,
        lidAngle: Float, glow: Boolean
    ) {
        val rm = mc.renderManager
        val x = blockX - rm.viewerPosX
        val y = blockY - rm.viewerPosY
        val z = blockZ - rm.viewerPosZ
        val body = Runnable {
            val prev = model.chestLid.rotateAngleX
            model.chestLid.rotateAngleX = lidAngle
            try {
                model.renderAll()
            } finally {
                model.chestLid.rotateAngleX = prev
            }
        }
        GlStateManager.pushMatrix()
        try {
            GlStateManager.color(1f, 1f, 1f, 1f)
            GlStateManager.translate(x.toFloat(), y.toFloat() + 1f, z.toFloat() + 1f)
            GlStateManager.scale(1f, -1f, -1f)
            GlStateManager.translate(0.5f, 0.5f, 0.5f)
            if (offsetX != 0f) GlStateManager.translate(offsetX, 0f, 0f)
            if (offsetZ != 0f) GlStateManager.translate(0f, 0f, offsetZ)
            GlStateManager.rotate(facingAngle(meta), 0f, 1f, 0f)
            GlStateManager.translate(-0.5f, -0.5f, -0.5f)
            if (glow) {
                WorldRenderer3D.glowModel(
                    espColor.rgb,
                    glowRadius.toFloat(),
                    glowOpacity.toFloat() / 100f,
                    body
                )
            } else {
                WorldRenderer3D.outlineModel(espColor.rgb, 3f, false, body)
            }
        } finally {
            GlStateManager.popMatrix()
        }
    }

    private fun facingAngle(meta: Int): Float = when (meta) {
        2 -> 180f
        4 -> 90f
        5 -> -90f
        else -> 0f
    }

    private fun lidAngle(prev: Float, current: Float, partialTicks: Float): Float {
        var f = prev + (current - prev) * partialTicks
        f = 1f - f
        f = 1f - f * f * f
        return -(f * Math.PI.toFloat() / 2f)
    }

    private fun drawESPOnStorage(chest: TileEntityChest, x: Double, y: Double, z: Double) {
        assert(!chest.isLocked)
        var vec: Vec3
        var vec2: Vec3
        if (chest.adjacentChestZNeg != null) {
            vec = Vec3(x + 0.0625, y, z - 0.9375)
            vec2 = Vec3(x + 0.9375, y + 0.875, z + 0.9375)
        } else if (chest.adjacentChestXNeg != null) {
            vec = Vec3(x + 0.9375, y, z + 0.0625)
            vec2 = Vec3(x - 0.9375, y + 0.875, z + 0.9375)
        } else if (chest.adjacentChestXPos == null && chest.adjacentChestZPos == null) {
            vec = Vec3(x + 0.0625, y, z + 0.0625)
            vec2 = Vec3(x + 0.9375, y + 0.875, z + 0.9375)
        } else {
            return
        }
        val rm = mc.renderManager
        val vx = rm.viewerPosX
        val vy = rm.viewerPosY
        val vz = rm.viewerPosZ
        val argb = if (chest.chestType == 1) {
            Color(0.7f, 0.1f, 0.1f, 0.5f).rgb
        } else {
            RenderUtil.reAlpha(espColor.rgb, 0.35f)
        }
        WorldRenderer3D.filledBox(
            AxisAlignedBB(
                vec.xCoord - vx, vec.yCoord - vy, vec.zCoord - vz,
                vec2.xCoord - vx, vec2.yCoord - vy, vec2.zCoord - vz
            ),
            argb,
            false
        )
    }
}
