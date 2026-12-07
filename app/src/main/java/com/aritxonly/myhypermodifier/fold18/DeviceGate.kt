package com.aritxonly.myhypermodifier.fold18

import android.os.Build
import java.util.Locale

/**
 * Hardware gate for Xiaomi 18 Fold (codename lhasa).
 *
 * Detection is intentionally narrow: exact MODEL `2608BPX34C`, and/or
 * DEVICE/PRODUCT containing `lhasa` (case-insensitive). Other foldables stay out.
 */
object DeviceGate {
    private const val MODEL_18_FOLD = "2608BPX34C"
    private const val CODENAME = "lhasa"

    fun isXiaomi18Fold(): Boolean {
        if (MODEL_18_FOLD.equals(Build.MODEL, ignoreCase = true)) return true
        val device = Build.DEVICE.orEmpty().lowercase(Locale.ROOT)
        val product = Build.PRODUCT.orEmpty().lowercase(Locale.ROOT)
        return device.contains(CODENAME) || product.contains(CODENAME)
    }
}
