package com.aritxonly.myhypermodifier

import android.content.Context
import android.content.SharedPreferences
import android.util.Log

/**
 * Drops leftover SoftGlass / multi-dock / gesture-handle preference keys that older builds wrote
 * so they stop syncing into LSPosed remote prefs.
 */
internal object LegacyPrefsCleanup {
    private const val TAG = "SoftGlassNav"

    private val STALE_FLOATING_KEYS = setOf(
        "alipay_floating_navigation_enabled",
        "mi_home_floating_navigation_enabled",
        "amap_floating_navigation_enabled",
        "amap_hide_long_press_voice_tab_enabled",
        "bilibili_floating_navigation_enabled",
        "taobao_floating_navigation_enabled",
        "jingdong_floating_navigation_enabled",
        "qq_floating_navigation_enabled",
        "qq_music_floating_navigation_enabled",
        "xiaohongshu_floating_navigation_enabled",
        "weibo_floating_navigation_enabled",
        "wechat_floating_navigation_enabled",
        "we_chat_floating_navigation_enabled",
        "wechat_navigation_badges_enabled",
        "douyin_lite_floating_navigation_enabled",
        "kuaishou_floating_navigation_enabled",
        "kuaishou_lite_floating_navigation_enabled",
        "pinduoduo_floating_navigation_enabled",
        "xianyu_floating_navigation_enabled",
        "douyin_mall_floating_navigation_enabled",
        "cainiao_floating_navigation_enabled",
        "xiaomi_health_floating_navigation_enabled",
        "mi_music_floating_navigation_enabled",
        "market_floating_navigation_enabled",
        "xiaomi_community_floating_navigation_enabled",
        "spotify_floating_navigation_enabled",
        "spotify_favorite_button_enabled",
        "spotify_shuffle_button_enabled",
        "nio_floating_navigation_enabled",
        "piliplus_floating_navigation_enabled",
        "desktop_glass_enabled",
        "glass_mask",
        "hg6325_mask",
        "camera_hooks_enabled",
        "wallpaper_hooks_enabled",
        "split_enabled",
        "light_fold_split_enabled",
        // Removed gesture-handle feature (system can hide the pill natively).
        "gesture_handle_enabled",
        "gesture_handle_preset",
        "gesture_handle_module_preset",
        "gesture_handle_app_modes",
        "gesture_handle_touch_reveal",
        "gesture_handle_swipe_motion",
        "gesture_handle_touch_area_dp",
        "gesture_handle_scope_packages",
    )

    fun scrub(context: Context) {
        scrub(context.getSharedPreferences(ModifierSettingsStore.PREFS, Context.MODE_PRIVATE))
    }

    fun scrub(preferences: SharedPreferences) {
        val existing = preferences.all.keys
        val remove = existing.filter { key ->
            key in STALE_FLOATING_KEYS ||
                (key.endsWith("_floating_navigation_enabled") &&
                    key != "douyin_floating_navigation_enabled")
        }
        if (remove.isEmpty()) return
        val editor = preferences.edit()
        remove.forEach(editor::remove)
        if (editor.commit()) {
            Log.i(TAG, "Scrubbed legacy prefs keys=${remove.size}")
        }
    }
}
