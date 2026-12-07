package com.aritxonly.myhypermodifier.fold18

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.aritxonly.myhypermodifier.fold18.rotation.RotationHost
import com.aritxonly.myhypermodifier.fold18.split.SplitHost
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SystemUI fold hooks entry for Xiaomi 18 Fold.
 *
 * Not a second [XposedModule] — MIDUO already registers [com.aritxonly.myhypermodifier.MyHyperModifier].
 * Call [installIfNeeded] from the SystemUI branch of that module.
 *
 * HyperPlus boots after a delay because [Application] is often still null in [onPackageReady].
 * MiDuo previously returned on null and never retried ("deferred" was a lie) — light-fold then
 * never registered the hinge sensor or WMShell capture.
 */
object FoldSystemUiEntry {
    private const val TAG = "MiDuoFold"
    private const val PREFS_NAME = "modifier_settings"

    /** Retry schedule matching HyperPlus boot delay window (ms). */
    private val HOST_RETRY_DELAYS_MS = longArrayOf(0L, 800L, 2_000L, 4_000L, 6_000L)

    private val installStarted = AtomicBoolean(false)
    private val hostsReady = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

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
            if (!installStarted.compareAndSet(false, true)) {
                Log.i(TAG, "fold install already scheduled")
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

            Log.i(TAG, "gate passed: Xiaomi 18 Fold — scheduling rotation + split hosts")
            for (delay in HOST_RETRY_DELAYS_MS) {
                mainHandler.postDelayed({
                    runCatching { tryStartHosts(module, classLoader) }
                        .onFailure { Log.e(TAG, "tryStartHosts failed (swallowed)", it) }
                }, delay)
            }
        } catch (error: Throwable) {
            Log.e(TAG, "installIfNeeded failed (swallowed)", error)
        }
    }

    private fun tryStartHosts(module: XposedModule, classLoader: ClassLoader) {
        if (hostsReady.get()) return
        val hostCtx = hostContext(classLoader)
        if (hostCtx == null) {
            Log.w(TAG, "host Context still unavailable; will retry")
            return
        }
        startRotationHost(hostCtx)
        startSplitHost(module, hostCtx, classLoader)
        if (SplitHost.isStarted()) {
            hostsReady.set(true)
            Log.i(TAG, "fold hosts ready (ctx=${hostCtx.javaClass.name})")
        }
    }

    private fun startRotationHost(hostCtx: Context) {
        try {
            RotationHost.start(hostCtx)
        } catch (error: Throwable) {
            Log.e(TAG, "rotation host start failed (swallowed)", error)
        }
    }

    private fun startSplitHost(module: XposedModule, hostCtx: Context, classLoader: ClassLoader) {
        try {
            SplitHost.start(module, hostCtx, classLoader)
        } catch (error: Throwable) {
            Log.e(TAG, "split host start failed (swallowed)", error)
        }
    }

    /**
     * Prefer real Application; fall back to ActivityThread system context so hinge + capture
     * can still install before Application is published.
     */
    private fun hostContext(classLoader: ClassLoader): Context? {
        hostApplication(classLoader)?.let { return it }
        return try {
            val atCls = Class.forName("android.app.ActivityThread", false, classLoader)
            val at = atCls.getDeclaredMethod("currentActivityThread")
                .apply { isAccessible = true }
                .invoke(null)
            atCls.getDeclaredMethod("getSystemContext")
                .apply { isAccessible = true }
                .invoke(at) as? Context
        } catch (error: Throwable) {
            Log.w(TAG, "ActivityThread.getSystemContext failed", error)
            null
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
