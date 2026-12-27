package org.oxygen.graphics.compose

import net.minecraft.client.gui.ScaledResolution
import kotlin.math.max
import kotlin.math.min

/** Shared 1920x1080 virtual canvas transform math (same convention as Ui and Renderer2D). */
object VirtualCanvas {
    const val BASE_WIDTH = 1920f
    const val BASE_HEIGHT = 1080f

    data class Transform(val scale: Float, val originX: Float, val originY: Float)

    fun transform(sr: ScaledResolution): Transform {
        val sw = sr.scaledWidth.toFloat().coerceAtLeast(1f)
        val sh = sr.scaledHeight.toFloat().coerceAtLeast(1f)
        val scale = max(0.0001f, min(sw / BASE_WIDTH, sh / BASE_HEIGHT))
        return Transform(
            scale = scale,
            originX = (sw - BASE_WIDTH * scale) * 0.5f,
            originY = (sh - BASE_HEIGHT * scale) * 0.5f
        )
    }

    fun toVirtualX(scaledLogicalX: Float, sr: ScaledResolution): Float {
        val t = transform(sr)
        return (scaledLogicalX - t.originX) / t.scale
    }

    fun toVirtualY(scaledLogicalY: Float, sr: ScaledResolution): Float {
        val t = transform(sr)
        return (scaledLogicalY - t.originY) / t.scale
    }
}
