package com.aritxonly.myhypermodifier.fold18.rotation

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.util.Log

/**
 * Best-effort foreground package reader for SystemUI (REAL_GET_TASKS / ATM hidden API).
 * Returns null when unreadable — caller must treat that as non-exempt / follow global.
 */
internal class ForegroundProbe(private val context: Context) {

    fun packageName(): String? = runCatching { topActivity()?.packageName }.getOrNull()

    private fun topActivity(): ComponentName? {
        runCatching {
            @Suppress("DEPRECATION")
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.getRunningTasks(1)?.firstOrNull()?.topActivity?.let { return it }
        }.onFailure { Log.w(TAG, "getRunningTasks unavailable", it) }

        runCatching {
            val svc = Class.forName("android.app.ActivityTaskManager")
                .getMethod("getService").invoke(null) ?: return null
            val tasks = svc.javaClass
                .getMethod(
                    "getTasks",
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                )
                .invoke(svc, 1, false) as? List<*> ?: return null
            val info = tasks.firstOrNull() ?: return null
            return info.javaClass.getField("topActivity").get(info) as? ComponentName
        }.onFailure { Log.w(TAG, "ActivityTaskManager.getTasks unavailable", it) }

        return null
    }

    private companion object {
        const val TAG = "MiDuoRotate"
    }
}
