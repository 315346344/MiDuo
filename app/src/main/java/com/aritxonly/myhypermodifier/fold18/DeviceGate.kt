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
        val model = Build.MODEL.orEmpty()
        if (MODEL_18_FOLD.equals(model, ignoreCase = true)) return true
        if (model.contains("2608BPX34", ignoreCase = true)) return true
        val device = Build.DEVICE.orEmpty().lowercase(Locale.ROOT)
        val product = Build.PRODUCT.orEmpty().lowercase(Locale.ROOT)
        val hardware = Build.HARDWARE.orEmpty().lowercase(Locale.ROOT)
        if (device.contains(CODENAME) || product.contains(CODENAME) || hardware.contains(CODENAME)) {
            return true
        }
        // Some builds surface a marketing string instead of the SKU.
        val marketing = model.lowercase(Locale.ROOT)
        return marketing.contains("18 fold") || marketing.contains("18fold")
    }
}
