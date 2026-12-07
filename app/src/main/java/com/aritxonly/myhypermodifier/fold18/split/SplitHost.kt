package com.aritxonly.myhypermodifier.fold18.split

import android.content.Context
import android.util.Log
import com.aritxonly.myhypermodifier.fold18.FoldPrefsHolder
import io.github.libxposed.api.XposedModule

/**
 * SystemUI host for light-fold split. Prefs come from [FoldPrefsHolder];
 * call [onPrefsChanged] after each snapshot reload.
 */
internal object SplitHost {
    private const val TAG = "MiDuoSplit"

    @Volatile private var started = false
    @Volatile private var moduleRef: XposedModule? = null
    @Volatile private var classLoaderRef: ClassLoader? = null

    @JvmStatic
    fun isStarted(): Boolean = started

    @JvmStatic
    fun start(module: XposedModule, hostContext: Context, classLoader: ClassLoader) {
        if (started) {
            onPrefsChanged()
            return
        }
        try {
            moduleRef = module
            classLoaderRef = classLoader
            // system context may have null applicationContext early in boot
            val ctx = hostContext.applicationContext ?: hostContext
            SplitTrigger.install(module, ctx, classLoader)
            started = true
            Log.i(TAG, "SplitHost started (enabled=${FoldPrefsHolder.get().splitEnabled})")
            onPrefsChanged()
        } catch (t: Throwable) {
            Log.e(TAG, "SplitHost.start failed (swallowed)", t)
        }
    }

    /** After FoldPrefsHolder reload — ensure hooks when switch turns on. */
    @JvmStatic
    fun onPrefsChanged() {
        if (!started) return
        runCatching {
            val mod = moduleRef
            val cl = classLoaderRef
            if (mod != null && cl != null) {
                SplitTrigger.onPrefsChanged(mod, cl)
            }
        }.onFailure { Log.w(TAG, "onPrefsChanged failed", it) }
    }

    @JvmStatic
    fun stop() {
        runCatching {
            SplitTrigger.shutdown()
            moduleRef = null
            classLoaderRef = null
            started = false
            Log.i(TAG, "SplitHost stopped")
        }.onFailure { Log.w(TAG, "stop failed", it) }
    }
}
