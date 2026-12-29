package org.oxygen.managers

import net.minecraft.client.gui.ScaledResolution
import org.oxygen.Oxygen
import org.oxygen.annotations.EventTarget
import org.oxygen.event.events.ClickMouseEvent
import org.oxygen.event.events.KeyEvent
import org.oxygen.event.events.RenderGuiEvent
import org.oxygen.file.files.HudConfig
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.gui.hud.HudElement
import org.oxygen.gui.hud.elements.KeyStrokesHudElement
import org.oxygen.gui.hud.elements.ChestLootHudElement
import org.oxygen.gui.hud.elements.IslandHudElement
import org.oxygen.gui.hud.elements.LogoHudElement
import org.oxygen.gui.hud.elements.ModuleListHudElement
import org.oxygen.gui.hud.elements.NativeStatusHud
import org.oxygen.gui.hud.elements.NotificationHudElement
import org.oxygen.gui.hud.elements.PotionHudElement
import org.oxygen.gui.hud.elements.ScoreboardHudElement
import org.oxygen.gui.hud.elements.TabGuiHudElement
import org.oxygen.gui.hud.elements.TargetHudElement
import org.oxygen.module.setting.Setting
import org.oxygen.module.setting.SettingHost
import java.awt.Color
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Standalone HUD subsystem: owns global HUD appearance settings, registers every built-in
 * [HudElement] (components are independent [SettingHost]s, not modules) and drives rendering /
 * pointer dispatch itself rather than relying on a HUD module event handler.
 */
object HudManager : SettingHost {

    private val registry = CopyOnWriteArrayList<HudElement>()
    private val globalSettingList = CopyOnWriteArrayList<Setting<*>>()
    private var defaultsRegistered = false

    override fun settings(): MutableList<Setting<*>> = globalSettingList

    // ---- global HUD settings (persisted in HUD.json under "Global") ----

    val guiAnimation by booleanSetting("GuiAnimation", true)

    val blur by booleanSetting("Blur", true)

    val blurKernel by modeSetting(
        "BlurKernel", "Jello", arrayOf("Jello", "Kawase"), onChanged = { syncBlurEngine() }
    )

    val blurStrength by numberSetting(
        "BlurAmount", 100.0, 0.0, 100.0, 5.0, onChanged = { syncBlurEngine() }
    )

    val glow by booleanSetting("Glow", true, onChanged = { syncBlurEngine() })

    private val glowColors = linkedMapOf(
        "Black" to Color(25, 25, 25, 255),
        "Blue" to Color(BlurEngine.DEFAULT_GLOW_COLOR and 0xFFFFFF),
        "White" to Color(255, 255, 255),
        "Purple" to Color(183, 156, 255),
        "Red" to Color(255, 138, 138),
        "Green" to Color(155, 232, 176)
    )

    val glowColor by modeSetting(
        "GlowColor", "Black", glowColors.keys.toTypedArray(), onChanged = { syncBlurEngine() }
    )

    val glowSize by numberSetting(
        "GlowSize", 12.0, 1.0, 24.0, 1.0, onChanged = { syncBlurEngine() }
    )

    val glowOpacity by numberSetting(
        "GlowOpacity", 60.0, 0.0, 100.0, 5.0, onChanged = { syncBlurEngine() }
    )

    init {
        syncBlurEngine()
    }

    /** Built-in HUD components; registered lazily on first access after settings/modules are available. */
    val elements: CopyOnWriteArrayList<HudElement>
        get() {
            ensureDefaults()
            return registry
        }

    @JvmStatic
    var editorOpen = false

    private fun ensureDefaults() {
        if (defaultsRegistered) return
        addElement(KeyStrokesHudElement)
        addElement(ScoreboardHudElement)
        addElement(TargetHudElement)
        addElement(NotificationHudElement)
        addElement(LogoHudElement)
        addElement(ModuleListHudElement)
        addElement(PotionHudElement)
        addElement(NativeStatusHud)
        addElement(TabGuiHudElement)
        addElement(ChestLootHudElement)
        addElement(IslandHudElement)
        defaultsRegistered = true
    }

    private fun addElement(element: HudElement) {
        if (find(element.id) == null) {
            registry.add(element)
        }
    }

    private fun find(id: String): HudElement? = registry.firstOrNull { it.id == id }

    fun get(id: String): HudElement? {
        ensureDefaults()
        return find(id)
    }

    fun syncGlobalSettings() {
        syncBlurEngine()
    }

    private fun syncBlurEngine() {
        BlurEngine.kernel = if (blurKernel.equals("Kawase", ignoreCase = true)) {
            BlurEngine.Kernel.KAWASE
        } else {
            BlurEngine.Kernel.JELLO
        }
        BlurEngine.strength = (blurStrength / 100.0).toFloat()
        BlurEngine.glow = if (glow) {
            BlurEngine.Glow(
                glowColorOf(glowColor),
                glowSize.toFloat(),
                (glowOpacity / 100.0).toFloat()
            )
        } else {
            null
        }
    }

    private fun glowColorOf(name: String): Int =
        glowColors.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.rgb
            ?: BlurEngine.DEFAULT_GLOW_COLOR

    @JvmStatic
    fun isGuiAnimationEnabled(): Boolean = guiAnimation

    @JvmStatic
    fun isBlurEnabled(): Boolean = blur

    @EventTarget
    private fun onRenderGui(event: RenderGuiEvent) {
        val mc = net.minecraft.client.Minecraft.getMinecraft()
        if (!mc.gameSettings.showDebugInfo) {
            render(event.sr)
        }
    }

    @EventTarget
    private fun onClickMouse(event: ClickMouseEvent) {
        for (element in elements) {
            if (element.visible) {
                element.onClickMouse(event)
            }
        }
    }

    @EventTarget
    private fun onKey(event: KeyEvent) {
        if (!editorOpen && TabGuiHudElement.visible) {
            TabGuiHudElement.onKey(event)
        }
    }

    @JvmStatic
    fun render(sr: ScaledResolution) {
        if (editorOpen) {
            return
        }
        renderAll(sr)
    }

    @JvmStatic
    fun renderAll(sr: ScaledResolution) {
        elements.forEach { element ->
            element.updatePosition(sr)
            if (element.visible) {
                element.render(sr)
            }
        }
    }

    @JvmStatic
    fun save() {
        Oxygen.filemanager.save<HudConfig>()
    }
}
