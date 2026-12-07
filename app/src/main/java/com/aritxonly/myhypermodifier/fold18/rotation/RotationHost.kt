package com.aritxonly.myhypermodifier.fold18.rotation

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import com.aritxonly.myhypermodifier.fold18.FoldPrefs
import com.aritxonly.myhypermodifier.fold18.FoldPrefsHolder

/**
 * SystemUI host for Xiaomi 18 Fold semi-auto / auto-on / auto-off rotation.
 *
 * No face / camera path. Prefer reading [FoldPrefsHolder] on every decision so
 * remote prefs changes apply without a dedicated bus.
 */
internal object RotationHost {
    private const val TAG = "MiDuoRotate"
    private const val SEMI_SETTLE_MS = 280L
    private const val SEMI_COOLDOWN_MS = 500L
    private const val SEMI_TAP_COOLDOWN_MS = 700L

    @Volatile private var started = false
    @Volatile private var context: Context? = null
    @Volatile private var trigger: DeviceOrientationTrigger? = null
    @Volatile private var overlay: RotateHintOverlay? = null
    @Volatile private var probe: ForegroundProbe? = null
    @Volatile private var writer: RotationSettingsWriter? = null

    @Volatile private var semiCooldownUntil = 0L
    @Volatile private var semiLastTarget = -1
    @Volatile private var semiHintAtMs = 0L
    @Volatile private var lastAppliedMode: String? = null

    private val main = Handler(Looper.getMainLooper())
    private val settleRunnable = Runnable {
        runCatching { confirmSemiHint() }
            .onFailure { Log.w(TAG, "confirmSemiHint failed", it) }
    }

    @JvmStatic
    fun start(hostContext: Context) {
        if (started) {
            onPrefsChanged()
            return
        }
        try {
            val ctx = hostContext.applicationContext ?: hostContext
            context = ctx
            writer = RotationSettingsWriter(ctx)
            probe = ForegroundProbe(ctx)
            overlay = RotateHintOverlay(ctx) { target ->
                runCatching { applySemiRotation(target) }
                    .onFailure { Log.w(TAG, "applySemiRotation failed", it) }
            }
            val t = DeviceOrientationTrigger(ctx) { reason, _ ->
                runCatching { onDeviceMoved(reason) }
                    .onFailure { Log.w(TAG, "onDeviceMoved failed", it) }
            }
            trigger = t
            if (!t.available) {
                Log.w(TAG, "no orientation sensors; host idle")
            } else {
                t.start()
            }
            started = true
            Log.i(TAG, "RotationHost started")
            onPrefsChanged()
        } catch (t: Throwable) {
            Log.e(TAG, "RotationHost.start failed (swallowed)", t)
        }
    }

    /** Called after FoldPrefsHolder reload so AUTO_ON / AUTO_OFF apply immediately. */
    @JvmStatic
    fun onPrefsChanged() {
        if (!started) return
        runCatching { applyModePolicy("prefs") }
            .onFailure { Log.w(TAG, "onPrefsChanged failed", it) }
    }

    @JvmStatic
    fun stop() {
        runCatching {
            main.removeCallbacks(settleRunnable)
            trigger?.stop()
            overlay?.destroy()
            trigger = null
            overlay = null
            probe = null
            writer = null
            context = null
            started = false
            lastAppliedMode = null
            Log.i(TAG, "RotationHost stopped")
        }.onFailure { Log.w(TAG, "stop failed", it) }
    }

    private fun effectiveMode(): String {
        val snap = FoldPrefsHolder.get()
        val pkg = runCatching { probe?.packageName() }.getOrNull()
        return ModeResolver.resolve(snap, pkg)
    }

    private fun applyModePolicy(reason: String) {
        val mode = effectiveMode()
        when (mode) {
            ModeResolver.MODE_EXEMPT -> {
                hideHint()
                // Leave accelerometer alone for exempt apps.
                lastAppliedMode = mode
                Log.i(TAG, "mode=EXEMPT ($reason) — no intervention")
            }
            FoldPrefs.MODE_SEMI -> {
                // Engage manual control so a later tap can stick.
                writer?.engageManualControl()
                if (lastAppliedMode != FoldPrefs.MODE_SEMI) {
                    Log.i(TAG, "mode=SEMI ($reason) — sensors + hint path")
                }
                lastAppliedMode = mode
            }
            FoldPrefs.MODE_AUTO_ON -> {
                hideHint()
                writer?.enableSystemAutoRotate()
                lastAppliedMode = mode
                Log.i(TAG, "mode=AUTO_ON ($reason) — accelerometer=1")
            }
            FoldPrefs.MODE_AUTO_OFF -> {
                hideHint()
                writer?.disableSystemAutoRotate()
                lastAppliedMode = mode
                Log.i(TAG, "mode=AUTO_OFF ($reason) — accelerometer=0")
            }
            else -> {
                hideHint()
                lastAppliedMode = mode
            }
        }
    }

