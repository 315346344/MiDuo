package com.aritxonly.myhypermodifier.fold18

import android.content.SharedPreferences
import java.util.Locale

/** Immutable snapshot of fold rotation / split preferences. */
data class FoldPrefsSnapshot(
    val globalMode: String,
    val hintMs: Int,
    val rotationExempt: Set<String>,
    val perAppModes: Map<String, String>,
    val splitEnabled: Boolean,
    val splitSide: String,
    val splitExempt: Set<String>,
)

/**
 * Process-local holder for SystemUI (and later hooks) to read the last loaded snapshot
 * without touching SharedPreferences on the hot path.
 */
object FoldPrefsHolder {
    @Volatile
    private var snapshot: FoldPrefsSnapshot = FoldPrefs.defaults()

    @JvmStatic
    fun get(): FoldPrefsSnapshot = snapshot

    @JvmStatic
    fun update(next: FoldPrefsSnapshot) {
        snapshot = next
    }
}

/**
 * Read/write helpers for `rotation.*` / `split.*` keys inside `modifier_settings`.
 *
 * Settings process writes via [save] / individual writers; SystemUI loads via [load]
 * into [FoldPrefsHolder].
 */
object FoldPrefs {
    const val MODE_SEMI = "SEMI"
    const val MODE_AUTO_ON = "AUTO_ON"
    const val MODE_AUTO_OFF = "AUTO_OFF"

    const val SIDE_LEFT = "LEFT"
    const val SIDE_RIGHT = "RIGHT"

    const val HINT_MS_MIN = 1_000
    const val HINT_MS_MAX = 60_000
    const val HINT_MS_DEFAULT = 3_000

    fun defaults(): FoldPrefsSnapshot = FoldPrefsSnapshot(
        globalMode = MODE_SEMI,
        hintMs = HINT_MS_DEFAULT,
        rotationExempt = DefaultGamePackages.LIST,
        perAppModes = emptyMap(),
        splitEnabled = false,
        splitSide = SIDE_LEFT,
        splitExempt = DefaultGamePackages.LIST,
    )

    fun clampHintMs(ms: Int): Int = ms.coerceIn(HINT_MS_MIN, HINT_MS_MAX)

    fun load(prefs: SharedPreferences): FoldPrefsSnapshot {
        val defaults = defaults()
        return FoldPrefsSnapshot(
            globalMode = normalizeMode(
                prefs.getString(FoldPrefsKeys.ROTATION_GLOBAL_MODE, defaults.globalMode),
            ),
            hintMs = clampHintMs(readHintMs(prefs, defaults.hintMs)),
            rotationExempt = if (prefs.contains(FoldPrefsKeys.ROTATION_EXEMPT)) {
                parsePackageList(prefs.getString(FoldPrefsKeys.ROTATION_EXEMPT, ""))
            } else {
                defaults.rotationExempt
            },
            perAppModes = parsePerAppModes(
                prefs.getString(FoldPrefsKeys.ROTATION_PER_APP, ""),
            ),
            splitEnabled = readBoolean(
                prefs,
                FoldPrefsKeys.SPLIT_ENABLED,
                defaults.splitEnabled,
            ),
            splitSide = normalizeSide(
                prefs.getString(FoldPrefsKeys.SPLIT_SIDE, defaults.splitSide),
            ),
            splitExempt = if (prefs.contains(FoldPrefsKeys.SPLIT_EXEMPT)) {
                parsePackageList(prefs.getString(FoldPrefsKeys.SPLIT_EXEMPT, ""))
            } else {
                defaults.splitExempt
            },
        )
    }

    private fun readHintMs(prefs: SharedPreferences, defaultValue: Int): Int {
        if (!prefs.contains(FoldPrefsKeys.ROTATION_HINT_MS)) return defaultValue
        return try {
            prefs.getInt(FoldPrefsKeys.ROTATION_HINT_MS, defaultValue)
        } catch (_: ClassCastException) {
            // Remote bridges occasionally surface numbers as String / Long.
            prefs.getString(FoldPrefsKeys.ROTATION_HINT_MS, null)?.toIntOrNull()
                ?: prefs.getAll()[FoldPrefsKeys.ROTATION_HINT_MS].let { raw ->
                    when (raw) {
                        is Number -> raw.toInt()
                        else -> defaultValue
                    }
                }
        }
    }

