package org.oxygen.gui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import org.oxygen.graphics.core.ColorUtil
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render2d.IconBridge
import org.oxygen.module.setting.settings.BooleanSetting
import org.oxygen.module.setting.settings.ColorSetting
import org.oxygen.module.setting.settings.ItemSetting
import org.oxygen.module.setting.settings.ListSelectionMode
import org.oxygen.module.setting.settings.ListSetting
import org.oxygen.module.setting.settings.ModeSetting
import org.oxygen.module.setting.settings.NumberSetting
import org.oxygen.module.setting.Setting
import org.oxygen.module.setting.settings.TextSetting
import org.oxygen.gui.components.Slider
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
import org.oxygen.graphics.compose.TextFieldState
import org.oxygen.graphics.compose.UiModifier
import org.oxygen.gui.theme.OxygenTheme
import org.oxygen.utils.Lang

/** Row geometry for [SettingsList]; [Compact] is the dense variant used by the HUD editor submenu. */
private class SettingsMetrics(
    val compact: Boolean,
    val labelSize: Int,
    val emptySize: Int,
    val listSpacing: Float,
    val rowHeight: Float,
    val rowPadH: Float,
    val cardRadius: Float,
    val toggleW: Float,
    val toggleH: Float,
    val numberHeight: Float,
    val numberPadV: Float,
    val numberHeaderH: Float,
    val numberSpacer: Float,
    val sliderHeight: Float,
    val valueChipHeight: Float,
    val valueChipPadH: Float,
    val valueChipRadius: Float,
    val valueChipText: Int,
    val textHeight: Float,
    val textPadV: Float,
    val textHeaderH: Float,
    val textSpacer: Float,
    val fieldHeight: Float,
    val fieldTextSize: Int,
    val counterSize: Int,
    val chipHeight: Float,
    val chipPadH: Float,
    val chipRadius: Float,
    val chipText: Int,
    val chipIconSize: Float,
    val chipGap: Float,
    val summarySize: Int,
    val summaryWidth: Float,
    val swatchSize: Float,
    val swatchRadius: Float,
    val itemIconSize: Float,
    val itemIconRadius: Float,
    val itemText: Int,
    val itemPadH: Float
) {
    companion object {
        val Regular = SettingsMetrics(
            compact = false,
            labelSize = 15,
            emptySize = 15,
            listSpacing = 8f,
            rowHeight = 44f,
            rowPadH = 14f,
            cardRadius = OxygenTheme.cardRadius,
            toggleW = 38f,
            toggleH = 22f,
            numberHeight = 68f,
            numberPadV = 9f,
            numberHeaderH = 20f,
            numberSpacer = 5f,
            sliderHeight = 24f,
            valueChipHeight = 20f,
            valueChipPadH = 8f,
            valueChipRadius = 7f,
            valueChipText = 12,
            textHeight = 76f,
            textPadV = 10f,
            textHeaderH = 18f,
            textSpacer = 6f,
            fieldHeight = 32f,
            fieldTextSize = 14,
            counterSize = 11,
            chipHeight = 30f,
            chipPadH = 10f,
            chipRadius = 10f,
            chipText = 13,
            chipIconSize = 14f,
            chipGap = 6f,
            summarySize = 13,
            summaryWidth = 150f,
            swatchSize = 16f,
            swatchRadius = 5f,
            itemIconSize = 20f,
            itemIconRadius = 5f,
            itemText = 12,
            itemPadH = 8f
        )
        val Compact = SettingsMetrics(
            compact = true,
            labelSize = 12,
            emptySize = 12,
            listSpacing = 4f,
            rowHeight = 32f,
            rowPadH = 10f,
            cardRadius = 9f,
            toggleW = 28f,
            toggleH = 16f,
            numberHeight = 44f,
            numberPadV = 5f,
            numberHeaderH = 16f,
            numberSpacer = 2f,
            sliderHeight = 16f,
            valueChipHeight = 16f,
            valueChipPadH = 6f,
            valueChipRadius = 5f,
            valueChipText = 10,
            textHeight = 52f,
            textPadV = 6f,
            textHeaderH = 14f,
            textSpacer = 3f,
            fieldHeight = 22f,
            fieldTextSize = 10,
            counterSize = 9,
            chipHeight = 20f,
            chipPadH = 7f,
            chipRadius = 7f,
            chipText = 10,
            chipIconSize = 10f,
            chipGap = 4f,
            summarySize = 10,
            summaryWidth = 110f,
            swatchSize = 11f,
            swatchRadius = 3.5f,
            itemIconSize = 14f,
            itemIconRadius = 4f,
            itemText = 10,
            itemPadH = 6f
        )

        fun of(compact: Boolean): SettingsMetrics = if (compact) Compact else Regular
    }
}

