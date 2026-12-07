package com.aritxonly.myhypermodifier.fold18

import android.util.Log
import io.github.libxposed.api.XposedModule

/**
 * SystemUI fold hooks entry for Xiaomi 18 Fold.
 *
 * Not a second [XposedModule] — MIDUO already registers [com.aritxonly.myhypermodifier.MyHyperModifier].
 * Call [installIfNeeded] from the SystemUI branch of that module.
 */
object FoldSystemUiEntry {
    private const val TAG = "MiDuoFold"

    @JvmStatic
    fun installIfNeeded(module: XposedModule, classLoader: ClassLoader) {
        if (!DeviceGate.isXiaomi18Fold()) {
            Log.i(TAG, "skip fold hooks: not 18 Fold")
            return
        }
        Log.i(TAG, "gate passed: Xiaomi 18 Fold — fold SystemUI hooks ready for P1")
        // TODO(P1): install rotation / split hosts for 18 Fold using [module] + [classLoader].
        // Do not port HyperPlus yet; keep this stub device-gated only.
    }
}
