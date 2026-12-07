package com.aritxonly.myhypermodifier.fold18

/**
 * Remote / local SharedPreferences keys for 18 Fold rotation.
 *
 * Stored in the same `modifier_settings` prefs file as bottom-bar switches,
 * namespaced under `rotation.*` so they never collide.
 */
object FoldPrefsKeys {
    const val ROTATION_GLOBAL_MODE = "rotation.global_mode" // SEMI | AUTO_ON | AUTO_OFF
    const val ROTATION_HINT_MS = "rotation.hint_ms" // 1000..60000
    const val ROTATION_EXEMPT = "rotation.exempt_packages"
    const val ROTATION_PER_APP = "rotation.per_app_modes"
}
