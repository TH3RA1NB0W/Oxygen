package org.oxygen.module.modules.client

import org.oxygen.annotations.ModuleInfo
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.setting.settings.ItemType
import org.oxygen.module.setting.settings.ListSelectionMode
import net.minecraft.init.Blocks
import net.minecraft.init.Items
import net.minecraft.item.ItemStack

@ModuleInfo(name = "Demo", category = Category.ClientSetting, noSetEnable = true)
class Demo : Module() {

    private val mode by modeSetting("Mode", "Normal", arrayOf("Normal", "Advanced"))
    private val range by numberSetting("Range", 4.2, 1.0, 8.0, 0.1)
    private val cps by numberSetting("CPS", 12.0, 1.0, 20.0, 0.5)
    private val smartRange by numberSetting("SmartRange", 3.0, 1.0, 6.0, 0.1, { mode.equals("Advanced", true) })
    private val priority by modeSetting("Priority", "Range", arrayOf("Range", "Health", "Angle", "Distance"))
    private val autoBlock by booleanSetting("AutoBlock", true)
    private val targetBlocks by itemSetting(
            "Target Blocks", ItemType.BLOCK,
            listOf(ItemStack(Blocks.obsidian), ItemStack(Blocks.diamond_ore), ItemStack(Blocks.redstone_block))
        )
    private val priorityItems by itemSetting(
            "Priority Items", ItemType.ITEM,
            listOf(ItemStack(Items.diamond_sword), ItemStack(Items.golden_apple), ItemStack(Items.ender_pearl))
        )
    private val chatPrefix by textSetting("Chat Prefix", "[Oxygen] GG", 64)
    private val espColor by colorSetting("ESP Color", 0xFF6B8AF6.toInt(), true)
    private val boxColor by colorSetting("Box Color", 0xFF6B8AF6.toInt(), false)
    private val throughWalls by booleanSetting("Through Walls", false)
    private val listSingle by listSetting("List Single", arrayOf("Range", "Health", "Angle", "Distance"), ListSelectionMode.SINGLE, arrayOf("Range"))
    private val listMulti by listSetting(
            "List Multi",
            arrayOf("Players", "Mobs", "Invisible", "Teams", "NPC"),
            ListSelectionMode.MULTIPLE,
            arrayOf("Players", "Mobs")
        )
}
