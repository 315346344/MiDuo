package com.aritxonly.myhypermodifier.fold18.rotation

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import com.aritxonly.myhypermodifier.fold18.FoldPrefs
import com.aritxonly.myhypermodifier.fold18.FoldPrefsHolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Minimal SEMI hint button (bottom-right / user-relative corner).
 *
 * Divergence from HyperPlus [RotateHintOverlay]: no ScreenForm / DisplaySize /
 * ActiveDisplay / HintSizePolicy fold-aware sizing; fixed ~56dp visual with
 * TYPE_STATUS_BAR_SUB_PANEL → APPLICATION_OVERLAY fallback.
 */
internal class RotateHintOverlay(
    context: Context,
    private val onTap: (Int) -> Unit,
) {
    private val appContext: Context = context.applicationContext ?: context
    private val wm: WindowManager? =
        runCatching { appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager }
            .getOrNull()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var view: HintView? = null
    @Volatile private var activeType: Int = -1

    val isShowing: Boolean get() = view?.isAttachedToWindow == true

    fun show(targetRotation: Int): Boolean {
        val w = wm ?: return false
        var ok = false
        onMainSync {
            try {
                val exist = view
                if (exist != null && exist.isAttachedToWindow) {
                    exist.setTarget(targetRotation)
                    exist.restartCountdown()
                    relayout()
                    ok = true
                    return@onMainSync
                }
                if (exist != null) {
                    view = null
                    runCatching { w.removeViewImmediate(exist) }
                }
                val v = HintView(appContext, targetRotation)
                val size = hintSize()
                val tried = if (activeType > 0) listOf(activeType) else typeCandidates
                var usedType = -1
                for (t in tried) {
                    val fail = runCatching { w.addView(v, layoutParams(size, targetRotation, t)) }
                        .exceptionOrNull()
                    if (fail == null) {
                        usedType = t
                        break
                    }
                    Log.w(TAG, "addView failed type=$t", fail)
                }
                if (usedType > 0) {
                    activeType = usedType
                    view = v
                    v.alpha = 0f
                    v.scaleX = 0.72f
                    v.scaleY = 0.72f
                    v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(ENTER_MS).start()
                    v.restartCountdown()
                    ok = true
                    Log.i(TAG, "hint shown target=$targetRotation type=$usedType")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "show failed", t)
            }
        }
        return ok
    }

    fun hide() {
        onMainSync {
            try {
                val v = view ?: return@onMainSync
                view = null
                v.cancelCountdown()
                v.animate().cancel()
                runCatching { wm?.removeViewImmediate(v) }
                    .onFailure { Log.w(TAG, "removeView failed", it) }
            } catch (t: Throwable) {
                Log.w(TAG, "hide failed", t)
            }
        }
    }

    fun destroy() = hide()

    private fun durationMs(): Long =
        FoldPrefs.clampHintMs(FoldPrefsHolder.get().hintMs).toLong()

    private fun layoutParams(size: HintSize, target: Int, type: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            size.viewPx,
            size.viewPx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            applyUserBottomEnd(this, size, target)
        }
    }

    private val typeCandidates: List<Int> = listOf(
        TYPE_STATUS_BAR_SUB_PANEL_HIDDEN,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
    )

    /**
     * Place at the corner that is bottom-right in the *target* (user) pose,
     * expressed in current display coordinates (HyperPlus Δ table).
     */
    private fun applyUserBottomEnd(p: WindowManager.LayoutParams, size: HintSize, target: Int) {
        val m = dp(MARGIN_DP)
        val cur = displayRotation()
        val delta = ((target - cur) % 4 + 4) % 4
        val nearL = m
        val nearT = m
        val nearR = size.screenW - size.viewPx - m
        val nearB = size.screenH - size.viewPx - m
        p.gravity = Gravity.TOP or Gravity.START
        when (delta) {
            0 -> { p.x = nearR; p.y = nearB }
            1 -> { p.x = nearL; p.y = nearB }
            2 -> { p.x = nearL; p.y = nearT }
            else -> { p.x = nearR; p.y = nearT }
        }
        p.x = p.x.coerceIn(0, (size.screenW - size.viewPx).coerceAtLeast(0))
        p.y = p.y.coerceIn(0, (size.screenH - size.viewPx).coerceAtLeast(0))
    }

    private fun displayRotation(): Int = runCatching {
        (appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
            ?.rotation
    }.getOrNull() ?: 0

    private fun hintSize(): HintSize {
        val (dw, dh) = screenSize()
        val visualPx = dp(VISUAL_DP)
        val viewPx = max(dp(TOUCH_DP_MIN), visualPx)
        return HintSize(viewPx = viewPx, visualPx = visualPx, screenW = dw, screenH = dh)
    }

    private fun screenSize(): Pair<Int, Int> {
        val b = runCatching { wm?.currentWindowMetrics?.bounds }.getOrNull()
        if (b != null && b.width() > 0 && b.height() > 0) return b.width() to b.height()
        val dm = appContext.resources.displayMetrics
        return dm.widthPixels to dm.heightPixels
    }

    private fun relayout() {
        val w = wm ?: return
        val v = view ?: return
        val p = v.layoutParams as? WindowManager.LayoutParams ?: return
        val size = hintSize()
        p.width = size.viewPx
        p.height = size.viewPx
        applyUserBottomEnd(p, size, v.targetRotation)
        runCatching { w.updateViewLayout(v, p) }
            .onFailure { Log.w(TAG, "relayout failed", it) }
    }

    private fun dp(v: Int): Int = (v * appContext.resources.displayMetrics.density + 0.5f).toInt()

    private fun isNight(): Boolean = runCatching {
        (appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }.getOrDefault(false)

    private fun onMainSync(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
            return
        }
        val latch = CountDownLatch(1)
        main.post {
            runCatching { block() }.onFailure { Log.w(TAG, "main op failed", it) }
            latch.countDown()
        }
        runCatching { latch.await(500, TimeUnit.MILLISECONDS) }
    }

    private data class HintSize(
        val viewPx: Int,
        val visualPx: Int,
        val screenW: Int,
        val screenH: Int,
    )

    private data class Palette(
        val night: Boolean,
        val base: Int,
        val basePressed: Int,
        val icon: Int,
        val ring: Int,
        val track: Int,
        val glassAlpha: Float,
        val specular: Int,
    ) {
        companion object {
            val LIGHT = Palette(
                false, 0xF2FFFFFF.toInt(), 0xFFE8F0FF.toInt(), 0xFF2B2B2B.toInt(),
                0xFF3482FF.toInt(), 0x33000000, 0.55f, 0x5EFFFFFF,
            )
            val DARK = Palette(
                true, 0xF22C2C2E.toInt(), 0xFF3A4252.toInt(), 0xFFF2F2F7.toInt(),
                0xFF4C9AFF.toInt(), 0x33FFFFFF, 0.62f, 0x47FFFFFF,
            )
            fun of(night: Boolean) = if (night) DARK else LIGHT
        }
    }

    private fun withAlpha(color: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    private inner class HintView(context: Context, target: Int) : View(context) {
        @Volatile var targetRotation: Int = target
        @Volatile private var remain = 1f
        @Volatile private var palette: Palette = Palette.of(isNight())
        private var pressed = false
        private var downX = 0f
        private var downY = 0f
        private var moved = false
        private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop
        private var startedAtMs = 0L
        private var ticker: Runnable? = null

        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val ringRect = RectF()
        private val iconRect = RectF()
        private val iconPath = Path()
        private val arrowPath = Path()
        private var sheenShader: Shader? = null
        private var edgeShader: Shader? = null

        fun setTarget(t: Int) {
            if (t == targetRotation) return
            targetRotation = t
            invalidate()
        }

        fun restartCountdown() {
            startedAtMs = SystemClock.elapsedRealtime()
            remain = 1f
            cancelCountdown()
            val dur = durationMs()
            val r = object : Runnable {
                override fun run() {
                    try {
                        val el = SystemClock.elapsedRealtime() - startedAtMs
                        remain = (1f - el.toFloat() / dur).coerceIn(0f, 1f)
                        invalidate()
                        if (remain <= 0f) {
                            ticker = null
                            hide()
                        } else {
                            postOnAnimation(this)
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "countdown tick failed", t)
                    }
                }
            }
            ticker = r
            postOnAnimation(r)
        }

        fun cancelCountdown() {
            ticker?.let { removeCallbacks(it) }
            ticker = null
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            updateGeometry(w)
        }

        private fun updateGeometry(side: Int) {
            if (side <= 0) return
            val c = side * 0.5f
            val rr = side * RING_R
            ringRect.set(c - rr, c - rr, c + rr, c + rr)
            val btnR = side * BTN_R
            val top = c - btnR
            val spec = palette.specular
            sheenShader = LinearGradient(
                0f, top, 0f, c + btnR * 0.2f,
                spec, spec and 0x00FFFFFF, Shader.TileMode.CLAMP,
            )
            edgeShader = LinearGradient(
                0f, top, 0f, c + btnR,
                spec, withAlpha(spec, 0.25f), Shader.TileMode.CLAMP,
            )
        }

        override fun onConfigurationChanged(newConfig: Configuration?) {
            super.onConfigurationChanged(newConfig)
            val night = newConfig?.let {
                (it.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            } ?: isNight()
            if (night != palette.night) {
                palette = Palette.of(night)
                if (width > 0) updateGeometry(width)
                invalidate()
            }
            post { relayout() }
            postDelayed({ relayout() }, 300L)
        }

        override fun onDraw(canvas: Canvas) {
            val s = width.toFloat()
            if (s <= 0f) return
            val cx = s * 0.5f
            val cy = cx
            val ringW = s * RING_W
            val btnR = s * BTN_R
            trackPaint.strokeWidth = ringW
            ringPaint.strokeWidth = ringW
            iconPaint.strokeWidth = s * ICON_W

            val flat = if (pressed) palette.basePressed else palette.base
            basePaint.color = withAlpha(flat, palette.glassAlpha)
            canvas.drawCircle(cx, cy, btnR, basePaint)
            sheenShader?.let {
                sheenPaint.shader = it
                canvas.drawCircle(cx, cy, btnR, sheenPaint)
            }
            edgeShader?.let {
                edgePaint.shader = it
                edgePaint.strokeWidth = s * EDGE_W
                canvas.drawCircle(cx, cy, btnR - s * EDGE_W * 0.5f, edgePaint)
            }
            trackPaint.color = palette.track
            canvas.drawArc(ringRect, 0f, 360f, false, trackPaint)
            ringPaint.color = palette.ring
            canvas.drawArc(ringRect, -90f, 360f * remain, false, ringPaint)

            canvas.save()
            canvas.rotate(targetRotation * 90f, cx, cy)
            drawRotateIcon(canvas, cx, cy, s * ICON_R)
            canvas.restore()
        }

        private fun drawRotateIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
            val w = iconPaint.strokeWidth
            iconPath.reset()
            iconRect.set(cx - r, cy - r, cx + r, cy + r)
            iconPath.addArc(iconRect, 45f, 270f)
            iconPaint.color = palette.icon
            canvas.drawPath(iconPath, iconPaint)
            val rad = Math.toRadians(315.0)
            val tipX = cx + (r * cos(rad)).toFloat()
            val tipY = cy + (r * sin(rad)).toFloat()
            val tanX = (-sin(rad)).toFloat()
            val tanY = cos(rad).toFloat()
            val norX = -tanY
            val norY = tanX
            val head = r * 0.62f
            val halfSpan = head * 0.62f
            arrowPath.reset()
            arrowPath.moveTo(tipX + tanX * head, tipY + tanY * head)
            arrowPath.lineTo(tipX + norX * halfSpan, tipY + norY * halfSpan)
            arrowPath.lineTo(tipX - norX * halfSpan, tipY - norY * halfSpan)
            arrowPath.close()
            arrowPaint.color = palette.icon
            canvas.drawPath(arrowPath, arrowPaint)
            canvas.drawCircle(tipX, tipY, w * 0.5f, arrowPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            try {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        moved = false
                        pressed = true
                        invalidate()
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dist = sqrt(
                            (event.x - downX) * (event.x - downX) +
                                (event.y - downY) * (event.y - downY),
                        )
                        if (!moved && dist > touchSlop) {
                            moved = true
                            pressed = false
                            invalidate()
                        }
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        pressed = false
                        moved = false
                        invalidate()
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        val wasTap = !moved
                        pressed = false
                        moved = false
                        invalidate()
                        if (!wasTap) return true
                        val t = targetRotation
                        hide()
                        runCatching { onTap(t) }.onFailure { Log.w(TAG, "onTap failed", it) }
                        return true
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "touch failed", t)
            }
            return super.onTouchEvent(event)
        }

        override fun performClick(): Boolean = super.performClick()
    }

    private companion object {
        const val TAG = "MiDuoRotate"
        const val TYPE_STATUS_BAR_SUB_PANEL_HIDDEN = 2017
        const val ENTER_MS = 160L
        const val MARGIN_DP = 14
        const val VISUAL_DP = 56
        const val TOUCH_DP_MIN = 48
        const val RING_R = 0.345f
        const val RING_W = 0.046f
        const val BTN_R = 0.45f
        const val ICON_W = 0.048f
        const val ICON_R = 0.205f
        const val EDGE_W = 0.022f
    }
}
