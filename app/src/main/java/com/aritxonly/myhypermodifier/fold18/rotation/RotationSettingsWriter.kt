package com.aritxonly.myhypermodifier.fold18.rotation

import android.content.Context
import android.provider.Settings
import android.util.Log
import android.view.Surface

/**
 * Minimal Settings.System writers for SEMI / AUTO_ON / AUTO_OFF.
 * All failures are swallowed — never crash SystemUI.
 */
internal class RotationSettingsWriter(private val context: Context) {

    fun readUserRotation(): Int? = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.USER_ROTATION)
    }.getOrNull()

    fun readAccelerometerRotation(): Int? = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION)
    }.getOrNull()

    fun writeUserRotation(rotation: Int): Boolean {
        if (rotation !in Surface.ROTATION_0..Surface.ROTATION_270) return false
        return runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.USER_ROTATION,
                rotation,
            )
        }.onFailure { Log.w(TAG, "USER_ROTATION write failed rot=$rotation", it) }
            .getOrDefault(false)
    }

    fun writeAccelerometerRotation(enabled: Boolean): Boolean {
        val value = if (enabled) 1 else 0
        return runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                value,
            )
        }.onFailure { Log.w(TAG, "ACCELEROMETER_ROTATION write failed value=$value", it) }
            .getOrDefault(false)
    }

    /** Lock auto-rotate so USER_ROTATION sticks (SEMI takeover). */
    fun engageManualControl(): Boolean = writeAccelerometerRotation(false)

    fun enableSystemAutoRotate(): Boolean = writeAccelerometerRotation(true)

    fun disableSystemAutoRotate(): Boolean = writeAccelerometerRotation(false)

    private companion object {
        const val TAG = "MiDuoRotate"
    }
}
