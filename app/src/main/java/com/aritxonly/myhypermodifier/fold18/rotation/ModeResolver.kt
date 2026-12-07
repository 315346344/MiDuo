package com.aritxonly.myhypermodifier.fold18.rotation

import com.aritxonly.myhypermodifier.fold18.FoldPrefs
import com.aritxonly.myhypermodifier.fold18.FoldPrefsSnapshot

/**
 * Effective rotation mode for the foreground package.
 *
 * Resolver order (plan): exempt → per-app → global.
 * Exempt means "do not intervene" (no hint, no accel force).
 */
internal object ModeResolver {
    const val MODE_EXEMPT = "EXEMPT"

    fun resolve(snapshot: FoldPrefsSnapshot, packageName: String?): String {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isNotEmpty() && pkg in snapshot.rotationExempt) {
            return MODE_EXEMPT
        }
        if (pkg.isNotEmpty()) {
            snapshot.perAppModes[pkg]?.let { return FoldPrefs.normalizeMode(it) }
        }
        return FoldPrefs.normalizeMode(snapshot.globalMode)
    }
}
