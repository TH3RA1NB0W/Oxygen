package org.oxygen.module.modules.render

import org.oxygen.annotations.EventTarget
import org.oxygen.event.events.Render3DEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo
import org.oxygen.graphics.render3d.WorldRenderer3D
import org.oxygen.utils.render.RenderUtil
import net.minecraft.tileentity.TileEntityChest
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.Vec3
import java.awt.Color

@ModuleInfo(name = "ChestESP", category = Category.Render)
class ChestESP : Module() {

    val modeValue by modeSetting("Mode", "2D", arrayOf("2D", "Box"))
    val chest by booleanSetting( "Chest", true)
    val enderChest by booleanSetting( "EnderChest", true)
    val chestESPColours by colorSetting("Color", Color(-14848033).rgb)

    @EventTarget
    private fun onEvent(e: Render3DEvent) {
            for (tileEntity in mc.theWorld.loadedTileEntityList) {
                if (tileEntity is TileEntityChest) {
                    if (modeValue.equals("2D", true)) {
                        drawESPOnStorage(tileEntity, tileEntity.pos.x.toDouble(), tileEntity.pos.y.toDouble(), tileEntity.pos.z.toDouble())
                    }
                }
            }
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
            RenderUtil.reAlpha(chestESPColours, 0.35f)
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
