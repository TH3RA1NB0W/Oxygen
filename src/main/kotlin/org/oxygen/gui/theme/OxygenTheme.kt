package org.oxygen.gui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.oxygen.graphics.compose.GlassSpec
import org.oxygen.graphics.compose.HoverPalette

/**
 * Dark glassmorphism token source of truth (design/clickgui-glass-design.md §4.1 /
 * `design/clickgui-glass-design.html` root `:root` variables).
 */
private object DarkTokens {
    val glassTint: Int = 0xA8182136.toInt()
    val glassSolid: Int = 0xF2141C2E.toInt()
    val glassBorder: Int = 0x26FFFFFF
    val slot: Int = 0x0BFFFFFF
    val slotBorder: Int = 0x16FFFFFF
    val accent: Int = 0xFF7B98FF.toInt()
    val accentSoft: Int = 0x337B98FF
    val accentStrong: Int = 0xFF5B7CFA.toInt()
    val accentSofter: Int = 0x1A7B98FF
    val accentInk: Int = 0xFFA9BDFF.toInt()
    val text: Int = 0xFFEDF2FF.toInt()
    val textSecondary: Int = 0xFFC7D2EC.toInt()
    val textMuted: Int = 0xFF8E9BB8.toInt()
    val textDim: Int = 0xFF6B7896.toInt()
    val warn: Int = 0xFFF0C36A.toInt()
    val danger: Int = 0xFFFF8585.toInt()
    val success: Int = 0xFF5AD6A0.toInt()
    val controlBg: Int = 0x13FFFFFF
    val controlHover: Int = 0x1FFFFFFF
    val controlActive: Int = 0x337B98FF

    val shellTop: Int = 0xA8182136.toInt()
    val shellBottom: Int = 0xB80F1627.toInt()
    val shellFallback: Int = 0xF2141C2E.toInt()
    val shellBorder: Int = 0x26FFFFFF
    val shellRim: Int = 0x52FFFFFF
    val shellAmbient: Int = 0x336080FF

    val slabSidebar: Int = 0x420A101E
    val slabModule: Int = 0x08FFFFFF
    val slabSettings: Int = 0x06FFFFFF
    val slabBorder: Int = 0x16FFFFFF
    val slabHighlight: Int = 0x1AFFFFFF
    val slabInner: Int = 0x08FFFFFF

    val card: Int = 0x0CFFFFFF
    val cardHover: Int = 0x16FFFFFF
    val cardBorder: Int = 0x16FFFFFF
    val cardBorderHover: Int = 0x2BFFFFFF
    val cardRim: Int = 0x20FFFFFF
    val cardRimSelected: Int = 0x30FFFFFF
    val cardInner: Int = 0x08FFFFFF
    val chipRim: Int = 0x2AFFFFFF
    val chipRimOpen: Int = 0x42FFFFFF
    val chipInner: Int = 0x08FFFFFF
    /** Flat hover wash for surfaces without a dedicated hover surface. */
    val wash: Int = 0x17FFFFFF
    val track: Int = 0x1CFFFFFF
    val switchOff: Int = 0x29FFFFFF
    val switchKnob: Int = 0xFFF7F9FF.toInt()
    val scrollBar: Int = 0x6BC8D6FF

    val popupTop: Int = 0xE6242F4A.toInt()
    val popupBottom: Int = 0xED182034.toInt()
    val popupSolid: Int = 0xF2182034.toInt()
    val popupBorder: Int = 0x2EFFFFFF
    val popupRim: Int = 0x61FFFFFF
    val popupGlow: Int = 0x7510182E.toInt()

    val shellGlass: GlassSpec = GlassSpec(
        topColor = shellTop, bottomColor = shellBottom, borderColor = shellBorder,
        rimHighlight = shellRim, innerLineColor = 0x12FFFFFF, bevelHeight = 9f,
        glowColor = shellAmbient, glowBlur = 28f, glowOffsetY = 4f, hoverTint = 0x00000000
    )

    val popupGlass: GlassSpec = GlassSpec(
        topColor = popupTop, bottomColor = popupBottom, borderColor = popupBorder,
        rimHighlight = popupRim, innerLineColor = 0x14FFFFFF, bevelHeight = 8f,
        glowColor = popupGlow, glowBlur = 24f, glowOffsetY = 5f, hoverTint = 0x00000000
    )

