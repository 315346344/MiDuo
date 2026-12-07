package com.aritxonly.myhypermodifier.fold.subscreen

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.aritxonly.myhypermodifier.SettingsSyncQueue
import io.github.libxposed.service.XposedService

/**
 * Mirrors local SharedPreferences named `config` into LSPosed remote prefs so
 * [CameraModule] can read them via `getRemotePreferences("config")`.
 */
object ConfigPrefsBridge {
    private const val TAG = "MiDuo-ConfigPrefs"
    const val PREFS = "config"

    private val syncQueue = SettingsSyncQueue()

    @Volatile
    private var remoteService: XposedService? = null

    fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun onXposedServiceBound(context: Context, service: XposedService) {
        remoteService = service
        pushToRemote(context)
    }

    fun onXposedServiceDied() {
        remoteService = null
    }

    fun pushToRemote(context: Context) {
        val app = context.applicationContext
        syncQueue.submit { syncNow(app) }
    }

    private fun syncNow(context: Context): Boolean {
        val service = remoteService ?: return true
        return try {
            val source = preferences(context)
            val snapshot = source.all
            val remote = service.getRemotePreferences(PREFS)
            val previous = remote.all
            val removed = previous.keys - snapshot.keys
            val changed = snapshot.filter { (key, value) ->
                !previous.containsKey(key) || previous[key] != value
            }
            if (removed.isEmpty() && changed.isEmpty()) return true
            val editor = remote.edit()
            removed.forEach(editor::remove)
            changed.forEach { (key, value) -> editor.putRemoteValue(key, value) }
            editor.commit()
        } catch (th: Throwable) {
            Log.w(TAG, "Could not mirror config prefs to LSPosed", th)
            false
        }
    }

    private fun SharedPreferences.Editor.putRemoteValue(key: String, value: Any?) {
        when (value) {
            is Boolean -> putBoolean(key, value)
            is Float -> putFloat(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is String -> putString(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }
}
