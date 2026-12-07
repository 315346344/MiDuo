package com.aritxonly.myhypermodifier.fold18.rotation

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor

/**
 * Gravity → screen rotation sector (0..3, same numbering as [android.view.Surface.ROTATION_*]).
 *
 * Ported from HyperPlus [OrientationFusion.gravitySector] / [semiTarget] without face fusion.
 */
internal object GravitySector {
    /** Planar-g floor below which the phone is treated as flat (no reliable sector). */
    const val MIN_PLANAR_G = 1.5f

    fun gravitySector(ax: Float, ay: Float): Int {
        val roll = Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
        return sectorOf(roll)
    }

    fun gravitySectorOrNull(ax: Float, ay: Float, minPlanarG: Float = MIN_PLANAR_G): Int? {
        if (abs(ax) < minPlanarG && abs(ay) < minPlanarG) return null
        return gravitySector(ax, ay)
    }

    fun sectorOf(deg: Float): Int = (floor((norm360(deg) + 45f) / 90f).toInt()) % 4

    fun norm360(deg: Float): Float {
        var n = deg % 360f
        if (n < 0f) n += 360f
        return n
    }

    /**
     * Prefer fresh gravity; fall back to TYPE_27 last code when flat.
     * Returns null when neither source is trustworthy.
     */
    fun semiTarget(
        gravityFresh: Boolean,
        ax: Float,
        ay: Float,
        lastCode: Int,
        minPlanarG: Float = MIN_PLANAR_G,
    ): Int? {
        if (gravityFresh) {
            gravitySectorOrNull(ax, ay, minPlanarG)?.let { return it }
        }
        if (lastCode in 0..3) return lastCode
        return null
    }
}
