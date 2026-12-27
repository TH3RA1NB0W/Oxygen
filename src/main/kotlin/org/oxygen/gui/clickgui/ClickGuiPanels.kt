package org.oxygen.gui.clickgui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.minecraft.client.Minecraft
import org.lwjgl.input.Keyboard
import org.oxygen.Oxygen
import org.oxygen.graphics.core.ColorUtil
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.gui.components.LazyColumn
import org.oxygen.gui.components.ModeSwitch
import org.oxygen.gui.components.ScrollColumn
import org.oxygen.gui.components.TextField
import org.oxygen.gui.components.ToggleSwitch
import org.oxygen.gui.icons.Icon
import org.oxygen.gui.icons.OxygenIcons
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Arrange
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.Canvas
import org.oxygen.graphics.compose.Column
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.Row
import org.oxygen.graphics.compose.Spacer
import org.oxygen.graphics.compose.SpringValue
import org.oxygen.graphics.compose.Text
import org.oxygen.gui.settings.SettingFormat
import org.oxygen.gui.settings.SettingsList
import org.oxygen.gui.theme.ClickGuiMetrics
import org.oxygen.gui.theme.OxygenTheme
import org.oxygen.utils.Lang
import java.util.Locale
import kotlin.math.abs

private val SIDEBAR_CATEGORIES = Category.values().filter { it != Category.ClientSetting }

@Composable
fun ClickGuiSidebar(state: ClickGuiState) {
    val revision = state.revision
    if (revision == Int.MIN_VALUE) return
    val m = ClickGuiMetrics
    Column(
        modifier = Modifier.width(m.SIDEBAR_W).height(m.SLAB_H)
            .padding(horizontal = 12f, vertical = 14f)
            .glass(OxygenTheme.slabGlass(OxygenTheme.slabSidebar))
            .cornerRadius(m.SECTION_RADIUS),
        spacing = 0f
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(40f), align = Align.CENTER_START, spacing = 9f) {
            Box(
                modifier = Modifier.size(34f, 34f).cornerRadius(11f).glass(OxygenTheme.brandMarkGlass()),
                align = Align.CENTER
            ) {
                Text("O", 21, 0xFFFFFFFF.toInt())
            }
            Column(spacing = 1f) {
                Text("OXYGEN", 18, OxygenTheme.text)
                Text("CLICK GUI", 9, OxygenTheme.textMuted)
            }
        }
        Spacer(Modifier.height(16f))
        Row(modifier = Modifier.fillMaxWidth().height(14f), align = Align.CENTER_START) {
            Text(Lang.tr("oxygenui.clickgui.categories"), 11, OxygenTheme.textMuted)
        }
        Spacer(Modifier.height(8f))

        val activeIdx = SIDEBAR_CATEGORIES.indexOf(state.category).coerceAtLeast(0)
        val navY = remember { SpringValue(activeIdx * 45f, 0.70f, 0.40f, 0.02f) }
        val activeCategory = state.category
        val clientOpen = state.clientSettingOpen

        Box(modifier = Modifier.fillMaxWidth().height(220f), align = Align.TOP_START) {
            // Sliding glass category capsule (painted behind rows, zero recomposition while sliding).
            Canvas(modifier = Modifier.fillMaxWidth().height(220f)) { canvas: Canvas2D, n ->
                val targetY = SIDEBAR_CATEGORIES.indexOf(activeCategory).coerceAtLeast(0) * 45f
                // While the ClientSetting page replaces the columns the glider is simply hidden; the
                // spring keeps holding the category position so re-entering never slides it in
                // from off-screen (it used to be parked at -999 and visibly fell back down).
                navY.to(targetY, 0.70f, 0.40f)
                if (clientOpen) return@Canvas
                val a = n.composedAlpha
                val stretchH = (abs(navY.velocity) * 0.042f).coerceIn(0f, 8f)
                val h = 40f + stretchH
                val y = n.y + navY.raw - (h - 40f) * 0.5f
                val r = 13f
                canvas.shadow(n.x, y, n.w, h, r, ColorUtil.scaleAlpha(0x4E5B7CFA, a), 11f, 2f)
                canvas.roundRect(n.x, y, n.w, h, r, ColorUtil.scaleAlpha(0xF25B7CFA.toInt(), a))
                canvas.outline(n.x, y, n.w, h, r, ColorUtil.scaleAlpha(0x59FFFFFF, a), 1.2f)
            }
            Column(modifier = Modifier.fillMaxWidth(), spacing = 5f) {
                SIDEBAR_CATEGORIES.forEach { category ->
                    val active = !state.clientSettingOpen && category == state.category
                    CategoryRow(category, active, state)
                }
            }
        }

        Spacer(Modifier.height(222f))
        val clientSettingActive = state.clientSettingOpen
        Row(
            modifier = Modifier.fillMaxWidth().height(42f)
                .glass(OxygenTheme.controlChipGlass(clientSettingActive))
                .cornerRadius(13f)
                .padding(horizontal = 11f)
                .tag("clickgui:clientsetting")
                .clickable { state.toggleClientSetting() },
            align = Align.CENTER_START,
            arrange = Arrange.SPACE_BETWEEN
        ) {
            Row(align = Align.CENTER_START, spacing = 7f) {
                Icon(
                    OxygenIcons.CLIENT, 15,
                    if (clientSettingActive) OxygenTheme.accent else OxygenTheme.textMuted,
                    Modifier.size(18f, 18f)
                )
                Text(Lang.tr("clickgui.clientsetting.button"), 12, OxygenTheme.text)
            }
            Text("›", 15, if (clientSettingActive) OxygenTheme.accentInk else OxygenTheme.textMuted)
        }
        Spacer(Modifier.height(10f))
        Row(
            modifier = Modifier.fillMaxWidth().height(16f),
            align = Align.CENTER_START,
            arrange = Arrange.SPACE_BETWEEN
        ) {
            Text("Oxygen", 10, OxygenTheme.textMuted)
            Text(Oxygen.VERSION, 10, OxygenTheme.textDim)
        }
    }
}