private fun settingRank(setting: Setting<*>): Int = when (setting) {
    is NumberSetting -> 0
    is TextSetting -> 1
    is ModeSetting -> 2
    is ListSetting -> 2
    is ItemSetting -> 3
    is ColorSetting -> 4
    is BooleanSetting -> 5
    else -> 6
}

@Composable
fun SettingsList(
    settings: List<Setting<*>>,
    controller: SettingsController,
    modifier: UiModifier = Modifier.None,
    labelWidth: Float = 0f,
    compact: Boolean = false
) {
    val revision = controller.revision
    val metrics = SettingsMetrics.of(compact)
    val visible = settings.filter { it.isVisible() }.sortedBy { settingRank(it) }
    Column(modifier = modifier, spacing = metrics.listSpacing) {
        if (visible.isEmpty()) {
            Text(Lang.tr("clickgui.settings.no_settings"), metrics.emptySize, OxygenTheme.textMuted)
        }
        for (setting in visible) {
            key(setting) {
                SettingRow(setting, controller, revision, labelWidth, metrics)
            }
        }
    }
}

@Composable
private fun SettingRow(
    setting: Setting<*>,
    controller: SettingsController,
    revision: Int,
    labelWidth: Float,
    metrics: SettingsMetrics
) {
    val label = if (labelWidth > 0f) SettingFormat.fit(setting.name, metrics.labelSize, labelWidth) else setting.name
    when (setting) {
        is BooleanSetting -> BooleanSettingRow(setting, controller, revision, label, metrics)
        is NumberSetting -> NumberSettingRow(setting, controller, revision, label, metrics)
        is ModeSetting -> ModeSettingRow(setting, controller, revision, label, metrics)
        is ListSetting -> ListSettingRow(setting, controller, revision, label, metrics)
        is TextSetting -> TextSettingRow(setting, controller, revision, label, metrics)
        is ColorSetting -> ColorSettingRow(setting, controller, revision, label, metrics)
        is ItemSetting -> ItemSettingRow(setting, controller, revision, label, metrics)
        else -> {}
    }
}

private fun UiModifier.glassCard(metrics: SettingsMetrics, open: Boolean = false, selected: Boolean = false): UiModifier =
    this.glass(if (open || selected) OxygenTheme.cardGlass(selected = true) else OxygenTheme.cardGlass())
        .cornerRadius(metrics.cardRadius)

@Composable
private fun BooleanSettingRow(
    set: BooleanSetting,
    controller: SettingsController,
    revision: Int,
    label: String,
    metrics: SettingsMetrics
) {
    if (revision == Int.MIN_VALUE) return
    val checked = set.value
    Row(
        modifier = Modifier.fillMaxWidth().height(metrics.rowHeight)
            .glassCard(metrics)
            .padding(horizontal = metrics.rowPadH)
            .tag("setting:${set.name}")
            .clickable {
                set.value = !set.value
                controller.changed()
            },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Text(label, metrics.labelSize, OxygenTheme.text)
        ToggleSwitch(
            checked = checked,
            onCheckedChange = {
                set.value = it
                controller.changed()
            },
            modifier = Modifier.size(metrics.toggleW, metrics.toggleH)
        )
    }
}

@Composable
private fun NumberSettingRow(
    set: NumberSetting,
    controller: SettingsController,
    revision: Int,
    label: String,
    metrics: SettingsMetrics
) {
    if (revision == Int.MIN_VALUE) return
    val percent = SettingFormat.percentOf(set)
    val valueText = SettingFormat.format(set, set.value)
    Column(
        modifier = Modifier.fillMaxWidth().height(metrics.numberHeight)
            .glassCard(metrics)
            .padding(horizontal = metrics.rowPadH, vertical = metrics.numberPadV)
            .tag("setting:${set.name}"),
        spacing = 0f
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(metrics.numberHeaderH),
            align = Align.CENTER_START,
            arrange = Arrange.SPACE_BETWEEN
        ) {
            Text(label, metrics.labelSize, OxygenTheme.text)
            Box(
                modifier = Modifier.height(metrics.valueChipHeight).padding(horizontal = metrics.valueChipPadH)
                    .background(OxygenTheme.accentSoft, metrics.valueChipRadius)
                    .border(0x2B7B98FF, 1f),
                align = Align.CENTER
            ) {
                Text(valueText, metrics.valueChipText, OxygenTheme.accentInk)
            }
        }
        Spacer(Modifier.height(metrics.numberSpacer))
        Slider(
            value = percent,
            onValueChange = { t ->
                val raw = set.minValue + (set.maxValue - set.minValue) * t
                set.value = SettingFormat.snap(set, raw)
                controller.changed()
            },
            modifier = Modifier.fillMaxWidth().height(metrics.sliderHeight).tag("setting:${set.name}:slider"),
            compact = metrics.compact
        )
    }
}

