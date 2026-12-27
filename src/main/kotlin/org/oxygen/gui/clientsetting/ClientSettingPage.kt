package org.oxygen.gui.clientsetting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.text.TextBridge
import org.oxygen.managers.ConfigManager
import org.oxygen.module.Module
import org.oxygen.gui.components.Button
import org.oxygen.gui.components.LazyColumn
import org.oxygen.gui.components.ModeSwitch
import org.oxygen.gui.components.ScrollColumn
import org.oxygen.gui.components.TextField
import org.oxygen.gui.components.ToggleSwitch
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Arrange
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.Canvas
import org.oxygen.graphics.compose.Column
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.Node
import org.oxygen.graphics.compose.Row
import org.oxygen.graphics.compose.Spacer
import org.oxygen.graphics.compose.Text
import org.oxygen.graphics.compose.UiModifier
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.gui.settings.SettingFormat
import org.oxygen.gui.settings.SettingsController
import org.oxygen.gui.settings.SettingsList
import org.oxygen.gui.theme.ClickGuiMetrics
import org.oxygen.gui.theme.OxygenTheme
import org.oxygen.utils.Lang
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PAGE_W = ClickGuiMetrics.CLIENT_PAGE_W
private val PAGE_H = ClickGuiMetrics.CLIENT_PAGE_H
private const val HEADER_H = 78f
private val BODY_H = PAGE_H - HEADER_H - 1f
private const val BODY_PAD_H = 22f
private const val BODY_PAD_V = 12f
private val CONTENT_W = PAGE_W - BODY_PAD_H * 2f // 814
private val BODY_INNER_H = BODY_H - BODY_PAD_V * 2f // 513

@Composable
fun ClientSettingPage(cs: ClientSettingState, controller: SettingsController) {
    val revision = cs.revision
    Column(
        modifier = Modifier.width(PAGE_W).height(PAGE_H)
            .glass(OxygenTheme.slabGlass(OxygenTheme.slabSettings))
            .cornerRadius(ClickGuiMetrics.SECTION_RADIUS),
        spacing = 0f
    ) {
        ClientSettingHeader(cs)
        Box(modifier = Modifier.width(PAGE_W).height(1f).background(OxygenTheme.cardBorder)) {}
        Box(
            modifier = Modifier.width(PAGE_W).height(BODY_H)
                .padding(horizontal = BODY_PAD_H, vertical = BODY_PAD_V),
            align = Align.TOP_START
        ) {
            when (cs.tab) {
                ClientSettingTab.CLIENT -> ClientModuleTab(cs, controller, revision)
                ClientSettingTab.CONFIG -> ClientConfigTab(cs, revision)
                ClientSettingTab.ABOUT -> ClientAboutTab(cs)
            }
        }
    }
}

@Composable
private fun ClientSettingHeader(cs: ClientSettingState) {
    Row(
        modifier = Modifier.width(PAGE_W).height(HEADER_H).padding(horizontal = BODY_PAD_H),
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Column(spacing = 2f) {
            Text(Lang.tr("clickgui.clientsetting.title"), 24, OxygenTheme.text)
            Text(Lang.tr("clickgui.clientsetting.subtitle"), 11, OxygenTheme.textMuted)
        }
        val labels = ClientSettingTab.values().map { Lang.tr(it.titleKey) }
        val scale = VirtualCanvas.transform(ScaledResolution(Minecraft.getMinecraft())).scale
        val segWidths = labels.map { TextBridge.measureWidth(it, 13, 0f, scale) + 32f }
        ModeSwitch(
            labels = labels,
            selected = cs.tab.ordinal,
            tags = ClientSettingTab.values().map { "clientsetting:tab:${it.name.lowercase(Locale.ROOT)}" },
            widths = segWidths,
            textSize = 13,
            onSelected = { index -> cs.selectTab(ClientSettingTab.values()[index]) },
            modifier = Modifier.height(42f).width(8f + segWidths.sum())
        )
    }
}

// ------------------------------------------------------------------ Client tab

