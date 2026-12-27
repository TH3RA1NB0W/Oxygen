package org.oxygen.gui.hud

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Arrange
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.Column
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.Row
import org.oxygen.graphics.compose.SpringValue
import org.oxygen.graphics.compose.Text
import org.oxygen.gui.components.GlassPanel
import org.oxygen.gui.components.ScrollColumn
import org.oxygen.gui.components.ToggleSwitch
import org.oxygen.gui.icons.Icon
import org.oxygen.gui.icons.OxygenIcons
import org.oxygen.gui.settings.SettingFormat
import org.oxygen.gui.settings.SettingsController
import org.oxygen.gui.settings.SettingsList
import org.oxygen.gui.theme.OxygenTheme
import org.oxygen.managers.HudManager
import org.oxygen.module.setting.Setting
import org.oxygen.utils.Lang
import kotlin.math.abs

object HudEditorMetrics {
    const val STAGE_W = 1920f
    const val STAGE_H = 1080f
    const val PANEL_X = 20f
    const val PANEL_Y = 56f
    const val PANEL_W = 300f
    const val PANEL_H = 700f
    const val COLLAPSED_H = 74f
    const val OUTER_PAD = 8f
    const val INNER_PAD = 10f
    const val INNER_W = PANEL_W - OUTER_PAD * 2f
    const val INNER_H = PANEL_H - OUTER_PAD * 2f
    const val CONTENT_W = INNER_W - INNER_PAD * 2f
    const val HEADER_H = 40f
    const val HEADER_DRAG_W = 172f
    const val ROW_H = 34f
    const val SUBMENU_GAP = 4f
    const val SUBMENU_PAD = 6f
    const val SUBMENU_LABEL_W = 96f
    const val SCROLL_H = INNER_H - INNER_PAD * 2f - HEADER_H - 17f
}

/**
 * Floating, draggable configuration window for the HUD editor. The header area (drag handle
 * `hud:panel:drag`) moves the whole window; the collapse button stays interactive. The panel lists
 * global HUD settings + every standalone [org.oxygen.gui.hud.HudElement] with visibility toggles;
 * expanding a row opens an animated, framed secondary menu (`hud:submenu:<key>`) containing its
 * [SettingsList] bound through the shared [SettingsController] / `SettingsDialogs`.
 */
