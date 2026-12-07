package com.aritxonly.myhypermodifier.fold18

import android.content.Context
import android.content.SharedPreferences
import com.aritxonly.myhypermodifier.ModifierSettingsStore

/**
 * Settings-process facade: write [FoldPrefs] into the same `modifier_settings`
 * SharedPreferences that [ModifierSettingsStore] uses, then mirror to LSPosed
 * remote prefs without rewriting glass keys.
 */
object FoldPrefsBridge {
    @JvmStatic
    fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(
            ModifierSettingsStore.PREFS,
            Context.MODE_PRIVATE,
        )

    @JvmStatic
    fun load(context: Context): FoldPrefsSnapshot = FoldPrefs.load(preferences(context))

    @JvmStatic
    fun writeGlobalMode(context: Context, mode: String) {
        FoldPrefs.writeGlobalMode(preferences(context), mode)
        ModifierSettingsStore.pushToRemote(context)
    }

    @JvmStatic
    fun writeHintMs(context: Context, hintMs: Int) {
        FoldPrefs.writeHintMs(preferences(context), hintMs)
        ModifierSettingsStore.pushToRemote(context)
    }

    @JvmStatic
    fun writeHintSeconds(context: Context, seconds: Int) {
        writeHintMs(context, seconds * 1_000)
    }

    @JvmStatic
    fun writeRotationExempt(context: Context, packages: Collection<String>) {
        FoldPrefs.writeRotationExempt(preferences(context), packages)
        ModifierSettingsStore.pushToRemote(context)
    }

    @JvmStatic
    fun writePerAppModes(context: Context, modes: Map<String, String>) {
        FoldPrefs.writePerAppModes(preferences(context), modes)
        ModifierSettingsStore.pushToRemote(context)
    }

    @JvmStatic
    fun restoreDefaultRotationExempt(context: Context) {
        writeRotationExempt(context, DefaultGamePackages.LIST)
    }
}