@Composable
private fun ClientModuleTab(cs: ClientSettingState, controller: SettingsController, revision: Int) {
    val modules = cs.clientModules()
    Row(modifier = Modifier.width(CONTENT_W).height(BODY_INNER_H), align = Align.TOP_START) {
        Column(modifier = Modifier.width(250f).height(BODY_INNER_H), spacing = 0f) {
            Row(
                modifier = Modifier.width(250f).height(20f),
                align = Align.CENTER_START,
                arrange = Arrange.SPACE_BETWEEN
            ) {
                Text(Lang.tr("clickgui.clientsetting.modules"), 11, OxygenTheme.textMuted)
                CountChip(modules.size.toString())
            }
            Spacer(Modifier.height(8f))
            if (modules.isEmpty()) {
                Box(modifier = Modifier.width(250f).height(485f), align = Align.CENTER) {
                    Text(Lang.tr("clickgui.clientsetting.modules_empty"), 13, OxygenTheme.textMuted)
                }
            } else {
                LazyColumn(
                    scroll = cs.moduleScroll,
                    itemCount = modules.size,
                    itemHeight = 38f,
                    itemSpacing = 5f,
                    modifier = Modifier.width(250f).height(485f)
                ) { index ->
                    val module = modules[index]
                    key(module.name) { ClientModuleRow(module, cs, revision) }
                }
            }
        }
        Spacer(Modifier.width(14f))
        Box(modifier = Modifier.width(1f).height(BODY_INNER_H).background(OxygenTheme.cardBorder)) {}
        Spacer(Modifier.width(14f))
        Column(modifier = Modifier.width(535f).height(BODY_INNER_H), spacing = 0f) {
            val module = cs.selectedModule
            if (module == null) {
                Box(modifier = Modifier.width(535f).height(560f), align = Align.CENTER) {
                    Text(Lang.tr("clickgui.settings.select_module"), 15, OxygenTheme.textMuted)
                }
            } else {
                ClientModuleDetail(module, cs, controller, revision)
            }
        }
    }
}

@Composable
private fun ClientModuleRow(module: Module, cs: ClientSettingState, revision: Int) {
    if (revision == Int.MIN_VALUE) return
    val selected = cs.selectedModule === module
    Row(
        modifier = Modifier.fillMaxWidth().height(38f)
            .glass(OxygenTheme.cardGlass(selected = selected, accentBar = selected))
            .cornerRadius(11f)
            .padding(horizontal = 11f)
            .tag("clientsetting:module:${module.name}")
            .clickable { cs.selectModule(module) },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Text(
            SettingFormat.fit(module.name, 14, 165f),
            14,
            if (selected || module.toggle) OxygenTheme.text else OxygenTheme.textMuted
        )
        if (module.noSetToggle) {
            Text("›", 16, OxygenTheme.textMuted)
        } else {
            ToggleSwitch(
                checked = module.toggle,
                onCheckedChange = { cs.toggleModule(module) },
                modifier = Modifier.size(30f, 17f).tag("clientsetting:toggle:${module.name}")
            )
        }
    }
}

@Composable
private fun ClientModuleDetail(
    module: Module,
    cs: ClientSettingState,
    controller: SettingsController,
    revision: Int
) {
    if (revision == Int.MIN_VALUE) return
    Row(modifier = Modifier.fillMaxWidth().height(28f), align = Align.CENTER_START, spacing = 10f) {
        Text(SettingFormat.fit(module.name, 24, 350f), 24, OxygenTheme.text)
        Box(
            modifier = Modifier.height(20f).padding(horizontal = 9f).background(OxygenTheme.accentSoft, 10f),
            align = Align.CENTER
        ) {
            Text(module.category.type, 11, OxygenTheme.accentInk)
        }
    }
    Spacer(Modifier.height(4f))
    Row(
        modifier = Modifier.width(535f).height(22f),
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Text(SettingFormat.fit(describeModule(module), 12, 360f), 12, OxygenTheme.textMuted)
        Row(align = Align.CENTER_START, spacing = 8f) {
            Text(Lang.tr("oxygenui.clickgui.enabled"), 12, OxygenTheme.textMuted)
            if (!module.noSetToggle) {
                ToggleSwitch(
                    checked = module.toggle,
                    onCheckedChange = { cs.toggleModule(module) },
                    modifier = Modifier.size(38f, 22f).tag("clientsetting:enabled")
                )
            }
        }
    }
    Spacer(Modifier.height(10f))
    Box(modifier = Modifier.width(535f).height(1f).background(OxygenTheme.cardBorder)) {}
    Spacer(Modifier.height(12f))
    ScrollColumn(
        scroll = cs.settingsScroll,
        modifier = Modifier.width(535f).height(436f),
        spacing = 8f,
        onUserScroll = { controller.closeAnchoredDialogs() }
    ) {
        SettingsList(
            settings = module.settings,
            controller = controller,
            modifier = Modifier.fillMaxWidth(),
            labelWidth = 290f
        )
    }
}

// ------------------------------------------------------------------ Config tab

