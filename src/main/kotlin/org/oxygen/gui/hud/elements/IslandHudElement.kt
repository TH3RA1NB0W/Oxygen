package org.oxygen.gui.hud.elements

import net.minecraft.client.gui.ScaledResolution
import org.oxygen.gui.hud.HudElement
import org.oxygen.gui.hud.island.IslandHudRenderer
import org.oxygen.utils.MinecraftWrapper

/**
 * Epsilon-style Dynamic Island: one morphing capsule that hosts the idle watermark and the
 * scaffold-blocks, player-list (hold Tab) and now-playing music cards. Replaces the old standalone
 * ScaffoldBlocks HUD element; the vanilla player list is suppressed while this element replaces it.
 */
object IslandHudElement : HudElement("island", "Island", defaultVisible = true) {

    val scaffoldBlocks by booleanSetting("ScaffoldBlocks", true)
    val tabList by booleanSetting("TabList", true)
    val music by booleanSetting("Music", true)

    private val renderer = IslandHudRenderer(this)

    override fun render(sr: ScaledResolution): Boolean = renderer.render(sr)

    internal fun applyIslandLayout(sr: ScaledResolution, width: Float, height: Float) {
        setSize(width, height)
        if (!placed) {
            placeDefault(((sr.scaledWidth - width) * 0.5f).coerceAtLeast(0f), 8f, sr)
        } else {
            updatePosition(sr)
        }
    }

    /** Vanilla holds the Tab list under its own overlay; hide it while the Island replaces it. */
    @JvmStatic
    fun shouldReplaceVanillaTabList(): Boolean = visible && tabList

    @JvmStatic
    fun isMusicPollingNeeded(): Boolean = visible && music && MinecraftWrapper.isInGame
}
