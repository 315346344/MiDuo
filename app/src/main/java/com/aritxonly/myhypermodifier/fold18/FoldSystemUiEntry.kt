package com.aritxonly.myhypermodifier.fold18

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.aritxonly.myhypermodifier.fold18.rotation.RotationHost
import com.aritxonly.myhypermodifier.fold18.split.SplitHost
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
        try {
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

            Log.i(TAG, "gate passed: Xiaomi 18 Fold — starting rotation + split hosts")
            startRotationHost(classLoader)
            startSplitHost(module, classLoader)
        } catch (error: Throwable) {
            Log.e(TAG, "installIfNeeded failed (swallowed)", error)
        }
    }

    private fun startRotationHost(classLoader: ClassLoader) {
        try {
            val hostCtx = hostApplication(classLoader)
            if (hostCtx == null) {
                Log.w(TAG, "host Application unavailable; rotation host deferred")
                return
            }
            RotationHost.start(hostCtx)
        } catch (error: Throwable) {
            Log.e(TAG, "rotation host start failed (swallowed)", error)
        }
    }

    private fun startSplitHost(module: XposedModule, classLoader: ClassLoader) {
        try {
            val hostCtx = hostApplication(classLoader)
            if (hostCtx == null) {
                Log.w(TAG, "host Application unavailable; split host deferred")
                return
            }
            SplitHost.start(module, hostCtx, classLoader)
        } catch (error: Throwable) {
            Log.e(TAG, "split host start failed (swallowed)", error)
        }
    }

    private fun hostApplication(classLoader: ClassLoader): Context? {
        return try {
            val atCls = Class.forName("android.app.ActivityThread", false, classLoader)
            val at = atCls.getDeclaredMethod("currentActivityThread")
                .apply { isAccessible = true }
                .invoke(null)
            atCls.getDeclaredMethod("getApplication")
                .apply { isAccessible = true }
                .invoke(at) as? Application
        } catch (error: Throwable) {
            Log.w(TAG, "ActivityThread.getApplication failed", error)
            null
        }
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
            RotationHost.onPrefsChanged()
            SplitHost.onPrefsChanged()
        } catch (error: Throwable) {
            FoldPrefsHolder.update(FoldPrefs.defaults())
            Log.w(TAG, "fold prefs load failed; using defaults", error)
            runCatching { RotationHost.onPrefsChanged() }
            runCatching { SplitHost.onPrefsChanged() }
        }
    }
}