@Composable
private fun CategoryRow(category: Category, active: Boolean, state: ClickGuiState) {
    Row(
        modifier = Modifier.fillMaxWidth().height(40f)
            .background(0x00000000, 13f)
            .padding(horizontal = 9f)
            .tag("clickgui:cat:${category.name}")
            .clickable { state.selectCategory(category) },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Row(align = Align.CENTER_START, spacing = 8f) {
            Box(
                modifier = Modifier.size(24f, 24f)
                    .background(if (active) 0x2EFFFFFF else OxygenTheme.slot, 8f),
                align = Align.CENTER
            ) {
                Icon(
                    OxygenIcons.of(category), 16,
                    if (active) 0xFFFFFFFF.toInt() else OxygenTheme.textMuted,
                    Modifier.size(24f, 24f)
                )
            }
            Text(category.type, 14, if (active) 0xFFFFFFFF.toInt() else OxygenTheme.textSecondary)
        }
        Box(
            modifier = Modifier.height(18f).padding(horizontal = 7f)
                .background(if (active) 0x33FFFFFF else OxygenTheme.card, 9f)
                .border(if (active) 0x29FFFFFF else OxygenTheme.cardBorder, 1f),
            align = Align.CENTER
        ) {
            Text(state.modulesOf(category).size.toString(), 10, if (active) 0xFFFFFFFF.toInt() else OxygenTheme.textMuted)
        }
    }
}