@Composable
private fun ModeSettingRow(
    set: ModeSetting,
    controller: SettingsController,
    revision: Int,
    label: String,
    metrics: SettingsMetrics
) {
    if (revision == Int.MIN_VALUE) return
    val current = set.value
    val open = controller.openMode === set
    Row(
        modifier = Modifier.fillMaxWidth().height(metrics.rowHeight)
            .glassCard(metrics, open = open)
            .padding(horizontal = metrics.rowPadH)
            .tag("setting:${set.name}")
            .clickable { controller.openModeDialog(set) },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Text(label, metrics.labelSize, OxygenTheme.text)
        Box(
            modifier = Modifier.height(metrics.chipHeight).padding(horizontal = metrics.chipPadH)
                .glass(OxygenTheme.controlChipGlass(open))
                .cornerRadius(metrics.chipRadius)
                .tag("setting:${set.name}:chip")
                .onPlaced { node -> controller.updateAnchor(set, node.x, node.y, node.w, node.h) }
                .clickable { controller.openModeDialog(set) },
            align = Align.CENTER
        ) {
            Row(align = Align.CENTER_START, spacing = metrics.chipGap) {
                Text(current, metrics.chipText, OxygenTheme.accentInk)
                Icon(
                    OxygenIcons.EXPAND, metrics.chipText, OxygenTheme.textMuted,
                    Modifier.size(metrics.chipIconSize, metrics.chipIconSize)
                )
            }
        }
    }
}

@Composable
private fun ListSettingRow(
    set: ListSetting,
    controller: SettingsController,
    revision: Int,
    label: String,
    metrics: SettingsMetrics
) {
    if (revision == Int.MIN_VALUE) return
    val summary = SettingFormat.fit(listSummary(set), metrics.summarySize, metrics.summaryWidth)
    val open = controller.openList === set
    Row(
        modifier = Modifier.fillMaxWidth().height(metrics.rowHeight)
            .glassCard(metrics, open = open)
            .padding(horizontal = metrics.rowPadH)
            .tag("setting:${set.name}")
            .clickable { controller.openListDialog(set) },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Text(label, metrics.labelSize, OxygenTheme.text)
        Box(
            modifier = Modifier.height(metrics.chipHeight).padding(horizontal = metrics.chipPadH)
                .glass(OxygenTheme.controlChipGlass(open))
                .cornerRadius(metrics.chipRadius)
                .tag("setting:${set.name}:chip")
                .onPlaced { node -> controller.updateAnchor(set, node.x, node.y, node.w, node.h) }
                .clickable { controller.openListDialog(set) },
            align = Align.CENTER
        ) {
            Row(align = Align.CENTER_START, spacing = metrics.chipGap) {
                Text(summary, metrics.chipText, OxygenTheme.accentInk)
                Icon(
                    OxygenIcons.EXPAND, metrics.chipText, OxygenTheme.textMuted,
                    Modifier.size(metrics.chipIconSize, metrics.chipIconSize)
                )
            }
        }
    }
}

private fun listSummary(set: ListSetting): String {
    val selected = set.value
    if (selected.isEmpty()) return Lang.tr("clickgui.list.empty")
    if (set.mode == ListSelectionMode.SINGLE) return selected.first()
    if (selected.size == 1) return selected.first()
    return Lang.tr("clickgui.list.selected_count", selected.size)
}

@Composable
private fun TextSettingRow(
    set: TextSetting,
    controller: SettingsController,
    revision: Int,
    label: String,
    metrics: SettingsMetrics
) {
    if (revision == Int.MIN_VALUE) return
    val state = remember(set) { TextFieldState(set.value, set.maxLength) }
    if (state.value != set.value) {
        state.set(set.value)
    }
    Column(
        modifier = Modifier.fillMaxWidth().height(metrics.textHeight)
            .glassCard(metrics)
            .padding(horizontal = metrics.rowPadH, vertical = metrics.textPadV)
            .tag("setting:${set.name}"),
        spacing = 0f
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(metrics.textHeaderH),
            align = Align.CENTER_START,
            arrange = Arrange.SPACE_BETWEEN
        ) {
            Text(label, metrics.labelSize, OxygenTheme.text)
            Text("${set.value.length} / ${set.maxLength}", metrics.counterSize, OxygenTheme.textDim)
        }
        Spacer(Modifier.height(metrics.textSpacer))
        TextField(
            state = state,
            modifier = Modifier.fillMaxWidth().height(metrics.fieldHeight).tag("setting:${set.name}:field"),
            placeholder = Lang.tr("clickgui.text.placeholder"),
            textSize = metrics.fieldTextSize,
            onValueChange = { next ->
                set.value = next
                controller.changed()
            }
        )
    }
}