    val gliderGlass: GlassSpec = GlassSpec(
        topColor = 0xF25B7CFA.toInt(), bottomColor = 0xF25B7CFA.toInt(), borderColor = 0x52FFFFFF,
        rimHighlight = 0x42FFFFFF, innerLineColor = 0x14FFFFFF, bevelHeight = 6f,
        glowColor = 0x4E5B7CFA, glowBlur = 13f, glowOffsetY = 3f, hoverTint = 0x00000000
    )
}

/**
 * Live ClickGui glass palette. Composables/painters read these fields (snapshot-backed
 * `mutableStateOf`, so theme reads inside compositions subscribe and recompose on switch;
 * Canvas draw blocks re-read every frame). [applyPalette] swaps between [DarkTokens] and
 * [OxygenThemeLight]; geometry (`ClickGuiMetrics` + radii) is shared by both palettes.
 */
object OxygenTheme {
    var glassTint by mutableStateOf(DarkTokens.glassTint)
    var glassSolid by mutableStateOf(DarkTokens.glassSolid)
    var glassBorder by mutableStateOf(DarkTokens.glassBorder)
    var slot by mutableStateOf(DarkTokens.slot)
    var slotBorder by mutableStateOf(DarkTokens.slotBorder)
    var accent by mutableStateOf(DarkTokens.accent)
    var accentSoft by mutableStateOf(DarkTokens.accentSoft)
    var accentStrong by mutableStateOf(DarkTokens.accentStrong)
    var accentSofter by mutableStateOf(DarkTokens.accentSofter)
    var accentInk by mutableStateOf(DarkTokens.accentInk)
    var text by mutableStateOf(DarkTokens.text)
    var textSecondary by mutableStateOf(DarkTokens.textSecondary)
    var textMuted by mutableStateOf(DarkTokens.textMuted)
    var textDim by mutableStateOf(DarkTokens.textDim)
    var warn by mutableStateOf(DarkTokens.warn)
    var danger by mutableStateOf(DarkTokens.danger)
    var success by mutableStateOf(DarkTokens.success)
    var controlBg by mutableStateOf(DarkTokens.controlBg)
    var controlHover by mutableStateOf(DarkTokens.controlHover)
    var controlActive by mutableStateOf(DarkTokens.controlActive)
    var shellTop by mutableStateOf(DarkTokens.shellTop)
    var shellBottom by mutableStateOf(DarkTokens.shellBottom)
    var shellFallback by mutableStateOf(DarkTokens.shellFallback)
    var shellBorder by mutableStateOf(DarkTokens.shellBorder)
    var shellRim by mutableStateOf(DarkTokens.shellRim)
    var shellAmbient by mutableStateOf(DarkTokens.shellAmbient)
    var slabSidebar by mutableStateOf(DarkTokens.slabSidebar)
    var slabModule by mutableStateOf(DarkTokens.slabModule)
    var slabSettings by mutableStateOf(DarkTokens.slabSettings)
    var slabBorder by mutableStateOf(DarkTokens.slabBorder)
    var slabHighlight by mutableStateOf(DarkTokens.slabHighlight)
    var slabInner by mutableStateOf(DarkTokens.slabInner)
    var card by mutableStateOf(DarkTokens.card)
    var cardHover by mutableStateOf(DarkTokens.cardHover)
    var cardBorder by mutableStateOf(DarkTokens.cardBorder)
    var cardBorderHover by mutableStateOf(DarkTokens.cardBorderHover)
    var cardRim by mutableStateOf(DarkTokens.cardRim)
    var cardRimSelected by mutableStateOf(DarkTokens.cardRimSelected)
    var cardInner by mutableStateOf(DarkTokens.cardInner)
    var chipRim by mutableStateOf(DarkTokens.chipRim)
    var chipRimOpen by mutableStateOf(DarkTokens.chipRimOpen)
    var chipInner by mutableStateOf(DarkTokens.chipInner)
    var wash by mutableStateOf(DarkTokens.wash)
    var track by mutableStateOf(DarkTokens.track)
    var switchOff by mutableStateOf(DarkTokens.switchOff)
    var switchKnob by mutableStateOf(DarkTokens.switchKnob)
    var scrollBar by mutableStateOf(DarkTokens.scrollBar)
    var popupTop by mutableStateOf(DarkTokens.popupTop)
    var popupBottom by mutableStateOf(DarkTokens.popupBottom)
    var popupSolid by mutableStateOf(DarkTokens.popupSolid)
    var popupBorder by mutableStateOf(DarkTokens.popupBorder)
    var popupRim by mutableStateOf(DarkTokens.popupRim)
    var popupGlow by mutableStateOf(DarkTokens.popupGlow)