@Composable
private fun ClientConfigTab(cs: ClientSettingState, revision: Int) {
    Row(modifier = Modifier.width(CONTENT_W).height(BODY_INNER_H), align = Align.TOP_START) {
        Column(modifier = Modifier.width(280f).height(BODY_INNER_H), spacing = 0f) {
            Row(
                modifier = Modifier.width(280f).height(20f),
                align = Align.CENTER_START,
                arrange = Arrange.SPACE_BETWEEN
            ) {
                Text(Lang.tr("clickgui.clientsetting.config.profiles"), 11, OxygenTheme.textMuted)
                CountChip(cs.profiles.size.toString())
            }
            Spacer(Modifier.height(8f))
            LazyColumn(
                scroll = cs.configScroll,
                itemCount = cs.profiles.size,
                itemHeight = 42f,
                itemSpacing = 5f,
                modifier = Modifier.width(280f).height(346f)
            ) { index ->
                val name = cs.profiles[index]
                key(name) { ClientProfileRow(name, cs, revision) }
            }
            Spacer(Modifier.height(12f))
            Row(modifier = Modifier.width(280f), align = Align.CENTER_START, spacing = 8f) {
                val btnW = (280f - 16f) / 3f
                ActionButton(
                    Lang.tr("clickgui.clientsetting.config.new"), true,
                    Modifier.width(btnW).height(36f).tag("clientsetting:config:new")
                ) { cs.startCreatingProfile() }
                ActionButton(
                    Lang.tr("clickgui.clientsetting.config.folder"), false,
                    Modifier.width(btnW).height(36f).tag("clientsetting:config:folder")
                ) { cs.openProfilesFolder() }
                ActionButton(
                    Lang.tr("clickgui.clientsetting.config.refresh"), false,
                    Modifier.width(btnW).height(36f).tag("clientsetting:config:refresh")
                ) {
                    cs.refreshProfiles()
                    cs.changed()
                }
            }
            if (cs.creatingProfile) {
                Spacer(Modifier.height(10f))
                TextField(
                    state = cs.newName,
                    modifier = Modifier.width(280f).height(38f).tag("clientsetting:config:name"),
                    placeholder = Lang.tr("clickgui.clientsetting.config.new_hint"),
                    textSize = 14
                )
            }
        }
        Spacer(Modifier.width(16f))
        Box(modifier = Modifier.width(1f).height(BODY_INNER_H).background(OxygenTheme.cardBorder)) {}
        Spacer(Modifier.width(16f))
        ClientProfileDetail(cs, revision)
    }
}

@Composable
private fun ClientProfileRow(name: String, cs: ClientSettingState, revision: Int) {
    if (revision == Int.MIN_VALUE) return
    val active = name == ConfigManager.activeProfile
    val selected = name == cs.selectedProfile
    Row(
        modifier = Modifier.fillMaxWidth().height(42f)
            .glass(OxygenTheme.cardGlass(selected = selected || active))
            .cornerRadius(11f)
            .padding(horizontal = 11f)
            .tag("clientsetting:profile:$name")
            .clickable { cs.selectProfile(name) },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Row(align = Align.CENTER_START, spacing = 8f) {
            Canvas(modifier = Modifier.size(14f, 14f)) { canvas: Canvas2D, n: Node ->
                val cx = n.x + n.w * 0.5f
                val cy = n.y + n.h * 0.5f
                if (active) {
                    canvas.circleOutline(cx, cy, 6f, 0x6693AAFF, 1.4f)
                    canvas.circle(cx, cy, 3.5f, OxygenTheme.accent)
                } else {
                    canvas.circle(cx, cy, 4f, 0x66A7ADBA)
                }
            }
            Text(
                SettingFormat.fit(name, 14, 130f),
                14,
                if (active || selected) OxygenTheme.text else OxygenTheme.textMuted
            )
        }
        val meta = profileMeta(cs.profileStats[name]?.moduleCount ?: 0, active)
        Text(SettingFormat.fit(meta, 10, 98f), 10, if (active) OxygenTheme.accentInk else OxygenTheme.textMuted)
    }
}

private fun profileMeta(count: Int, active: Boolean): String {
    return if (active) {
        Lang.tr("clickgui.clientsetting.config.active_meta", count)
    } else {
        Lang.tr("clickgui.clientsetting.config.modules_meta", count)
    }
}