@Composable
private fun ColorSettingRow(
    set: ColorSetting,
    controller: SettingsController,
    revision: Int,
    label: String,
    metrics: SettingsMetrics
) {
    if (revision == Int.MIN_VALUE) return
    val rgb = set.rgb
    val hex = SettingFormat.hexColor(rgb)
    Row(
        modifier = Modifier.fillMaxWidth().height(metrics.rowHeight)
            .glassCard(metrics)
            .padding(horizontal = metrics.rowPadH)
            .tag("setting:${set.name}")
            .clickable { controller.openColorDialog(set) },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Text(label, metrics.labelSize, OxygenTheme.text)
        Box(
            modifier = Modifier.height(metrics.chipHeight).padding(horizontal = metrics.chipPadH)
                .glass(OxygenTheme.controlChipGlass(false))
                .cornerRadius(metrics.chipRadius)
                .tag("setting:${set.name}:chip")
                .clickable { controller.openColorDialog(set) },
            align = Align.CENTER
        ) {
            Row(align = Align.CENTER_START, spacing = metrics.chipGap) {
                Text(hex, metrics.chipText, OxygenTheme.textSecondary)
                Canvas(modifier = Modifier.size(metrics.swatchSize, metrics.swatchSize)) { canvas: Canvas2D, n ->
                    canvas.roundRect(n.x, n.y, n.w, n.h, metrics.swatchRadius, ColorUtil.scaleAlpha(0xFF shl 24 or rgb, n.composedAlpha))
                    canvas.outline(n.x, n.y, n.w, n.h, metrics.swatchRadius, ColorUtil.scaleAlpha(0xE6FFFFFF.toInt(), n.composedAlpha), if (metrics.compact) 1f else 1.5f)
                }
            }
        }
    }
}

@Composable
private fun ItemSettingRow(
    set: ItemSetting,
    controller: SettingsController,
    revision: Int,
    label: String,
    metrics: SettingsMetrics
) {
    if (revision == Int.MIN_VALUE) return
    val selected = set.value
    val inset = if (metrics.compact) 1f else 1.5f
    Row(
        modifier = Modifier.fillMaxWidth().height(metrics.rowHeight)
            .glassCard(metrics)
            .padding(horizontal = metrics.rowPadH)
            .tag("setting:${set.name}")
            .clickable { controller.openItemDialog(set) },
        align = Align.CENTER_START,
        arrange = Arrange.SPACE_BETWEEN
    ) {
        Text(label, metrics.labelSize, OxygenTheme.text)
        Box(
            modifier = Modifier.height(metrics.chipHeight).padding(horizontal = metrics.itemPadH)
                .glass(OxygenTheme.controlChipGlass(false))
                .cornerRadius(metrics.chipRadius)
                .tag("setting:${set.name}:chip")
                .clickable { controller.openItemDialog(set) },
            align = Align.CENTER
        ) {
            Row(align = Align.CENTER_START, spacing = metrics.chipGap) {
                for (stack in selected.take(3)) {
                    Canvas(modifier = Modifier.size(metrics.itemIconSize, metrics.itemIconSize)) { canvas: Canvas2D, n ->
                        val a = n.composedAlpha
                        canvas.roundRect(n.x, n.y, n.w, n.h, metrics.itemIconRadius, ColorUtil.scaleAlpha(0x1AFFFFFF, a))
                        IconBridge.drawItem(canvas, stack, n.x + inset, n.y + inset, n.w - inset * 2f, n.h - inset * 2f, ColorUtil.scaleAlpha(0xFFFFFFFF.toInt(), a))
                        canvas.outline(n.x, n.y, n.w, n.h, metrics.itemIconRadius, ColorUtil.scaleAlpha(OxygenTheme.cardBorder, a), 1f)
                    }
                }
                Text(selected.size.toString(), metrics.itemText, OxygenTheme.accentInk)
                Icon(
                    OxygenIcons.EXPAND, metrics.chipText, OxygenTheme.textMuted,
                    Modifier.size(metrics.chipIconSize, metrics.chipIconSize)
                )
            }
        }
    }
}