@Composable
fun ClickGuiModuleColumn(state: ClickGuiState) {
    val revision = state.revision
    val filtered = state.filteredModules()
    val m = ClickGuiMetrics
    Column(
        modifier = Modifier.width(m.MODULE_COL_W).height(m.SLAB_H)
            .padding(horizontal = 13f, vertical = 13f)
            .glass(OxygenTheme.slabGlass(OxygenTheme.slabModule))
            .cornerRadius(m.SECTION_RADIUS),
        spacing = 0f
    ) {
        TextField(
            state = state.search,
            modifier = Modifier.fillMaxWidth().height(38f).tag("clickgui:search"),
            placeholder = Lang.tr("clickgui.search.modules"),
            textSize = 14
        )
        Spacer(Modifier.height(12f))
        Row(
            modifier = Modifier.fillMaxWidth().height(18f),
            align = Align.CENTER_START,
            arrange = Arrange.SPACE_BETWEEN
        ) {
            Text(
                Lang.tr("oxygenui.clickgui.modules_label", state.category.type.uppercase(Locale.ROOT)),
                11,
                OxygenTheme.textMuted
            )
            Box(
                modifier = Modifier.height(18f).padding(horizontal = 7f)
                    .background(OxygenTheme.card, 9f)
                    .border(OxygenTheme.cardBorder, 1f),
                align = Align.CENTER
            ) {
                Text(filtered.size.toString(), 10, OxygenTheme.textMuted)
            }
        }
        Spacer(Modifier.height(8f))
        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().height(514f), align = Align.CENTER) {
                Text(
                    Lang.tr(if (state.search.value.isBlank()) "clickgui.modules.empty_category" else "clickgui.modules.no_match"),
                    13,
                    OxygenTheme.textMuted
                )
            }
        } else {
            LazyColumn(
                scroll = state.moduleScroll,
                itemCount = filtered.size,
                itemHeight = 38f,
                itemSpacing = 5f,
                modifier = Modifier.fillMaxWidth().height(514f)
            ) { index ->
                val module = filtered[index]
                key(module.name) {
                    ClickGuiModuleRow(module, state, revision)
                }
            }
        }
    }
}

@Composable
private fun ClickGuiModuleRow(module: Module, state: ClickGuiState, revision: Int) {
    if (revision == Int.MIN_VALUE) return
    val selected = state.selectedModule === module && !state.clientSettingOpen
    val binding = state.bindingModule === module
    val showBadge = binding || module.keyCode != Keyboard.KEY_NONE
    Row(
        modifier = Modifier.fillMaxWidth().height(38f)
            .glass(OxygenTheme.cardGlass(selected = selected, accentBar = selected))
            .cornerRadius(11f)
            .padding(horizontal = 11f)
            .tag("clickgui:module:${module.name}")
            .clickable { state.selectModule(module) },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Text(
            SettingFormat.fit(module.name, 14, 120f),
            14,
            when {
                selected -> OxygenTheme.accentInk
                module.toggle -> OxygenTheme.text
                else -> OxygenTheme.textMuted
            }
        )
        Row(align = Align.CENTER_START, spacing = 7f) {
            if (showBadge) {
                Box(
                    modifier = Modifier.height(20f).padding(horizontal = 6f)
                        .background(if (binding) OxygenTheme.accentSoft else 0x14FFFFFF, 6f)
                        .border(if (binding) OxygenTheme.accent else OxygenTheme.cardBorder, 1f)
                        .tag("clickgui:bind:${module.name}")
                        .clickable { state.startBinding(module) },
                    align = Align.CENTER
                ) {
                    Text(
                        if (binding) "..." else (Keyboard.getKeyName(module.keyCode) ?: ""),
                        10,
                        if (binding) OxygenTheme.accentInk else OxygenTheme.textMuted
                    )
                }
            }
            if (module.noSetToggle) {
                Text("›", 16, OxygenTheme.textMuted)
            } else {
                ToggleSwitch(
                    checked = module.toggle,
                    onCheckedChange = { state.toggleModule(module) },
                    modifier = Modifier.size(30f, 17f).tag("clickgui:toggle:${module.name}")
                )
            }
        }
    }
}