    var shellGlass by mutableStateOf(DarkTokens.shellGlass)
    var popupGlass by mutableStateOf(DarkTokens.popupGlass)
    var gliderGlass by mutableStateOf(DarkTokens.gliderGlass)

    fun slabGlass(base: Int): GlassSpec = GlassSpec(
        topColor = base, bottomColor = base, borderColor = slabBorder,
        rimHighlight = slabHighlight, innerLineColor = slabInner, bevelHeight = 5f,
        hoverTint = 0x00000000
    )

    /** Accent-derived tint at a fixed alpha byte (keeps selected/chip states palette-consistent). */
    private fun accentTint(alpha: Int): Int = (accent and 0xFFFFFF) or (alpha shl 24)

    fun cardGlass(selected: Boolean = false, accentBar: Boolean = false): GlassSpec = GlassSpec(
        topColor = if (selected) accentTint(0x2E) else card,
        bottomColor = if (selected) accentTint(0x1E) else card,
        borderColor = if (selected) accentTint(0x52) else cardBorder,
        rimHighlight = if (selected) cardRimSelected else cardRim,
        innerLineColor = cardInner, bevelHeight = 5f,
        hoverTint = 0x00000000,
        hoverTopColor = if (selected) accentTint(0x40) else cardHover,
        hoverBottomColor = if (selected) accentTint(0x2A) else cardHover,
        hoverBorderColor = if (selected) accentTint(0x70) else cardBorderHover,
        hoverGlowColor = accentTint(0x22),
        hoverGlowBlur = 14f,
        accentBarColor = if (accentBar) accent else 0
    )

    fun controlChipGlass(open: Boolean): GlassSpec = GlassSpec(
        topColor = if (open) accentTint(0x38) else controlBg,
        bottomColor = if (open) accentTint(0x28) else controlBg,
        borderColor = if (open) accentTint(0x8C) else cardBorder,
        rimHighlight = if (open) chipRimOpen else chipRim,
        innerLineColor = chipInner, bevelHeight = 4f,
        hoverTint = 0x00000000,
        hoverTopColor = if (open) accentTint(0x48) else controlHover,
        hoverBottomColor = if (open) accentTint(0x34) else controlHover,
        hoverBorderColor = if (open) accentTint(0xA8) else accentTint(0x52),
        hoverGlowColor = accentTint(0x1E),
        hoverGlowBlur = 12f
    )

    /**
     * Hover wash at an explicit strength. Keeps the palette's hue (white in dark, accent in
     * light) so a hover highlight stays visible on both a dark and a light surface.
     */
    fun washAt(alphaByte: Int): Int = (wash and 0xFFFFFF) or (alphaByte.coerceIn(0, 255) shl 24)

    /** Brand "O" mark: solid accent-strong capsule (border/rim stay white in both palettes). */
    fun brandMarkGlass(): GlassSpec = GlassSpec(
        topColor = accentStrong, bottomColor = accentStrong, borderColor = 0x5CFFFFFF,
        rimHighlight = 0x52FFFFFF, innerLineColor = 0x14FFFFFF, bevelHeight = 5f, hoverTint = 0x00000000
    )

    // Shared geometry tokens (identical for both palettes).
    val panelRadius: Float = 28f
    val sectionRadius: Float = 20f
    val cardRadius: Float = 14f
    val controlRadius: Float = 12f

