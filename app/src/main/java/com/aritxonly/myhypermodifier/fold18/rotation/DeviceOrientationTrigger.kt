package com.aritxonly.myhypermodifier.fold18.rotation

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.util.Log
import kotlin.math.abs

/**
 * Dual-path orientation trigger ported from HyperPlus (no face / gravity-ruler voting).
 *
 * 1) device_orientation (TYPE 27) — on-change primary
 * 2) gyroscope Z — fallback when TYPE 27 is silent (flat / soft tilt)
 * 3) gravity / accelerometer — continuous sector source for SEMI target (not a fire source)
 */
internal class DeviceOrientationTrigger(
    context: Context,
    private val minTriggerIntervalMs: Long = 300L,
    private val minGyroIntervalMs: Long = 400L,
    private val onTrigger: (reason: String, orientationCode: Int) -> Unit,
) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    val sensor: Sensor? = sensorManager.getDefaultSensor(SENSOR_TYPE_DEVICE_ORIENTATION)
    val gyro: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    val gravity: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    val gravityIsRawAccel: Boolean =
        gravity != null && gravity.type == Sensor.TYPE_ACCELEROMETER

    val available: Boolean get() = sensor != null || gyro != null || gravity != null

    @Volatile var gravityAx: Float = 0f
        private set
    @Volatile var gravityAy: Float = 0f
        private set
    @Volatile var gravityAtMs: Long = 0L
        private set
    @Volatile var lastCode: Int = -1
        private set

    @Volatile private var lastTriggerAtMs: Long = 0L
    @Volatile private var lastGyroTriggerAtMs: Long = 0L
    @Volatile private var started = false

    private var lastGyroAtMs = 0L
    private var motionEndAtMs = 0L
    private var spinDeg = 0f

    fun gravityFresh(now: Long = SystemClock.elapsedRealtime()): Boolean =
        gravityAtMs != 0L && now - gravityAtMs <= GRAVITY_MAX_AGE_MS

    fun start(): Boolean {
        if (started) return true
        var ok = false
        runCatching {
            sensor?.let {
                ok = sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) || ok
            }
            gyro?.let {
                ok = sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) || ok
            }
            gravity?.let {
                ok = sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) || ok
            }
        }.onFailure { Log.w(TAG, "sensor register failed", it) }
        started = ok
        Log.i(
            TAG,
            "trigger start=$ok device_orient=${sensor != null} gyro=${gyro != null} gravity=${gravity != null}",
        )
        return ok
    }

    fun stop() {
        if (!started) return
        runCatching { sensorManager.unregisterListener(this) }
            .onFailure { Log.w(TAG, "sensor unregister failed", it) }
        started = false
        lastGyroAtMs = 0L
        spinDeg = 0f
        gravityAtMs = 0L
        Log.i(TAG, "trigger stop")
    }

    override fun onSensorChanged(event: SensorEvent) {
        try {
            when (event.sensor.type) {
                SENSOR_TYPE_DEVICE_ORIENTATION -> onDeviceOrientation(event)
                Sensor.TYPE_GYROSCOPE -> onGyro(event)
                Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> onGravity(event)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "onSensorChanged swallowed", t)
        }
    }

    private fun onDeviceOrientation(event: SensorEvent) {
        val code = event.values.firstOrNull()?.toInt() ?: return
        if (code == lastCode) return
        lastCode = code
        fire("device_orientation=$code", code, minTriggerIntervalMs)
    }

    private fun onGravity(event: SensorEvent) {
        val ax = event.values.getOrElse(0) { 0f }
        val ay = event.values.getOrElse(1) { 0f }
        if (gravityIsRawAccel && gravityAtMs != 0L) {
            gravityAx += GRAVITY_EMA_ALPHA * (ax - gravityAx)
            gravityAy += GRAVITY_EMA_ALPHA * (ay - gravityAy)
        } else {
            gravityAx = ax
            gravityAy = ay
        }
        gravityAtMs = SystemClock.elapsedRealtime()
    }

    private fun onGyro(event: SensorEvent) {
        val tMs = event.timestamp / 1_000_000L
        val w = abs(event.values.getOrElse(2) { 0f })
        val dtMs = if (lastGyroAtMs == 0L) 0L else (tMs - lastGyroAtMs).coerceIn(0L, 200L)
        lastGyroAtMs = tMs
        if (tMs - motionEndAtMs > GYRO_IDLE_RESET_MS) spinDeg = 0f
        motionEndAtMs = tMs
        if (dtMs <= 0L) return
        if (w < GYRO_RATE_DPS) return
        spinDeg += w * dtMs / 1000f
        if (spinDeg < GYRO_MIN_SPIN_DEG) return
        spinDeg = 0f
        fire("gyro", CODE_GYRO, minGyroIntervalMs)
    }

    private fun fire(reason: String, code: Int, minIntervalMs: Long) {
        val now = SystemClock.elapsedRealtime()
        val base = if (code == CODE_GYRO) lastGyroTriggerAtMs else lastTriggerAtMs
        if (now - base < minIntervalMs) return
        if (code == CODE_GYRO) lastGyroTriggerAtMs = now else lastTriggerAtMs = now
        runCatching { onTrigger(reason, code) }
            .onFailure { Log.w(TAG, "onTrigger failed", it) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val TAG = "MiDuoRotate"
        const val SENSOR_TYPE_DEVICE_ORIENTATION = 27
        const val CODE_GYRO = -2
        const val GYRO_RATE_DPS = 60f
        const val GYRO_MIN_SPIN_DEG = 20f
        const val GYRO_IDLE_RESET_MS = 400L
        const val GRAVITY_EMA_ALPHA = 0.25f
        const val GRAVITY_MAX_AGE_MS = 1_500L
    }
}
