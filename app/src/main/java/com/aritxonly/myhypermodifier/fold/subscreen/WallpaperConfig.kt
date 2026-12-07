package com.aritxonly.myhypermodifier.fold.subscreen

import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.view.Display

/**
 * Wallpaper right-align prefs in SharedPreferences `config` (keys from 18duo eo0 / go0).
 *
 * - wallpaperRight
 * - wallpaperOuterW / wallpaperOuterH
 * - wallpaperTarget (`all` / `home` / `lock`)
 * - wallpaperAppliedAt
 */
data class WallpaperConfigSnapshot(
    val rightAlign: Boolean = false,
    val outerW: Int = 0,
    val outerH: Int = 0,
    val target: String = "all",
    val appliedAt: Long = 0L,
)

object WallpaperConfig {
    const val PREFS = ConfigPrefsBridge.PREFS

    const val KEY_RIGHT = "wallpaperRight"
    const val KEY_OUTER_W = "wallpaperOuterW"
    const val KEY_OUTER_H = "wallpaperOuterH"
    const val KEY_TARGET = "wallpaperTarget"
    const val KEY_APPLIED_AT = "wallpaperAppliedAt"

    val TARGET_OPTIONS = listOf(
        "all" to "全部",
        "home" to "只裁桌面",
        "lock" to "只裁锁屏",
    )

    fun preferences(context: Context): SharedPreferences =
        ConfigPrefsBridge.preferences(context)

    fun normalizeTarget(raw: String?): String = when (raw) {
        "home", "lock" -> raw
        "both" -> "all"
        else -> "all"
    }

    fun targetLabel(target: String): String =
        TARGET_OPTIONS.firstOrNull { it.first == normalizeTarget(target) }?.second ?: "全部"

    fun load(context: Context): WallpaperConfigSnapshot {
        val prefs = preferences(context)
        return WallpaperConfigSnapshot(
            rightAlign = prefs.getBoolean(KEY_RIGHT, false),
            outerW = prefs.getInt(KEY_OUTER_W, 0),
            outerH = prefs.getInt(KEY_OUTER_H, 0),
            target = normalizeTarget(prefs.getString(KEY_TARGET, "all")),
            appliedAt = prefs.getLong(KEY_APPLIED_AT, 0L),
        )
    }

    fun setRightAlign(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY_RIGHT, enabled).commit()
        ConfigPrefsBridge.pushToRemote(context)
    }

    fun setOuterSize(context: Context, width: Int, height: Int) {
        preferences(context).edit()
            .putInt(KEY_OUTER_W, width)
            .putInt(KEY_OUTER_H, height)
            .commit()
        ConfigPrefsBridge.pushToRemote(context)
    }

    fun setTarget(context: Context, target: String) {
        preferences(context).edit()
            .putString(KEY_TARGET, normalizeTarget(target))
            .commit()
        ConfigPrefsBridge.pushToRemote(context)
    }

    /** Probe the smallest physical display (outer cover) via DisplayManager (no root). */
    fun probeOuterSize(context: Context): IntArray {
        return try {
            val dm = context.getSystemService(DisplayManager::class.java) ?: return intArrayOf(0, 0)
            var best = intArrayOf(0, 0)
            var bestArea = Long.MAX_VALUE
            for (display in dm.displays) {
                val mode: Display.Mode = display.mode ?: continue
                val w = mode.physicalWidth
                val h = mode.physicalHeight
                val area = w.toLong() * h
                if (area > 0 && area < bestArea) {
                    best = intArrayOf(w, h)
                    bestArea = area
                }
            }
            best
        } catch (_: Throwable) {
            intArrayOf(0, 0)
        }
    }

    fun ensureOuterSize(context: Context): WallpaperConfigSnapshot {
        val current = load(context)
        if (current.outerW > 0 && current.outerH > 0) return current
        val probed = probeOuterSize(context)
        if (probed[0] <= 0 || probed[1] <= 0) return current
        setOuterSize(context, probed[0], probed[1])
        return current.copy(outerW = probed[0], outerH = probed[1])
    }
}
