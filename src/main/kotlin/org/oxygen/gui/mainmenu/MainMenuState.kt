package org.oxygen.gui.mainmenu

import net.minecraft.client.gui.ScaledResolution
import org.oxygen.graphics.compose.VirtualCanvas

/**
 * Geometry of the Compose MainMenu in 1920x1080 virtual canvas units (the legacy 960x540 design
 * doubled, so fonts keep their base sizes while the 2D pipeline maps virtual units to pixels).
 */
internal object MainMenuMetrics {
    const val BASE_W = 1920f
    const val BASE_H = 1080f

    const val LOGO_X = 630f
    const val LOGO_Y = 246f
    const val LOGO_W = 660f
    const val LOGO_H = 236f
    const val LOGO_R = 44f
    const val FRAME_INSET = 14f
    const val FRAME_RADIUS = 34f

    const val NAV_COUNT = 6
    const val NAV_W = 260f
    const val NAV_H = 148f
    const val NAV_GAP = 28f
    const val NAV_BOTTOM = 118f
    const val NAV_TOP = BASE_H - NAV_BOTTOM - NAV_H
    const val NAV_LEFT = (BASE_W - (NAV_W * NAV_COUNT + NAV_GAP * (NAV_COUNT - 1))) / 2f
    const val NAV_R = 30f

    const val EXIT_RADIUS = 31f
    const val EXIT_CX = BASE_W - 42f - EXIT_RADIUS
    const val EXIT_CY = 32f + EXIT_RADIUS
    const val EXIT_HIT_RADIUS = 33f

    fun navLeft(index: Int): Float = NAV_LEFT + index * (NAV_W + NAV_GAP)

    fun isInCircle(px: Float, py: Float, cx: Float, cy: Float, radius: Float): Boolean {
        val dx = px - cx
        val dy = py - cy
        return dx * dx + dy * dy <= radius * radius
    }
}

/**
 * Animated hover state for the Compose MainMenu (nav buttons + exit circle) plus a test-only
 * pointer position updated each frame.
 */
class MainMenuState {

    val navHover = FloatArray(MainMenuMetrics.NAV_COUNT)
    var exitHover = 0f
        private set
    private var lastFrameMs = 0L
    fun reset() {
        navHover.fill(0f)
        exitHover = 0f
        lastFrameMs = 0L
    }

    /** Advances hover animations toward the pointer target for this frame. */
    fun update(sr: ScaledResolution, mouseX: Int, mouseY: Int) {
        val vx = VirtualCanvas.toVirtualX(mouseX.toFloat(), sr)
        val vy = VirtualCanvas.toVirtualY(mouseY.toFloat(), sr)
        val now = System.currentTimeMillis()
        val dt = if (lastFrameMs == 0L) 0.016f else ((now - lastFrameMs).coerceIn(0L, 50L) / 1000f)
        lastFrameMs = now
        val exitHovered = MainMenuMetrics.isInCircle(
            vx, vy, MainMenuMetrics.EXIT_CX, MainMenuMetrics.EXIT_CY, MainMenuMetrics.EXIT_HIT_RADIUS
        )
        exitHover = approach(exitHover, if (exitHovered) 1f else 0f, dt * 14f)
        for (i in 0 until MainMenuMetrics.NAV_COUNT) {
            val bx = MainMenuMetrics.navLeft(i)
            val hovered = vx >= bx && vx <= bx + MainMenuMetrics.NAV_W &&
                vy >= MainMenuMetrics.NAV_TOP - 12f && vy <= MainMenuMetrics.NAV_TOP + MainMenuMetrics.NAV_H
            navHover[i] = approach(navHover[i], if (hovered) 1f else 0f, dt * 14f)
        }
    }

    private fun approach(current: Float, target: Float, factor: Float): Float =
        current + (target - current) * factor.coerceIn(0f, 1f)
}

internal fun mainMenuEase(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    val inv = 1f - x
    return 1f - inv * inv * inv
}