    /** Remote prefs may surface booleans as Int/String; never let that wipe the whole snapshot. */
    private fun readBoolean(prefs: SharedPreferences, key: String, defaultValue: Boolean): Boolean {
        if (!prefs.contains(key)) return defaultValue
        return try {
            prefs.getBoolean(key, defaultValue)
        } catch (_: ClassCastException) {
            when (val raw = prefs.getAll()[key]) {
                is Boolean -> raw
                is Number -> raw.toInt() != 0
                is String -> raw.equals("true", ignoreCase = true) || raw == "1"
                else -> defaultValue
            }
        }
    }

    fun save(prefs: SharedPreferences, snapshot: FoldPrefsSnapshot): Boolean {
        return prefs.edit()
            .putString(FoldPrefsKeys.ROTATION_GLOBAL_MODE, normalizeMode(snapshot.globalMode))
            .putInt(FoldPrefsKeys.ROTATION_HINT_MS, clampHintMs(snapshot.hintMs))
            .putString(FoldPrefsKeys.ROTATION_EXEMPT, serializePackageList(snapshot.rotationExempt))
            .putString(FoldPrefsKeys.ROTATION_PER_APP, serializePerAppModes(snapshot.perAppModes))
            .putBoolean(FoldPrefsKeys.SPLIT_ENABLED, snapshot.splitEnabled)
            .putString(FoldPrefsKeys.SPLIT_SIDE, normalizeSide(snapshot.splitSide))
            .putString(FoldPrefsKeys.SPLIT_EXEMPT, serializePackageList(snapshot.splitExempt))
            .commit()
    }

    fun writeGlobalMode(prefs: SharedPreferences, mode: String): Boolean =
        prefs.edit().putString(FoldPrefsKeys.ROTATION_GLOBAL_MODE, normalizeMode(mode)).commit()

    fun writeHintMs(prefs: SharedPreferences, hintMs: Int): Boolean =
        prefs.edit().putInt(FoldPrefsKeys.ROTATION_HINT_MS, clampHintMs(hintMs)).commit()

    fun writeRotationExempt(prefs: SharedPreferences, packages: Collection<String>): Boolean =
        prefs.edit().putString(FoldPrefsKeys.ROTATION_EXEMPT, serializePackageList(packages)).commit()

    fun writePerAppModes(prefs: SharedPreferences, modes: Map<String, String>): Boolean =
        prefs.edit().putString(FoldPrefsKeys.ROTATION_PER_APP, serializePerAppModes(modes)).commit()

    fun writeSplitEnabled(prefs: SharedPreferences, enabled: Boolean): Boolean =
        prefs.edit().putBoolean(FoldPrefsKeys.SPLIT_ENABLED, enabled).commit()

    fun writeSplitSide(prefs: SharedPreferences, side: String): Boolean =
        prefs.edit().putString(FoldPrefsKeys.SPLIT_SIDE, normalizeSide(side)).commit()

    fun writeSplitExempt(prefs: SharedPreferences, packages: Collection<String>): Boolean =
        prefs.edit().putString(FoldPrefsKeys.SPLIT_EXEMPT, serializePackageList(packages)).commit()

    fun parsePackageList(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        val out = linkedSetOf<String>()
        for (token in raw.split(',', '\n', '\r', ';')) {
            val pkg = token.trim()
            if (pkg.isNotEmpty()) out.add(pkg)
        }
        return out
    }

    fun serializePackageList(packages: Collection<String>): String =
        packages.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("\n")

    fun parsePerAppModes(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = linkedMapOf<String, String>()
        for (line in raw.split('\n', '\r')) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val eq = trimmed.indexOf('=')
            if (eq <= 0) continue
            val pkg = trimmed.substring(0, eq).trim()
            val mode = normalizeMode(trimmed.substring(eq + 1).trim())
            if (pkg.isNotEmpty()) out[pkg] = mode
        }
        return out
    }

    fun serializePerAppModes(modes: Map<String, String>): String =
        modes.entries.asSequence()
            .map { (pkg, mode) -> pkg.trim() to normalizeMode(mode) }
            .filter { (pkg, _) -> pkg.isNotEmpty() }
            .distinctBy { it.first }
            .joinToString("\n") { (pkg, mode) -> "$pkg=$mode" }

    fun normalizeMode(raw: String?): String {
        val value = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return when (value) {
            MODE_AUTO_ON, MODE_AUTO_OFF, MODE_SEMI -> value
            else -> MODE_SEMI
        }
    }

    fun normalizeSide(raw: String?): String {
        val value = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return when (value) {
            SIDE_RIGHT -> SIDE_RIGHT
            else -> SIDE_LEFT
        }
    }
}