    /** Swaps every token/spec between the dark and light palettes. Safe to call repeatedly. */
    fun applyPalette(light: Boolean) {
        if (light) {
            glassTint = OxygenThemeLight.glassTint
        glassSolid = OxygenThemeLight.glassSolid
        glassBorder = OxygenThemeLight.glassBorder
        slot = OxygenThemeLight.slot
        slotBorder = OxygenThemeLight.slotBorder
        accent = OxygenThemeLight.accent
        accentSoft = OxygenThemeLight.accentSoft
        accentStrong = OxygenThemeLight.accentStrong
        accentSofter = OxygenThemeLight.accentSofter
        accentInk = OxygenThemeLight.accentInk
        text = OxygenThemeLight.text
        textSecondary = OxygenThemeLight.textSecondary
        textMuted = OxygenThemeLight.textMuted
        textDim = OxygenThemeLight.textDim
        warn = OxygenThemeLight.warn
        danger = OxygenThemeLight.danger
        success = OxygenThemeLight.success
        controlBg = OxygenThemeLight.controlBg
        controlHover = OxygenThemeLight.controlHover
        controlActive = OxygenThemeLight.controlActive
        shellTop = OxygenThemeLight.shellTop
        shellBottom = OxygenThemeLight.shellBottom
        shellFallback = OxygenThemeLight.shellFallback
        shellBorder = OxygenThemeLight.shellBorder
        shellRim = OxygenThemeLight.shellRim
        shellAmbient = OxygenThemeLight.shellAmbient
        slabSidebar = OxygenThemeLight.slabSidebar
        slabModule = OxygenThemeLight.slabModule
        slabSettings = OxygenThemeLight.slabSettings
            slabBorder = OxygenThemeLight.slabBorder
            slabHighlight = OxygenThemeLight.slabHighlight
            slabInner = OxygenThemeLight.slabInner
            card = OxygenThemeLight.card
            cardHover = OxygenThemeLight.cardHover
            cardBorder = OxygenThemeLight.cardBorder
            cardBorderHover = OxygenThemeLight.cardBorderHover
            cardRim = OxygenThemeLight.cardRim
            cardRimSelected = OxygenThemeLight.cardRimSelected
            cardInner = OxygenThemeLight.cardInner
            chipRim = OxygenThemeLight.chipRim
            chipRimOpen = OxygenThemeLight.chipRimOpen
            chipInner = OxygenThemeLight.chipInner
            wash = OxygenThemeLight.wash
        track = OxygenThemeLight.track
        switchOff = OxygenThemeLight.switchOff
        switchKnob = OxygenThemeLight.switchKnob
        scrollBar = OxygenThemeLight.scrollBar
        popupTop = OxygenThemeLight.popupTop
        popupBottom = OxygenThemeLight.popupBottom
        popupSolid = OxygenThemeLight.popupSolid
        popupBorder = OxygenThemeLight.popupBorder
        popupRim = OxygenThemeLight.popupRim
        popupGlow = OxygenThemeLight.popupGlow
        shellGlass = OxygenThemeLight.shellGlass
        popupGlass = OxygenThemeLight.popupGlass
        gliderGlass = OxygenThemeLight.gliderGlass
        } else {
        glassTint = DarkTokens.glassTint
        glassSolid = DarkTokens.glassSolid
        glassBorder = DarkTokens.glassBorder
        slot = DarkTokens.slot
        slotBorder = DarkTokens.slotBorder
        accent = DarkTokens.accent
        accentSoft = DarkTokens.accentSoft
        accentStrong = DarkTokens.accentStrong
        accentSofter = DarkTokens.accentSofter
        accentInk = DarkTokens.accentInk
        text = DarkTokens.text
        textSecondary = DarkTokens.textSecondary
        textMuted = DarkTokens.textMuted
        textDim = DarkTokens.textDim
        warn = DarkTokens.warn
        danger = DarkTokens.danger
        success = DarkTokens.success
        controlBg = DarkTokens.controlBg
        controlHover = DarkTokens.controlHover
        controlActive = DarkTokens.controlActive
        shellTop = DarkTokens.shellTop
        shellBottom = DarkTokens.shellBottom
        shellFallback = DarkTokens.shellFallback
        shellBorder = DarkTokens.shellBorder
        shellRim = DarkTokens.shellRim
        shellAmbient = DarkTokens.shellAmbient
        slabSidebar = DarkTokens.slabSidebar
        slabModule = DarkTokens.slabModule
        slabSettings = DarkTokens.slabSettings
            slabBorder = DarkTokens.slabBorder
            slabHighlight = DarkTokens.slabHighlight
            slabInner = DarkTokens.slabInner
            card = DarkTokens.card
            cardHover = DarkTokens.cardHover
            cardBorder = DarkTokens.cardBorder
            cardBorderHover = DarkTokens.cardBorderHover
            cardRim = DarkTokens.cardRim
            cardRimSelected = DarkTokens.cardRimSelected
            cardInner = DarkTokens.cardInner
            chipRim = DarkTokens.chipRim
            chipRimOpen = DarkTokens.chipRimOpen
            chipInner = DarkTokens.chipInner
            wash = DarkTokens.wash
        track = DarkTokens.track
        switchOff = DarkTokens.switchOff
        switchKnob = DarkTokens.switchKnob
        scrollBar = DarkTokens.scrollBar
        popupTop = DarkTokens.popupTop
        popupBottom = DarkTokens.popupBottom
        popupSolid = DarkTokens.popupSolid
        popupBorder = DarkTokens.popupBorder
        popupRim = DarkTokens.popupRim
        popupGlow = DarkTokens.popupGlow
        shellGlass = DarkTokens.shellGlass
        popupGlass = DarkTokens.popupGlass
        gliderGlass = DarkTokens.gliderGlass
        }
        // Non-glass interactive surfaces (popup rows, category rows, ...) use a flat hover wash.
        // White works on dark surfaces but vanishes on light ones, so the wash follows the palette.
        HoverPalette.wash = wash
    }
}