@Composable
fun HudEditorPanel(state: HudEditorState) {
    val revision = state.revision
    if (revision == Int.MIN_VALUE) return
    val m = HudEditorMetrics
    val elements = HudManager.elements
    val enabledCount = elements.count { it.visible }
    val collapsed = state.panelCollapsed
    val panelH = if (collapsed) m.COLLAPSED_H else m.PANEL_H

    GlassPanel(
        modifier = Modifier.width(m.PANEL_W).height(panelH)
            .offset(x = state.panelX, y = state.panelY)
            .padding(m.OUTER_PAD)
            .tag("hud:panel"),
        blur = false
    ) {
        Column(
            modifier = Modifier.width(m.INNER_W).height(panelH - m.OUTER_PAD * 2f)
                .padding(m.INNER_PAD)
                .glass(OxygenTheme.slabGlass(OxygenTheme.slabSidebar))
                .cornerRadius(14f),
            spacing = 0f
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(m.HEADER_H),
                align = Align.CENTER_START,
                arrange = Arrange.SPACE_BETWEEN
            ) {
                Row(
                    modifier = Modifier.width(m.HEADER_DRAG_W).height(m.HEADER_H)
                        .cornerRadius(10f)
                        .tag("hud:panel:drag")
                        .draggable { node -> state.dragPanel(node.pointerX, node.pointerY) }
                        .onDragEnd { state.endPanelDrag() },
                    align = Align.CENTER_START,
                    spacing = 7f
                ) {
                    Box(
                        modifier = Modifier.size(28f, 28f).cornerRadius(8f)
                            .glass(OxygenTheme.brandMarkGlass()),
                        align = Align.CENTER
                    ) {
                        Icon(
                            OxygenIcons.TUNE, 13, 0xFFFFFFFF.toInt(),
                            Modifier.size(15f, 15f)
                        )
                    }
                    Column(spacing = 0f) {
                        Text(Lang.tr("oxygenui.hud.editor.components"), 15, OxygenTheme.text)
                        Text(Lang.tr("oxygenui.hud.editor.panel_subtitle"), 8, OxygenTheme.textMuted)
                    }
                }
                Row(align = Align.CENTER_START, spacing = 6f) {
                    Box(
                        modifier = Modifier.height(20f).padding(horizontal = 8f)
                            .background(OxygenTheme.accentSoft, 10f),
                        align = Align.CENTER
                    ) {
                        Text("$enabledCount/${elements.size}", 10, OxygenTheme.accentInk)
                    }
                    Box(
                        modifier = Modifier.size(22f, 22f).cornerRadius(8f)
                            .glass(OxygenTheme.controlChipGlass(false))
                            .tag("hud:panel:toggle")
                            .clickable { state.togglePanelCollapsed() },
                        align = Align.CENTER
                    ) {
                        Icon(
                            if (collapsed) OxygenIcons.ADD else OxygenIcons.REMOVE,
                            12, OxygenTheme.textMuted, Modifier.size(14f, 14f)
                        )
                    }
                }
            }
            if (collapsed) return@Column
            Box(modifier = Modifier.fillMaxWidth().height(8f)) {}
            Box(modifier = Modifier.fillMaxWidth().height(1f).background(OxygenTheme.cardBorder)) {}
            Box(modifier = Modifier.fillMaxWidth().height(8f)) {}

            ScrollColumn(
                scroll = state.panelScroll,
                modifier = Modifier.width(m.CONTENT_W).height(m.SCROLL_H),
                spacing = 6f,
                onUserScroll = { state.controller.closeAnchoredDialogs() }
            ) {
                key(HudEditorState.GLOBAL_KEY) {
                    Column(modifier = Modifier.fillMaxWidth(), spacing = 0f) {
                        HudComponentRow(
                            title = Lang.tr("oxygenui.hud.editor.global"),
                            icon = OxygenIcons.TUNE,
                            selected = state.activeKey == HudEditorState.GLOBAL_KEY,
                            visible = null,
                            rowTag = "hud:component:${HudEditorState.GLOBAL_KEY}",
                            toggleTag = null,
                            onSelect = { state.selectGlobal() },
                            onToggle = {}
                        )
                        HudSettingsExpansion(
                            keyName = HudEditorState.GLOBAL_KEY,
                            expanded = state.activeKey == HudEditorState.GLOBAL_KEY,
                            caption = Lang.tr("oxygenui.hud.editor.submenu_settings"),
                            settings = HudManager.settings(),
                            controller = state.controller,
                            emptyText = null
                        )
                    }
                }
                for (element in elements) {
                    key(element.id) {
                        Column(modifier = Modifier.fillMaxWidth(), spacing = 0f) {
                            HudComponentRow(
                                title = element.displayName,
                                icon = OxygenIcons.EXTENSION,
                                selected = state.isSelected(element),
                                visible = element.visible,
                                rowTag = "hud:component:${element.id}",
                                toggleTag = "hud:visible:${element.id}",
                                onSelect = { state.select(element) },
                                onToggle = { state.setVisible(element, it) }
                            )
                            HudSettingsExpansion(
                                keyName = element.id,
                                expanded = state.isSelected(element),
                                caption = Lang.tr("oxygenui.hud.editor.submenu_settings"),
                                settings = element.settings(),
                                controller = state.controller,
                                emptyText = Lang.tr("oxygenui.hud.editor.no_settings")
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Open/close animated secondary menu for one HUD settings group. A spring drives height + fade +
 * slide; the measured natural height keeps all [SettingsList] rows intact and the outer wrapper
 * clips while expanding. Closing content stays composed until the spring settles at zero.
 */
@Composable
private fun HudSettingsExpansion(
    keyName: String,
    expanded: Boolean,
    caption: String,
    settings: List<Setting<*>>,
    controller: SettingsController,
    emptyText: String?
) {
    val spring = remember { SpringValue(if (expanded) 1f else 0f, 0.86f, 0.30f, 0.002f) }
    spring.to(if (expanded) 1f else 0f, 0.86f, if (expanded) 0.30f else 0.24f)
    val progress = spring.value.coerceIn(0f, 1f)
    var contentHeight by remember { mutableStateOf(0f) }
    if (!expanded && progress <= 0.002f) return

    val gap = HudEditorMetrics.SUBMENU_GAP
    val borderColor = (OxygenTheme.accent and 0xFFFFFF) or (0x8C shl 24)
    Box(
        modifier = Modifier.fillMaxWidth().height((contentHeight + gap) * progress)
            .clip(true)
            .tag("hud:submenu-wrap:$keyName")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .offset(y = gap - (1f - progress) * 3f)
                .alpha(progress)
                .onMeasured { node ->
                    if (abs(node.h - contentHeight) > 0.5f) contentHeight = node.h
                }
                .glass(OxygenTheme.popupGlass.copy(glowBlur = 10f, glowOffsetY = 2f))
                .cornerRadius(10f)
                .border(borderColor, 1.1f)
                .padding(HudEditorMetrics.SUBMENU_PAD)
                .tag("hud:submenu:$keyName"),
            spacing = 0f
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(13f),
                align = Align.CENTER_START,
                spacing = 5f
            ) {
                Box(
                    modifier = Modifier.size(2.5f, 8f)
                        .background(OxygenTheme.accent, 1.2f)
                ) {}
                Text(caption, 9, OxygenTheme.textMuted)
            }
            Box(modifier = Modifier.fillMaxWidth().height(3f)) {}
            if (settings.isEmpty() && emptyText != null) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(24f).padding(horizontal = 4f),
                    align = Align.CENTER_START
                ) {
                    Text(emptyText, 10, OxygenTheme.textMuted)
                }
            } else {
                SettingsList(
                    settings = settings,
                    controller = controller,
                    modifier = Modifier.fillMaxWidth(),
                    labelWidth = HudEditorMetrics.SUBMENU_LABEL_W,
                    compact = true
                )
            }
        }
    }
}

@Composable
private fun HudComponentRow(
    title: String,
    icon: String,
    selected: Boolean,
    visible: Boolean?,
    rowTag: String,
    toggleTag: String?,
    onSelect: () -> Unit,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(HudEditorMetrics.ROW_H)
            .glass(if (selected) OxygenTheme.cardGlass(selected = true) else OxygenTheme.cardGlass())
            .cornerRadius(11f)
            .padding(horizontal = 8f)
            .tag(rowTag)
            .clickable { onSelect() },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Row(align = Align.CENTER_START, spacing = 7f) {
            Box(
                modifier = Modifier.size(22f, 22f).cornerRadius(7f)
                    .glass(OxygenTheme.controlChipGlass(selected)),
                align = Align.CENTER
            ) {
                Icon(
                    icon, 11,
                    if (selected) OxygenTheme.accent else OxygenTheme.textMuted,
                    Modifier.size(13f, 13f)
                )
            }
            Text(
                SettingFormat.fit(title, 13, 130f),
                13,
                if (visible == false) OxygenTheme.textMuted else OxygenTheme.text
            )
        }
        if (visible != null && toggleTag != null) {
            ToggleSwitch(
                checked = visible,
                onCheckedChange = onToggle,
                modifier = Modifier.size(28f, 16f).tag(toggleTag)
            )
        } else {
            Icon(
                OxygenIcons.CHEVRON, 12,
                if (selected) OxygenTheme.accentInk else OxygenTheme.textMuted,
                Modifier.size(13f, 13f)
            )
        }
    }
}