@Composable
fun ClickGuiSettingsColumn(state: ClickGuiState) {
    val revision = state.revision
    if (revision == Int.MIN_VALUE) return
    val module = state.selectedModule
    val m = ClickGuiMetrics
    Column(
        modifier = Modifier.width(m.SETTINGS_COL_W).height(m.SLAB_H)
            .padding(horizontal = 20f, vertical = 18f)
            .glass(OxygenTheme.slabGlass(OxygenTheme.slabSettings))
            .cornerRadius(m.SECTION_RADIUS),
        spacing = 0f
    ) {
        if (module == null) {
            Box(modifier = Modifier.fillMaxWidth().height(m.SLAB_H - 36f), align = Align.CENTER) {
                Text(Lang.tr("clickgui.settings.select_module"), 15, OxygenTheme.textMuted)
            }
            return@Column
        }
        Column(modifier = Modifier.fillMaxWidth().height(m.SETTINGS_HEADER_H), spacing = 0f) {
            Row(
                modifier = Modifier.fillMaxWidth().height(32f),
                align = Align.CENTER_START,
                arrange = Arrange.SPACE_BETWEEN
            ) {
                Row(align = Align.CENTER_START, spacing = 10f) {
                    Text(SettingFormat.fit(module.name, 26, 330f), 26, OxygenTheme.text)
                    Box(
                        modifier = Modifier.height(22f).padding(horizontal = 9f)
                            .background(OxygenTheme.accentSoft, 11f),
                        align = Align.CENTER
                    ) {
                        Text(module.category.type, 11, OxygenTheme.accentInk)
                    }
                }
                Row(align = Align.CENTER_START, spacing = 8f) {
                    Text(Lang.tr("oxygenui.clickgui.enabled"), 12, OxygenTheme.textMuted)
                    if (!module.noSetToggle) {
                        ToggleSwitch(
                            checked = module.toggle,
                            onCheckedChange = { state.toggleModule(module) },
                            modifier = Modifier.size(38f, 22f).tag("clickgui:enabled")
                        )
                    }
                }
            }
            Spacer(Modifier.height(4f))
            Row(modifier = Modifier.fillMaxWidth().height(22f), align = Align.CENTER_START) {
                Text(
                    SettingFormat.fit(describeModule(module), 13, 500f),
                    12,
                    OxygenTheme.textMuted
                )
            }
            Spacer(Modifier.height(24f))
            Box(modifier = Modifier.fillMaxWidth().height(1f).background(OxygenTheme.cardBorder)) {}
        }
        Spacer(Modifier.height(m.SETTINGS_SCROLL_MARGIN_TOP))
        ScrollColumn(
            scroll = state.settingsScroll,
            modifier = Modifier.fillMaxWidth().height(m.SETTINGS_SCROLL_H),
            spacing = 8f,
            onUserScroll = { state.controller.closeAnchoredDialogs() }
        ) {
            SettingsList(
                settings = module.settings,
                controller = state.controller,
                modifier = Modifier.fillMaxWidth(),
                labelWidth = 310f
            )
        }
    }
}

private fun describeModule(module: Module): String {
    val key = "clickgui.module.${module.name}.desc"
    val text = Lang.tr(key)
    return if (text == key) Lang.tr("clickgui.module.fallback", module.category.type) else text
}

@Composable
fun ClickGuiModeSwitch() {
    val m = ClickGuiMetrics
    var target by remember { mutableStateOf(0) }
    ModeSwitch(
        labels = listOf(
            Lang.tr("oxygenui.clickgui.mode_clickgui"),
            Lang.tr("oxygenui.clickgui.mode_hud")
        ),
        selected = target,
        tags = listOf("clickgui:mode:clickgui", "clickgui:mode:hud"),
        widths = listOf(124f, 140f),
        onSelected = { idx -> target = idx },
        onSlideSettled = {
            if (target == 1) {
                (Minecraft.getMinecraft().currentScreen as? ClickGuiScreen)?.let { it.queuedHudSwitch = true }
            }
        },
        modifier = Modifier.offset(x = (1920f - m.MODE_SWITCH_W) * 0.5f, y = m.MODE_SWITCH_Y)
            .width(m.MODE_SWITCH_W).height(m.MODE_SWITCH_H)
    )
}
