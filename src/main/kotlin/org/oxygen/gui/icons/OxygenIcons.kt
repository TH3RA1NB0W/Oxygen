package org.oxygen.gui.icons

import androidx.compose.runtime.Composable
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.text.TextBridge
import org.oxygen.module.Category
import org.oxygen.graphics.compose.Canvas
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.Node
import org.oxygen.graphics.compose.UiModifier
import org.oxygen.gui.theme.OxygenTheme

/**
 * Private-use glyph codes from `icons.ttf` (loaded through [org.oxygen.managers.FontManager.getFont])
 * drawn by Canvas2D via the named-font path in [TextBridge]. Shared by Compose screens so icon
 * labels no longer need legacy `FlatUi.drawIcon`.
 */
object OxygenIcons {
    const val FONT = "icons.ttf"

    /**
     * Vertical glyph correction (fraction of baseSize) applied to icon-font draws so the icon's
     * visual center lines up with adjacent UI text. Shared by [Icon], MainMenu and Accounts.
     */
    const val ICON_DY_FACTOR = +0.05f

    const val SEARCH = "\ue8b6"
    const val EXPAND = "\ue5cf"
    const val ADD = "\ue145"
    const val REMOVE = "\ue15b"
    const val CHECK = "\ue5ca"

    const val BACK = "\ue5c4"
    const val SORT = "\ue164"
    const val CHEVRON = "\ue5c5"
    const val LOGIN = "\ue85c"
    const val TRASH = "\ue872"
    const val WARN = "\ue002"
    const val KEY = "\ue192"
    const val LOCK = "\ue897"
    const val EYE = "\ue8f4"
    const val EYE_OFF = "\ue8f5"
    const val COPY = "\ue14d"

    const val COMBAT = "\uf889"
    const val MOVEMENT = "\ue566"
    const val RENDER = "\ue40a"
    const val PLAYER = "\uf0d3"
    const val WORLD = "\ue80b"
    const val CLIENT = "\ue429"

    const val PERSON = "\ue7fd"
    const val GROUPS = "\uf233"
    const val TUNE = "\ue429"
    const val EXTENSION = "\ue87b"
    const val ACCOUNT = "\uf20b"
    const val CLICKGUI = "\ue871"
    const val POWER = "\uf8c7"

    fun of(category: Category): String = when (category) {
        Category.Combat -> COMBAT
        Category.Movement -> MOVEMENT
        Category.Render -> RENDER
        Category.Player -> PLAYER
        Category.World -> WORLD
        Category.ClientSetting -> CLIENT
    }
}

/**
 * Centered icon-font glyph drawn through [Canvas2D.text] with a named font; sized by [modifier]
 * (defaults to 24x24 virtual units) and vertically/horizontally centered inside its node bounds.
 */
@Composable
fun Icon(
    glyph: String,
    size: Int = 22,
    color: Int = OxygenTheme.text,
    modifier: UiModifier = Modifier.None,
    font: String = OxygenIcons.FONT
) {
    val base = if (modifier.width == null || modifier.height == null) modifier.size(24f, 24f) else modifier
    Canvas(modifier = base) { canvas: Canvas2D, node: Node ->
        canvas.text(
            node.x + node.w * 0.5f,
            node.y + node.h * 0.5f + size * OxygenIcons.ICON_DY_FACTOR,
            glyph, size, color, centered = true, font = font
        )
    }
}