@Composable
private fun ClientProfileDetail(cs: ClientSettingState, revision: Int) {
    if (revision == Int.MIN_VALUE) return
    val profile = cs.selectedProfile
    val active = profile == ConfigManager.activeProfile
    val innerW = 470f
    Column(
        modifier = Modifier.width(502f).height(BODY_INNER_H).padding(horizontal = 16f, vertical = 14f)
            .glass(OxygenTheme.cardGlass())
            .cornerRadius(16f),
        spacing = 0f
    ) {
        Row(align = Align.CENTER_START, spacing = 10f) {
            Text(SettingFormat.fit(profile, 22, 310f), 22, OxygenTheme.text)
            if (active) {
                Box(
                    modifier = Modifier.height(20f).padding(horizontal = 9f).background(OxygenTheme.accentSoft, 10f),
                    align = Align.CENTER
                ) {
                    Text(Lang.tr("clickgui.clientsetting.config.current"), 11, OxygenTheme.accentInk)
                }
            }
        }
        Spacer(Modifier.height(5f))
        Text(
            Lang.tr(if (active) "clickgui.clientsetting.config.active_desc" else "clickgui.clientsetting.config.inactive_desc"),
            12,
            OxygenTheme.textMuted
        )
        Spacer(Modifier.height(14f))
        Row(modifier = Modifier.width(innerW), align = Align.TOP_START, spacing = 10f) {
            val statW = (innerW - 20f) / 3f
            val stats = cs.profileStats[profile]
            val moduleCount = (stats?.moduleCount ?: 0).toString()
            val fileCount = (stats?.fileCount ?: 0).toString()
            val updated = if (stats != null && stats.fileCount > 0 && stats.updatedAt > 0L) {
                SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(stats.updatedAt))
            } else "-"
            StatBox(moduleCount, Lang.tr("clickgui.clientsetting.config.modules"), statW)
            StatBox(fileCount, Lang.tr("clickgui.clientsetting.config.files"), statW)
            StatBox(updated, Lang.tr("clickgui.clientsetting.config.updated"), statW)
        }
        Spacer(Modifier.height(14f))
        Row(align = Align.CENTER_START, spacing = 7f) {
            ActionButton(
                Lang.tr("clickgui.clientsetting.config.save"), true,
                Modifier.width(112f).height(36f).tag("clientsetting:config:save")
            ) { cs.configAction("save") }
            ActionButton(
                Lang.tr("clickgui.clientsetting.config.load"), false,
                Modifier.width(112f).height(36f).tag("clientsetting:config:load")
            ) { cs.configAction("load") }
            ActionButton(
                Lang.tr("clickgui.clientsetting.config.duplicate"), false,
                Modifier.width(112f).height(36f).tag("clientsetting:config:duplicate")
            ) { cs.configAction("duplicate") }
            ActionButton(
                Lang.tr("clickgui.clientsetting.config.delete"), false,
                Modifier.width(112f).height(36f).tag("clientsetting:config:delete"), danger = true
            ) { cs.configAction("delete") }
        }
        Spacer(Modifier.height(288f))
        Box(modifier = Modifier.width(innerW).height(1f).background(OxygenTheme.cardBorder)) {}
        Spacer(Modifier.height(8f))
        val status = cs.statusText
        if (status != null) {
            Text(
                SettingFormat.fit(status, 11, innerW),
                11,
                if (cs.statusError) OxygenTheme.danger else OxygenTheme.textMuted
            )
        } else {
            Text(SettingFormat.fit(Lang.tr("clickgui.clientsetting.config.footer"), 11, innerW), 11, OxygenTheme.textMuted)
        }
    }
}

@Composable
private fun StatBox(value: String, label: String, width: Float) {
    Column(
        modifier = Modifier.width(width).height(58f).padding(horizontal = 12f, vertical = 8f)
            .background(OxygenTheme.slot, 11f)
            .border(OxygenTheme.slotBorder, 1f),
        spacing = 2f
    ) {
        Text(SettingFormat.fit(value, 17, width - 24f), 17, OxygenTheme.text)
        Text(SettingFormat.fit(label, 10, width - 24f), 10, OxygenTheme.textMuted)
    }
}

// ------------------------------------------------------------------ About tab