object OxygenThemeLight {
    val glassTint: Int = 0xB8FAFCFF.toInt()   // rgba(250,252,255,0.72) = shell-top
    val glassSolid: Int = 0xF5F5F9FF.toInt()  // rgba(245,249,255,0.96) = shell-fallback
    val glassBorder: Int = 0xEBFFFFFF.toInt()         // rgba(255,255,255,0.92)
    val slot: Int = 0x1A6C8AF7                // rgba(108,138,247,0.10)
    val slotBorder: Int = 0x296C8AF7          // rgba(108,138,247,0.16)
    val accent: Int = 0xFF5B7CFA.toInt()
    val accentSoft: Int = 0x295B7CFA          // rgba(91,124,250,0.16)
    val accentStrong: Int = 0xFF4F6FE8.toInt()
    val accentSofter: Int = 0x175B7CFA        // rgba(91,124,250,0.09)
    val accentInk: Int = 0xFF4362D8.toInt()
    val text: Int = 0xFF2C3958.toInt()
    val textSecondary: Int = 0xFF44557E.toInt()
    val textMuted: Int = 0xFF7686A8.toInt()
    val textDim: Int = 0xFF97A5C2.toInt()
    val warn: Int = 0xFFC28A2E.toInt()
    val danger: Int = 0xFFD9534F.toInt()
    val success: Int = 0xFF1FA97A.toInt()
    val controlBg: Int = 0xD1EBF1FF.toInt()           // rgba(235,241,255,0.82) = surface-2
    val controlHover: Int = 0xF2E2EBFF.toInt()        // rgba(226,235,255,0.95) = surface-2-hover
    val controlActive: Int = 0x295B7CFA

    val shellTop: Int = 0xB8FAFCFF.toInt()    // rgba(250,252,255,0.72)
    val shellBottom: Int = 0xC2ECF3FF.toInt()         // rgba(236,243,255,0.76)
    val shellFallback: Int = 0xF5F5F9FF.toInt()
    val shellBorder: Int = 0xEBFFFFFF.toInt()
    val shellRim: Int = 0xFAFFFFFF.toInt()            // rgba(255,255,255,0.98)
    val shellAmbient: Int = 0x336B8AF6        // rgba(107,138,246,0.20)

    val slabSidebar: Int = 0x85DBE7FF.toInt()         // rgba(219,231,255,0.52) = slab-a
    val slabModule: Int = 0x61FFFFFF          // rgba(255,255,255,0.38) = slab-b
    val slabSettings: Int = 0x57FFFFFF        // rgba(255,255,255,0.34) = slab-c
    val slabBorder: Int = 0xB8FFFFFF.toInt()          // rgba(255,255,255,0.72)
    val slabHighlight: Int = 0xD9FFFFFF.toInt()       // rgba(255,255,255,0.85)
    val slabInner: Int = 0x30FFFFFF

