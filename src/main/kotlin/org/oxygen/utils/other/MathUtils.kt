package org.oxygen.utils.other

import net.minecraft.util.MathHelper

/**
 * Small numeric helpers used by the movement modules.
 */
object MathUtils {

    /** Formats [input] to [places] decimals and parses it back, matching the old behaviour. */
    @JvmStatic
    fun round(input: Double, places: Int): Double {
        val clamped = MathHelper.clamp_double(places.toDouble(), 0.0, 2.147483647E9).toInt()
        return String.format("%.${clamped}f", input).toDouble()
    }

    /** Snaps [value] to the nearest multiple of [increment]. */
    @JvmStatic
    fun getIncremental(value: Double, increment: Double): Double {
        val one = 1.0 / increment
        return Math.round(value * one).toDouble() / one
    }
}
