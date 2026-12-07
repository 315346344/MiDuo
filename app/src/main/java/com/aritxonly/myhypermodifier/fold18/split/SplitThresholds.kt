package com.aritxonly.myhypermodifier.fold18.split

/**
 * Compile-time light-fold thresholds (ported from HyperPlus [SplitThresholds.DEFAULT]).
 *
 * | Field | Meaning |
 * |---|---|
 * | [d1] | Enter fold: `A0 - angle > D1` |
 * | [d2] | Rebound near baseline: `angle ≥ A0 - D2` |
 * | [d3] | Closing guard: `A0 - angle ≥ D3` |
 * | [winMs] | Absolute window from fold start |
 */
data class SplitThresholds(
    val d1: Float,
    val d2: Float,
    val d3: Float,
    val winMs: Long,
) {
    fun encode(): String = "$d1|$d2|$d3|$winMs"

    companion object {
        /**
         * Sole source of truth for [FoldJudge] / [SplitTrigger].
         * winMs 2.5s: covers slower light-fold gestures without waiting for a full close.
         */
        val DEFAULT = SplitThresholds(d1 = 20f, d2 = 6f, d3 = 90f, winMs = 2_500L)
    }
}
