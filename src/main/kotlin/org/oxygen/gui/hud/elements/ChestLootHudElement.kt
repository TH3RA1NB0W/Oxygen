package org.oxygen.gui.hud.elements

import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.gui.inventory.GuiChest
import org.oxygen.Oxygen
import org.oxygen.gui.hud.HudElement
import org.oxygen.managers.HudManager

/**
 * Floating chest loot HUD: projects a compact item-grid card above the chest being looted by
 * ChestStealer (GUI / Silent) or ChestAura. Screen-space rendering mirrors TargetHUD (world anchor
 * projected through [org.oxygen.graphics.render3d.WorldToScreen]), while the card follows the
 * Oxygen HUD glass style (`#252229`, white accent, frosted blur).
 *
 * When a chest GUI is open the HUD pass draws underneath the container screen, so the card is
 * also rendered once from the tail of `GuiContainer.drawScreen` (see `MixinGuiContainer`) on top
 * of the GUI; [render] skips the regular pass whenever any screen is open to avoid double drawing.
 */
object ChestLootHudElement : HudElement("chestloot", "ChestLoot", defaultVisible = true) {

    val scale by numberSetting("Scale", 1.0, 0.5, 1.5, 0.05)
    val linger by numberSetting("Linger", 0.45, 0.0, 2.0, 0.05)
    val frosted by booleanSetting("FrostedGlass", true)

    private val renderer = ChestLootHudRenderer(this)

    override val layoutEditable: Boolean get() = false

    override fun render(sr: ScaledResolution): Boolean {
        if (HudManager.editorOpen) {
            return renderer.renderPreview(sr)
        }
        // GUI-open cards (GuiChest) are drawn above the screen by renderOverlay().
        if (mc.currentScreen != null) {
            return false
        }
        return safeRender(sr)
    }

    /** Draws the card above an open chest GUI; called from `MixinGuiContainer` at `drawScreen` tail. */
    fun renderOverlay(sr: ScaledResolution): Boolean {
        if (!visible || mc.currentScreen !is GuiChest) {
            return false
        }
        return safeRender(sr)
    }

    private fun safeRender(sr: ScaledResolution): Boolean {
        return try {
            renderer.render(sr)
        } catch (t: Throwable) {
            Oxygen.logger.error("[ChestLootHud] render failed", t)
            false
        }
    }
}
