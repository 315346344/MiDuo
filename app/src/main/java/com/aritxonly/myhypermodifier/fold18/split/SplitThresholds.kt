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
         * winMs 1.5s: HyperPlus baseline was 1s and felt too strict for a full light-fold gesture.
         */
        val DEFAULT = SplitThresholds(d1 = 20f, d2 = 6f, d3 = 90f, winMs = 1_500L)
    }
}
