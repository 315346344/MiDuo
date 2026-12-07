package com.aritxonly.myhypermodifier.fold18

import android.content.SharedPreferences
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
    private const val PREFS_NAME = "modifier_settings"

    @JvmStatic
    @JvmOverloads
    fun installIfNeeded(
        module: XposedModule,
        classLoader: ClassLoader,
        remotePrefs: SharedPreferences? = null,
    ) {
        if (!DeviceGate.isXiaomi18Fold()) {
            Log.i(TAG, "skip fold hooks: not 18 Fold")
            return
        }

        val prefs = remotePrefs ?: try {
            module.getRemotePreferences(PREFS_NAME)
        } catch (error: Throwable) {
            Log.w(TAG, "remote prefs unavailable; fold snapshot not loaded", error)
            null
        }

        if (prefs != null) {
            loadSnapshot(prefs)
            try {
                prefs.registerOnSharedPreferenceChangeListener { shared, key ->
                    if (key == null || key.startsWith("rotation.") || key.startsWith("split.")) {
                        loadSnapshot(shared)
                    }
                }
            } catch (error: Throwable) {
                Log.w(TAG, "fold prefs change listener unavailable", error)
            }
        } else {
            FoldPrefsHolder.update(FoldPrefs.defaults())
            Log.w(TAG, "using FoldPrefs defaults (no remote prefs)")
        }

        Log.i(TAG, "gate passed: Xiaomi 18 Fold — fold prefs snapshot ready for P1")
        // TODO(P1): install rotation / split hosts for 18 Fold using [module] + [classLoader].
        // Do not port HyperPlus yet; keep this stub device-gated only.
    }

    private fun loadSnapshot(prefs: SharedPreferences) {
        try {
            val snapshot = FoldPrefs.load(prefs)
            FoldPrefsHolder.update(snapshot)
            Log.i(
                TAG,
                "fold prefs loaded mode=${snapshot.globalMode} hintMs=${snapshot.hintMs} " +
                    "split=${snapshot.splitEnabled} side=${snapshot.splitSide} " +
                    "rotExempt=${snapshot.rotationExempt.size} splitExempt=${snapshot.splitExempt.size}",
            )
        } catch (error: Throwable) {
            FoldPrefsHolder.update(FoldPrefs.defaults())
            Log.w(TAG, "fold prefs load failed; using defaults", error)
        }
    }
}