    val card: Int = 0x94FFFFFF.toInt()                // rgba(255,255,255,0.58)
    val cardHover: Int = 0xD1FFFFFF.toInt()           // rgba(255,255,255,0.82)
    val cardBorder: Int = 0x216C8AF7          // rgba(108,138,247,0.13)
    val cardBorderHover: Int = 0x476C8AF7     // rgba(108,138,247,0.28)
    val cardRim: Int = 0xE6FFFFFF.toInt()            // rgba(255,255,255,0.90) top bevel
    val cardRimSelected: Int = 0xE6FFFFFF.toInt()
    val cardInner: Int = 0x30FFFFFF                  // rgba(255,255,255,0.19) refraction line
    val chipRim: Int = 0xB8FFFFFF.toInt()            // rgba(255,255,255,0.72)
    val chipRimOpen: Int = 0xE6FFFFFF.toInt()
    val chipInner: Int = 0x30FFFFFF
    /** Accent-tinted hover wash: a white wash would be invisible on a white surface. */
    val wash: Int = 0x145B7CFA                      // rgba(91,124,250,0.08)
    val track: Int = 0x57A8BAE6               // rgba(168,186,230,0.34)
    val switchOff: Int = 0x7AA6B8DE           // rgba(166,184,222,0.48)
    val switchKnob: Int = 0xFFFFFFFF.toInt()          // --switch-knob: #FFFFFF
    val scrollBar: Int = 0x575F78C8           // rgba(95,120,200,0.34)

    val popupTop: Int = 0xE0FFFFFF.toInt()            // rgba(255,255,255,0.88)
    val popupBottom: Int = 0xEBF1F6FF.toInt()         // rgba(241,246,255,0.92)
    val popupSolid: Int = 0xF5F5F9FF.toInt()
    val popupBorder: Int = 0xF2FFFFFF.toInt()         // rgba(255,255,255,0.95)
    val popupRim: Int = 0xFFFFFFFF.toInt()
    val popupGlow: Int = 0x3D385296           // rgba(56,82,150,0.24)

    val shellGlass: GlassSpec = GlassSpec(
        topColor = shellTop, bottomColor = shellBottom, borderColor = shellBorder,
        rimHighlight = shellRim, innerLineColor = 0x2E6C8AF7, bevelHeight = 9f,
        glowColor = shellAmbient, glowBlur = 28f, glowOffsetY = 4f, hoverTint = 0x00000000
    )

    val popupGlass: GlassSpec = GlassSpec(
        topColor = popupTop, bottomColor = popupBottom, borderColor = popupBorder,
        rimHighlight = popupRim, innerLineColor = 0x30FFFFFF, bevelHeight = 8f,
        glowColor = popupGlow, glowBlur = 24f, glowOffsetY = 5f, hoverTint = 0x00000000
    )

    /** Light glider keeps the mockup's solid accent capsule (rgba(91,124,250,0.95) → strong variant). */
    val gliderGlass: GlassSpec = GlassSpec(
        topColor = 0xF24F6FE8.toInt(), bottomColor = 0xF24F6FE8.toInt(), borderColor = 0x52FFFFFF,
        rimHighlight = 0x47FFFFFF, innerLineColor = 0x14FFFFFF, bevelHeight = 6f,
        glowColor = 0x4D6B8AF6, glowBlur = 13f, glowOffsetY = 3f, hoverTint = 0x00000000
    )
}

/** Shared geometry constants for the compact ClickGui shell and its client-settings replacement page. */
object ClickGuiMetrics {
    const val WINDOW_W = 1080f
    const val WINDOW_H = 640f
    const val WINDOW_X = 420f
    const val WINDOW_Y = 220f
    const val WINDOW_RIGHT = WINDOW_X + WINDOW_W
    const val WINDOW_BOTTOM = WINDOW_Y + WINDOW_H

    const val OUTER_PAD = 12f
    const val GAP = 10f
    const val SHELL_RADIUS = 28f
    const val SECTION_RADIUS = 20f

    const val SIDEBAR_W = 188f
    const val MODULE_COL_W = 258f
    const val SETTINGS_COL_W = 590f
    const val SLAB_H = WINDOW_H - OUTER_PAD * 2f // 616
    const val INNER_W = WINDOW_W - OUTER_PAD * 2f // 1056

    const val CLIENT_PAGE_W = MODULE_COL_W + GAP + SETTINGS_COL_W // 858
    const val CLIENT_PAGE_H = SLAB_H // 616

    const val SETTINGS_HEADER_H = 83f
    const val SETTINGS_SCROLL_MARGIN_TOP = 12f
    const val SETTINGS_SCROLL_H = SLAB_H - 36f - SETTINGS_HEADER_H - SETTINGS_SCROLL_MARGIN_TOP // 485

    const val MODE_SWITCH_W = 272f
    const val MODE_SWITCH_H = 46f
    const val MODE_SWITCH_Y = WINDOW_BOTTOM + 24f // 884
}
