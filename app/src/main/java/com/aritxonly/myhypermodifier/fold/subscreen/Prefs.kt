package com.aritxonly.myhypermodifier.fold.subscreen

import android.content.Context
import android.content.SharedPreferences

/** Desktop glass-mask preferences (`hg6325`), matching 18duo pt. */
object Prefs {
    const val NAME = "hg6325"
    const val KEY_MASTER = "master"
    val GLASS_BITS: IntArray = intArrayOf(1, 4, 8)

    fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun bitKey(bit: Int): String = "g$bit"

    fun isMasterEnabled(context: Context): Boolean =
        preferences(context).getBoolean(KEY_MASTER, true)

    fun setMasterEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY_MASTER, enabled).apply()
    }

    fun isBitEnabled(context: Context, bit: Int): Boolean =
        preferences(context).getBoolean(bitKey(bit), true)

    fun setBitEnabled(context: Context, bit: Int, enabled: Boolean) {
        preferences(context).edit().putBoolean(bitKey(bit), enabled).apply()
    }

    /** Compute mask: 0 when master off; otherwise OR of enabled g1/g4/g8 bits. */
    fun computeMask(context: Context): Int {
        val prefs = preferences(context)
        if (!prefs.getBoolean(KEY_MASTER, true)) return 0
        var mask = 0
        for (bit in GLASS_BITS) {
            if (prefs.getBoolean(bitKey(bit), true)) {
                mask = mask or bit
            }
        }
        return mask
    }

    fun syncMasterFromMaskFile(context: Context) {
        val mask = GlassMask.readMask()
        if (mask < 0) return
        val enabled = mask > 0
        val prefs = preferences(context)
        if (prefs.getBoolean(KEY_MASTER, true) != enabled) {
            prefs.edit().putBoolean(KEY_MASTER, enabled).apply()
            GlassMask.log("sync master=$enabled from file mask=$mask")
        }
    }
}