@Composable
private fun ClientAboutTab(cs: ClientSettingState) {
    Box(modifier = Modifier.width(CONTENT_W).height(BODY_INNER_H), align = Align.TOP_CENTER) {
        Column(modifier = Modifier.width(640f), align = Align.TOP_CENTER, spacing = 0f) {
            Spacer(Modifier.height(16f))
            Box(
                modifier = Modifier.height(44f).padding(horizontal = 24f)
                    .background(OxygenTheme.accentStrong, 14f)
                    .border(0x33FFFFFF, 1f),
                align = Align.CENTER
            ) {
                Text("OXYGEN", 19, 0xFFFFFFFF.toInt())
            }
            Spacer(Modifier.height(12f))
            Text(Lang.tr("clickgui.clientsetting.about.subtitle"), 13, OxygenTheme.textMuted)
            Spacer(Modifier.height(12f))
            for (line in wrapText(Lang.tr("clickgui.clientsetting.about.desc"), 13, 560f)) {
                Text(line, 13, OxygenTheme.text)
                Spacer(Modifier.height(4f))
            }
            Spacer(Modifier.height(10f))
            Row(align = Align.CENTER_START, spacing = 10f) {
                AboutTag(Lang.tr("clickgui.clientsetting.about.version"), true)
                AboutTag(Lang.tr("clickgui.clientsetting.about.minecraft"), false)
                AboutTag(Lang.tr("clickgui.clientsetting.about.license_tag"), false)
            }
            Spacer(Modifier.height(14f))
            Row(align = Align.CENTER_START, spacing = 10f) {
                AboutLink(Lang.tr("clickgui.clientsetting.about.github"), "clientsetting:about:github") {
                    cs.openUrl("https://github.com/TheRainbow233/Oxygen")
                }
                AboutLink(Lang.tr("clickgui.clientsetting.about.license"), "clientsetting:about:license") {
                    cs.openFile(File(System.getProperty("user.dir"), "LICENSE"))
                }
                AboutLink(Lang.tr("clickgui.clientsetting.about.docs"), "clientsetting:about:docs") {
                    cs.openFile(File(System.getProperty("user.dir"), "README.md"))
                }
            }
            Spacer(Modifier.height(18f))
            Text(Lang.tr("clickgui.clientsetting.about.foot"), 11, OxygenTheme.textMuted)
        }
    }
}

@Composable
private fun AboutTag(label: String, accent: Boolean) {
    Box(
        modifier = Modifier.height(28f).padding(horizontal = 13f)
            .background(if (accent) OxygenTheme.accentSoft else OxygenTheme.slot, 14f)
            .border(if (accent) 0x3393AAFF else OxygenTheme.slotBorder, 1f),
        align = Align.CENTER
    ) {
        Text(label, 11, if (accent) OxygenTheme.accentInk else OxygenTheme.textMuted)
    }
}

@Composable
private fun AboutLink(label: String, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.height(36f).padding(horizontal = 14f)
            .glass(OxygenTheme.controlChipGlass(false))
            .cornerRadius(11f)
            .tag(tag)
            .clickable(onClick),
        align = Align.CENTER
    ) {
        Row(align = Align.CENTER_START, spacing = 6f) {
            Text(label, 12, OxygenTheme.text)
            Text("›", 13, OxygenTheme.textMuted)
        }
    }
}

// ------------------------------------------------------------------ shared widgets / helpers

@Composable
private fun CountChip(text: String) {
    Box(
        modifier = Modifier.height(18f).padding(horizontal = 8f)
            .background(OxygenTheme.slot, 9f)
            .border(OxygenTheme.slotBorder, 1f),
        align = Align.CENTER
    ) {
        Text(text, 10, OxygenTheme.textMuted)
    }
}

@Composable
private fun ActionButton(
    label: String,
    primary: Boolean,
    modifier: UiModifier = Modifier.None,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val base = if (modifier.height == null) modifier.height(38f) else modifier
    Button(
        label,
        onClick,
        modifier = base,
        primary = primary,
        textSize = 13,
        danger = danger
    )
}

private fun describeModule(module: Module): String {
    val key = "clickgui.module.${module.name}.desc"
    val text = Lang.tr(key)
    return if (text == key) Lang.tr("clickgui.module.fallback", module.category.type) else text
}

private fun wrapText(text: String, size: Int, maxWidth: Float): List<String> {
    if (text.isEmpty() || TextBridge.measureWidth(text, size, 0f, 1f) <= maxWidth) return listOf(text)
    val lines = ArrayList<String>()
    val current = StringBuilder()
    var index = 0
    while (index < text.length) {
        val cp = text.codePointAt(index)
        val glyph = String(Character.toChars(cp))
        if (current.isNotEmpty() && TextBridge.measureWidth(current.toString() + glyph, size, 0f, 1f) > maxWidth) {
            lines.add(current.toString())
            current.setLength(0)
        }
        current.append(glyph)
        index += Character.charCount(cp)
    }
    if (current.isNotEmpty()) lines.add(current.toString())
    return lines
}