    private fun onDeviceMoved(reason: String) {
        val mode = effectiveMode()
        when (mode) {
            FoldPrefs.MODE_SEMI -> scheduleSemiSettle(reason)
            FoldPrefs.MODE_AUTO_ON, FoldPrefs.MODE_AUTO_OFF, ModeResolver.MODE_EXEMPT -> {
                // Keep system flag in sync if prefs/fg package flipped without a prefs event.
                if (mode != lastAppliedMode) applyModePolicy("fg+$reason")
            }
            else -> Unit
        }
    }

    private fun scheduleSemiSettle(reason: String) {
        main.removeCallbacks(settleRunnable)
        main.postDelayed(settleRunnable, SEMI_SETTLE_MS)
        Log.i(TAG, "semi settle scheduled ($reason)")
    }

    private fun confirmSemiHint() {
        if (effectiveMode() != FoldPrefs.MODE_SEMI) {
            hideHint()
            return
        }
        val t = trigger ?: return
        val now = SystemClock.elapsedRealtime()
        val target = GravitySector.semiTarget(
            gravityFresh = t.gravityFresh(now),
            ax = t.gravityAx,
            ay = t.gravityAy,
            lastCode = t.lastCode,
        )
        val current = currentDisplayRotation()
        val snap = FoldPrefsHolder.get()
        val repeatMs = FoldPrefs.clampHintMs(snap.hintMs).toLong()
        val show = SemiHintLogic.shouldShow(
            now = now,
            cooldownUntil = semiCooldownUntil,
            target = target,
            current = current,
            lastTarget = semiLastTarget,
            lastHintAt = semiHintAtMs,
            repeatSuppressMs = repeatMs,
        )
        if (!show || target == null) {
            Log.i(
                TAG,
                "semi skip target=$target current=$current " +
                    "cooldown=${now < semiCooldownUntil}",
            )
            return
        }
        writer?.engageManualControl()
        val ok = overlay?.show(target) == true
        if (ok) {
            semiLastTarget = target
            semiHintAtMs = now
            semiCooldownUntil = now + SEMI_COOLDOWN_MS
            Log.i(
                TAG,
                "semi hint shown → ${SemiHintLogic.rotName(target)} " +
                    "(was ${SemiHintLogic.rotName(current)})",
            )
        } else {
            Log.w(TAG, "semi hint show failed")
        }
    }

    private fun applySemiRotation(target: Int) {
        val now = SystemClock.elapsedRealtime()
        semiCooldownUntil = now + SEMI_TAP_COOLDOWN_MS
        semiLastTarget = target
        semiHintAtMs = 0L

        if (effectiveMode() != FoldPrefs.MODE_SEMI) {
            Log.i(TAG, "semi tap ignored — mode changed")
            return
        }
        val w = writer ?: return
        w.engageManualControl()
        if (w.readAccelerometerRotation() != 0) {
            Log.w(TAG, "semi tap ignored — ACCELEROMETER_ROTATION still on")
            return
        }
        val cur = currentDisplayRotation()
        if (cur == target) {
            Log.i(TAG, "semi tap noop — already ${SemiHintLogic.rotName(target)}")
            return
        }
        val ok = w.writeUserRotation(target)
        Log.i(
            TAG,
            "semi tap → USER_ROTATION=$target (${SemiHintLogic.rotName(target)}) " +
                "from=${SemiHintLogic.rotName(cur)} ok=$ok",
        )
    }

    private fun currentDisplayRotation(): Int {
        val ctx = context ?: return 0
        return runCatching {
            (ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
                ?.rotation
        }.getOrNull()
            ?: writer?.readUserRotation()
            ?: 0
    }

    private fun hideHint() {
        runCatching { overlay?.hide() }
            .onFailure { Log.w(TAG, "hideHint failed", it) }
    }
}
