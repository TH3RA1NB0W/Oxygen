package org.oxygen.gui.clickgui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import net.minecraft.client.gui.ScaledResolution
import org.lwjgl.input.Keyboard
import org.oxygen.Oxygen
import org.oxygen.graphics.effects.BackdropBlur
import org.oxygen.gui.mainmenu.MainMenu
import org.oxygen.utils.MinecraftWrapper
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.utils.render.RenderUtil
import org.oxygen.file.files.ClientConfig
import org.oxygen.file.files.ModuleConfig
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.gui.components.GlassPanel
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.ComposeScreen
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.Row
import org.oxygen.graphics.compose.Spacer
import org.oxygen.graphics.compose.SpringValue
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.gui.clientsetting.ClientSettingPage
import org.oxygen.gui.clientsetting.ClientSettingTab
import org.oxygen.gui.hud.HudEditorScreen
import org.oxygen.gui.settings.SettingsDialogs
import org.oxygen.gui.theme.ClickGuiMetrics

class ClickGuiScreen(val state: ClickGuiState = ClickGuiState()) :
    ComposeScreen({ ClickGuiContent(state) }, drawBackdrop = false) {

    /**
     * Set by the mode-switch glider once its slide settles (never inside the draw pass); the next
     * drawScreen consumes it and performs the actual switch so dispose never runs mid-draw.
     */
    var queuedHudSwitch: Boolean = false

    override fun initGui() {
        state.initialize(savedCategory, savedModule, savedClientModule)
        state.clientSetting.onClearFocus = { clearFocus() }
        super.initGui()
    }

    override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
        if (queuedHudSwitch) {
            queuedHudSwitch = false
            mc.displayGuiScreen(HudEditorScreen())
            return
        }
        val sr = ScaledResolution(mc)
        var blurred = false
        if (MinecraftWrapper.isInWorld && BackdropBlur.isAvailable()) {
            val previousKernel = BlurEngine.kernel
            try {
                BlurEngine.kernel = BlurEngine.Kernel.JELLO
                blurred = BackdropBlur.panel(
                    0f, 0f, sr.scaledWidth.toFloat(), sr.scaledHeight.toFloat()
                ).round(0f).noGlow().draw()
            } catch (_: Throwable) {
                blurred = false
            } finally {
                BlurEngine.kernel = previousKernel
            }
        }
        if (!blurred) {
            RenderUtil.renderImage(MainMenu.Resource.getFlatBackground(), 0, 0, sr.scaledWidth, sr.scaledHeight)
        }
        super.drawScreen(mouseX, mouseY, partialTicks)
    }

    override fun onGuiClosed() {
        state.cancelBinding()
        state.controller.closeDialogs()
        savedCategory = state.category
        savedModule = state.selectedModule
        savedClientModule = state.clientSetting.selectedModule ?: savedClientModule
        Oxygen.filemanager.save<ModuleConfig>()
        Oxygen.filemanager.save<ClientConfig>()
        super.onGuiClosed()
    }

    override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
        if (mouseButton != 0) {
            if (state.controller.hasOpenDialog() || state.clientSettingOpen) return
            val sr = ScaledResolution(mc)
            val vx = VirtualCanvas.toVirtualX(mouseX.toFloat(), sr)
            val vy = VirtualCanvas.toVirtualY(mouseY.toFloat(), sr)
            handleSecondaryClick(vx, vy, mouseButton)
            return
        }
        super.mouseClicked(mouseX, mouseY, mouseButton)
    }

    private fun handleSecondaryClick(vx: Float, vy: Float, button: Int) {
        val module = state.filteredModules().firstOrNull { mod ->
            val node = findTag("clickgui:module:${mod.name}") ?: return@firstOrNull false
            vx >= node.x && vx < node.x + node.w && vy >= node.y && vy < node.y + node.h
        } ?: return
        when (button) {
            1 -> state.toggleModule(module)
            2 -> state.startBinding(module)
        }
    }

    override fun keyTyped(typedChar: Char, keyCode: Int) {
        if (state.bindingModule != null) {
            state.bindKey(keyCode)
            return
        }
        val client = state.clientSetting
        if (state.clientSettingOpen && client.tab == ClientSettingTab.CONFIG && client.creatingProfile) {
            when (keyCode) {
                Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> {
                    client.confirmNewProfile()
                    clearFocus()
                    return
                }
                Keyboard.KEY_ESCAPE -> {
                    client.cancelCreatingProfile()
                    clearFocus()
                    return
                }
            }
        }
        val ctrl = Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL)
        if (!state.clientSettingOpen && ctrl && keyCode == Keyboard.KEY_F) {
            state.search.moveEnd()
            focusTag("clickgui:search")
            return
        }
        super.keyTyped(typedChar, keyCode)
    }


    companion object {
        private var savedCategory: Category? = null
        private var savedModule: Module? = null
        private var savedClientModule: Module? = null

        fun resetRemembered() {
            savedCategory = null
            savedModule = null
            savedClientModule = null
        }
    }
}

@Composable
fun ClickGuiContent(state: ClickGuiState) {
    val m = ClickGuiMetrics
    val enter = remember { SpringValue(0f, 1f, 0.15f, 0.004f) }
    enter.to(1f, 1f, 0.15f)
    val e = enter.value

    Box(modifier = Modifier.fillMaxSize(), align = Align.TOP_START) {
        GlassPanel(
            modifier = Modifier.width(m.WINDOW_W).height(m.WINDOW_H)
                .offset(x = m.WINDOW_X, y = m.WINDOW_Y + (1f - e) * 18f)
                .alpha(e)
                .padding(m.OUTER_PAD)
                .cornerRadius(m.SHELL_RADIUS),
            blur = false
        ) {
            Row(modifier = Modifier.width(m.INNER_W).height(m.SLAB_H), align = Align.TOP_START) {
                ClickGuiSidebar(state)
                Spacer(Modifier.width(m.GAP))
                if (state.clientSettingOpen) {
                    ClientSettingPage(state.clientSetting, state.controller)
                } else {
                    ClickGuiModuleColumn(state)
                    Spacer(Modifier.width(m.GAP))
                    ClickGuiSettingsColumn(state)
                }
            }
        }
        ClickGuiModeSwitch()
        SettingsDialogs(state.controller)
    }
}
