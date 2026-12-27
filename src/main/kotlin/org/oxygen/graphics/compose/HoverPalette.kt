package org.oxygen.graphics.compose

/**
 * Palette-level hover wash for interactive surfaces that do not own a dedicated glass hover
 * state (plain background rows, popup option rows, category rows, ...).
 *
 * The GUI theme swaps this value whenever the ClickGui palette changes, which keeps the
 * graphics layer free of any GUI dependency while still allowing light palettes to use an
 * accent-tinted wash instead of a white one (white on white is invisible).
 */
object HoverPalette {
    /** rgba(255,255,255,0.09) in dark; rgba(91,124,250,0.08) in light. */
    var wash: Int = 0x17FFFFFF
}
