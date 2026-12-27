package org.oxygen.graphics.effects

/**
 * OxygenGraphics facade over the existing [BlurEngine] backdrop blur implementation.
 * Keeps the verified Jello/Kawase shaders, scissor/panel semantics and FBO caching untouched while
 * giving the graphics layer a stable API (BlurEngine.panel() keeps working as a compatibility facade).
 */
object BackdropBlur {

    fun isAvailable(): Boolean = BlurEngine.isAvailable()

    fun invalidate() = BlurEngine.invalidate()

    fun panel(x: Float, y: Float, width: Float, height: Float): Panel =
        Panel(BlurEngine.panel(x, y, width, height))

    /** Convenience one-shot call; [glow] null keeps the engine default (no override). */
    @JvmOverloads
    fun drawPanel(
        x: Float, y: Float, width: Float, height: Float,
        radius: Float = 0f,
        tint: Int = 0,
        glow: BlurEngine.Glow? = null
    ): Boolean {
        val panel = BlurEngine.panel(x, y, width, height).round(radius)
        if (tint != 0) panel.tint(tint)
        if (glow != null) panel.glow(glow)
        return panel.draw()
    }

    /** Fluent wrapper mirroring BlurEngine.Panel without exposing the implementation object. */
    class Panel internal constructor(private val delegate: BlurEngine.Panel) {
        fun round(radius: Float): Panel = apply { delegate.round(radius) }
        fun tint(argb: Int): Panel = apply { delegate.tint(argb) }
        fun overlay(value: Boolean): Panel = apply { delegate.overlay(value) }
        fun glow(glow: BlurEngine.Glow?): Panel = apply { delegate.glow(glow) }
        @JvmOverloads
        fun glow(
            color: Int = BlurEngine.DEFAULT_GLOW_COLOR,
            size: Float = 8f,
            opacity: Float = 0.6f
        ): Panel = apply { delegate.glow(color, size, opacity) }
        fun noGlow(): Panel = apply { delegate.noGlow() }
        fun draw(): Boolean = delegate.draw()
    }
}
