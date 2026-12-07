package com.aritxonly.myhypermodifier.fold18.rotation

/**
 * Pure SEMI hint gates (from HyperPlus EngineLogic), independent of Android.
 */
internal object SemiHintLogic {

    fun shouldShow(
        now: Long,
        cooldownUntil: Long,
        target: Int?,
        current: Int,
        lastTarget: Int,
        lastHintAt: Long,
        repeatSuppressMs: Long,
        flipSuppressMs: Long = repeatSuppressMs,
    ): Boolean {
        if (now < cooldownUntil) return false
        if (target == null) return false
        if (target == current) return false
        if (lastTarget >= 0 && isHalfTurn(target, lastTarget) && now - lastHintAt < flipSuppressMs) {
            return false
        }
        if (target == lastTarget && now - lastHintAt < repeatSuppressMs) return false
        return true
    }

    /** Same axis ends (0↔2 or 1↔3) = 180° flip. */
    fun isHalfTurn(a: Int, b: Int): Boolean =
        a != b && a in 0..3 && b in 0..3 && (a % 2) == (b % 2)

    fun rotName(rot: Int): String = when (rot) {
        0 -> "portrait"
        1 -> "landscape-ccw"
        2 -> "upside-down"
        3 -> "landscape-cw"
        else -> "unknown"
    }
}
