package org.oxygen.module.modules.render

import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.Render3DEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.setting.settings.ItemSetting
import org.oxygen.module.setting.settings.ItemType
import org.oxygen.module.setting.Setting
import org.oxygen.graphics.render3d.WorldRenderer3D
import net.minecraft.block.Block
import net.minecraft.client.multiplayer.WorldClient
import net.minecraft.init.Blocks
import net.minecraft.item.ItemBlock
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.BlockPos
import kotlin.math.abs
import kotlin.math.floor

@ModuleInfo(name = "BlockESP", category = Category.Render)
class BlockESP : Module() {

    private val mode by modeSetting("Mode", "2D", arrayOf("2D", "Box"))
    private val blocksSetting = itemSetting(
            "Blocks",
            ItemType.BLOCK,
            listOfNotNull(
                ItemSetting.stackForBlock(Blocks.diamond_ore),
                ItemSetting.stackForBlock(Blocks.gold_ore),
                ItemSetting.stackForBlock(Blocks.iron_ore),
                ItemSetting.stackForBlock(Blocks.emerald_ore),
                ItemSetting.stackForBlock(Blocks.lapis_ore),
                ItemSetting.stackForBlock(Blocks.redstone_ore),
                ItemSetting.stackForBlock(Blocks.quartz_ore),
                ItemSetting.stackForBlock(Blocks.bed)
            ),
            onChanged = { lastScan = 0L }
        )
    private val color by colorSetting("Color", 0xFF6B8AF6.toInt(), true)
    private val range by numberSetting("Range", 48.0, 16.0, 128.0, 4.0, onChanged = { lastScan = 0L })
    private val lineWidth by numberSetting(
            "LineWidth", 2.0, 1.0, 5.0, 0.5,
            Setting.Visibility { mode.equals("Box", true) }
        )

    private val found = ArrayList<BlockPos>()
    private var lastScan = 0L
    private var lastWorld: WorldClient? = null
    private var lastDimension = 0

    override fun onDisable() {
        found.clear()
        lastScan = 0L
        lastWorld = null
    }

    @EventTarget
    private fun onRender3D(event: Render3DEvent) {
        val world = world ?: return
        if (!inGame) return
        val dimension = world.provider.dimensionId
        if (world !== lastWorld || dimension != lastDimension) {
            lastWorld = world
            lastDimension = dimension
            found.clear()
            lastScan = 0L
        }
        val now = System.currentTimeMillis()
        if (now - lastScan >= SCAN_INTERVAL) {
            lastScan = now
            scan(world)
        }
        if (found.isEmpty()) return

        val viewerX = mc.renderManager.viewerPosX
        val viewerY = mc.renderManager.viewerPosY
        val viewerZ = mc.renderManager.viewerPosZ
        if (mode.equals("Box", true)) {
            drawBox(viewerX, viewerY, viewerZ)
        } else {
            draw2D(viewerX, viewerY, viewerZ)
        }
    }

    private fun scan(world: WorldClient) {
        found.clear()
        val player = player ?: return
        val targets = HashSet<Block>()
        for (stack in blocksSetting.value) {
            val item = stack.item
            if (item is ItemBlock && item.block !== Blocks.air) {
                targets.add(item.block)
            }
        }
        if (targets.isEmpty()) return

        val radius = range
        val radiusSq = radius * radius
        val minY = maxOf(0, floor(player.posY - radius).toInt())
        val maxY = minOf(255, floor(player.posY + radius).toInt())
        val minCx = floor((player.posX - radius) / 16.0).toInt()
        val maxCx = floor((player.posX + radius) / 16.0).toInt()
        val minCz = floor((player.posZ - radius) / 16.0).toInt()
        val maxCz = floor((player.posZ + radius) / 16.0).toInt()
        val provider = world.chunkProvider

        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                if (!provider.chunkExists(cx, cz)) continue
                val chunk = world.getChunkFromChunkCoords(cx, cz) ?: continue
                val sections = chunk.blockStorageArray ?: continue
                val baseX = cx shl 4
                val baseZ = cz shl 4
                for (section in sections) {
                    if (section == null || section.isEmpty) continue
                    val baseY = section.yLocation
                    if (baseY + 15 < minY || baseY > maxY) continue
                    for (ly in 0..15) {
                        val wy = baseY + ly
                        if (wy < minY || wy > maxY) continue
                        val dy = wy + 0.5 - player.posY
                        for (lx in 0..15) {
                            val wx = baseX + lx
                            val dx = wx + 0.5 - player.posX
                            if (dx * dx + dy * dy > radiusSq) continue
                            for (lz in 0..15) {
                                val block = section.getBlockByExtId(lx, ly, lz)
                                if (!targets.contains(block)) continue
                                val wz = baseZ + lz
                                val dz = wz + 0.5 - player.posZ
                                if (dx * dx + dy * dy + dz * dz > radiusSq) continue
                                found.add(BlockPos(wx, wy, wz))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun boxAt(pos: BlockPos, viewerX: Double, viewerY: Double, viewerZ: Double): AxisAlignedBB =
        AxisAlignedBB(
            pos.x - viewerX, pos.y - viewerY, pos.z - viewerZ,
            pos.x + 1.0 - viewerX, pos.y + 1.0 - viewerY, pos.z + 1.0 - viewerZ
        )

    private fun draw2D(viewerX: Double, viewerY: Double, viewerZ: Double) {
        for (pos in found) {
            WorldRenderer3D.filledBox(boxAt(pos, viewerX, viewerY, viewerZ), color, false)
        }
    }

    private fun drawBox(viewerX: Double, viewerY: Double, viewerZ: Double) {
        val width = lineWidth.toFloat()
        for (pos in found) {
            WorldRenderer3D.outlinedBox(boxAt(pos, viewerX, viewerY, viewerZ), color, width, false)
        }
    }

    companion object {
        private const val SCAN_INTERVAL = 500L
    }
}
