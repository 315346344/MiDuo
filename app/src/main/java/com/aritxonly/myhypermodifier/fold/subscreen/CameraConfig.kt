package com.aritxonly.myhypermodifier.fold.subscreen

import android.content.Context
import android.content.SharedPreferences
import com.aritxonly.myhypermodifier.fold.subscreen.hooks.u20
import java.io.File

/**
 * Outer-screen camera video prefs (`config`), keys from 18duo za.
 *
 * Writes local SharedPreferences then mirrors via [ConfigPrefsBridge] so LSPosed
 * `getRemotePreferences("config")` sees the same values.
 */
data class CameraConfigSnapshot(
    val enabled: Boolean = true,
    val video: String = "",
    val mute: Boolean = true,
    val fit: String = "crop", // "crop" or "fit"
    val fallback: Boolean = true,
    val displayId: Int = 1,
    val hidePreview: Boolean = false,
    val toggleButton: Boolean = true,
    val buttonPlacement: String = "inner",
    val startVideoOn: Boolean = false,
) {
    val fitFull: Boolean get() = fit == "fit"
}

object CameraConfig {
    const val PREFS = ConfigPrefsBridge.PREFS

    const val KEY_ENABLED = "enabled"
    const val KEY_VIDEO = "video"
    const val KEY_MUTE = "mute"
    const val KEY_FIT = "fit"
    const val KEY_FALLBACK = "fallback"
    const val KEY_DISPLAY_ID = "displayId"
    const val KEY_HIDE_PREVIEW = "hidePreview"
    const val KEY_TOGGLE_BUTTON = "toggleButton"
    const val KEY_BUTTON_PLACEMENT = "buttonPlacement"
    const val KEY_START_VIDEO_ON = "startVideoOn"

    fun preferences(context: Context): SharedPreferences =
        ConfigPrefsBridge.preferences(context)

    fun load(context: Context): CameraConfigSnapshot {
        val prefs = preferences(context)
        val storedVideo = prefs.getString(KEY_VIDEO, "").orEmpty()
        return CameraConfigSnapshot(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            video = resolveVideoPath(storedVideo),
            mute = prefs.getBoolean(KEY_MUTE, true),
            fit = prefs.getString(KEY_FIT, "crop") ?: "crop",
            fallback = prefs.getBoolean(KEY_FALLBACK, true),
            displayId = prefs.getInt(KEY_DISPLAY_ID, 1),
            hidePreview = prefs.getBoolean(KEY_HIDE_PREVIEW, false),
            toggleButton = prefs.getBoolean(KEY_TOGGLE_BUTTON, true),
            buttonPlacement = prefs.getString(KEY_BUTTON_PLACEMENT, "inner") ?: "inner",
            startVideoOn = prefs.getBoolean(KEY_START_VIDEO_ON, false),
        )
    }

    fun save(context: Context, value: CameraConfigSnapshot) {
        preferences(context).edit()
            .putBoolean(KEY_ENABLED, value.enabled)
            .putString(KEY_VIDEO, value.video)
            .putBoolean(KEY_MUTE, value.mute)
            .putString(KEY_FIT, if (value.fit == "fit") "fit" else "crop")
            .putBoolean(KEY_FALLBACK, value.fallback)
            .putInt(KEY_DISPLAY_ID, value.displayId)
            .putBoolean(KEY_HIDE_PREVIEW, value.hidePreview)
            .putBoolean(KEY_TOGGLE_BUTTON, value.toggleButton)
            .putString(KEY_BUTTON_PLACEMENT, value.buttonPlacement)
            .putBoolean(KEY_START_VIDEO_ON, value.startVideoOn)
            .commit()
        ConfigPrefsBridge.pushToRemote(context)
    }

    fun materialDir(): String = u20.k()

    fun latestMaterial(): File? = u20.e()

    fun resolveVideoPath(path: String): String {
        if (path.isNotBlank()) {
            val file = File(path)
            if (file.isFile && file.canRead()) return path
        }
        return u20.e()?.absolutePath.orEmpty()
    }

    fun copyVideoToMaterial(source: File): File? {
        return try {
            val dir = File(materialDir())
            if (!dir.exists()) dir.mkdirs()
            val dest = File(dir, "clip.mp4")
            source.inputStream().use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            dest
        } catch (_: Throwable) {
            null
        }
    }
}
