package com.aritxonly.myhypermodifier

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.AbsSeekBar
import android.widget.ImageView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.hypot

/**
 * Douyin playback extras. The floating dock is not shown.
 *
 * Two exclusive clear modes (二选一):
 * - 三秒自动清屏: after 3 s without touch, temporarily clear chrome; any touch restores.
 *   Not sticky — swiping to the next video also restores via the touch.
 * - 连续清屏: pinch-out enters sticky clear across videos until pinch-in.
 *   After each settled page, ask Douyin for native clear; the module only keeps the sticky flag
 *   and hides top/bottom chrome. Set [LEGACY_PAGE_OVERLAY_HIDE] to restore the old walk.
 *
 * Black-screen rules: a view that holds a player or picture is never hidden, pages of a pager are
 * never hidden, and only visibility is written. While a view is hidden, what Douyin asks for is
 * recorded and put back on reveal.
 */
internal object DouyinPlaybackChrome {
    private const val TAG = "MyHyperModifier"
    private const val VISIBILITY_MASK = 0x0000000C
    private const val IDLE_HIDE_MS = 3_000L
    private const val IDLE_WALK_MS = 350L
    private const val PINCH_WALK_MS = 200L
    /** A layout pass may add page chrome; walking before that frame draws avoids a flash. */
    private const val PINCH_LAYOUT_WALK_MS = 32L
    /** Without a feed video this long (profile, search, panels) the chrome comes back. */
    private const val PINCH_FEED_LOST_MS = 1_000L
    /** Wait for the new page to sit still before injecting native clear. */
    private const val NATIVE_CLEAR_SETTLE_MS = 90L
    private const val NATIVE_CLEAR_COOLDOWN_MS = 700L
    private const val PINCH_NONE = 0
    private const val PINCH_OUT = 1
    private const val PINCH_IN = -1

    /**
     * Rollback switch for continuous clear page overlays.
     * `false` (default): native clear per settled page + module top/bottom only.
     * `true`: previous hide-walk of PenetrateTouch / interact layers (tag rollback-continuous-clear-0.1.25).
     */
    private const val LEGACY_PAGE_OVERLAY_HIDE = false

    /** True while chrome must stay invisible. View.setFlags checks this before the map. */
    @JvmField
    var holdHidden: Boolean = false

    private enum class Mode { NONE, IDLE, PINCH }

    /** Process-wide sticky continuous clear; survives video changes and Activity re-creation. */
    private var pinchKept = false
    private val mainThread: Thread = Looper.getMainLooper().thread
    private var selfWrite = false
    /** Synthetic pinch used to ask Douyin for native clear; ignored by [onTouch]. */
    private var injectingNativeClear = false
    private var nativeClearPage: WeakReference<View>? = null
    private var nativeClearScheduledFor: WeakReference<View>? = null
    private var lastNativeClearAtMs = 0L
    private val nativeClearRunnable = Runnable { runNativeClearInject() }
    private var nativeClearHost: WeakReference<Activity>? = null

    /** [visibility] is what Douyin last asked for while the view was hidden. */
    private class Saved(var visibility: Int)

    private val concealed = WeakHashMap<View, Saved>()
    private val scratch = ArrayList<View>()
    private val chain = HashSet<View>()
    private val pagerTypes = HashMap<Class<*>, Boolean>()
    private var watcher: ViewTreeObserver.OnPreDrawListener? = null
    private var layoutWatcher: ViewTreeObserver.OnGlobalLayoutListener? = null
    private var watched: View? = null
    private var layoutDirty = false
    private var lastWalkAtMs = 0L
    private var feedLostAtMs = 0L
    private var reportedMiss = false
    private var reportedNoFeed = false
    private val sessions = CopyOnWriteArrayList<Session>()
    /** Views that are the current picture or player. Their ancestor chains stay visible. */
    private var protectedMedia: List<View> = emptyList()

    init {
        ModuleSettings.onChanged {
            sessions.forEach { it.postSync() }
        }
    }

    /**
     * Douyin writes VISIBLE again after our pass, which is the flicker. Keep a hidden view
     * INVISIBLE and record the request so revealing restores Douyin's latest choice.
     */
    @JvmStatic
    fun pinnedFlags(view: View, flags: Int, mask: Int): Int {
        if (!holdHidden || selfWrite) return flags
        if (mask and VISIBILITY_MASK != VISIBILITY_MASK) return flags
        // Async inflation sets visibility off the main thread; the map is main-thread only.
        if (Thread.currentThread() !== mainThread) return flags
        val saved = concealed[view] ?: return flags
        val requested = flags and VISIBILITY_MASK
        saved.visibility = requested
        if (requested == View.GONE) return flags
        return (flags and VISIBILITY_MASK.inv()) or View.INVISIBLE
    }

    fun applyStatusBar(activity: Activity, hide: Boolean) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (hide) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    fun attach(activity: Activity) {
        val session = session(activity)
        session.foreground = true
        session.lastTouchAtMs = SystemClock.uptimeMillis()
        session.statusApplied = null
        // Temporary idle clear does not survive re-attach; sticky continuous clear does.
        if (session.applied == Mode.IDLE) applyMode(activity, session, Mode.NONE)
        session.start()
    }

    fun pause(activity: Activity) {
        val session = sessionOf(activity) ?: return
        session.foreground = false
        activity.window?.decorView?.removeCallbacks(session)
        if (session.applied == Mode.IDLE) applyMode(activity, session, Mode.NONE)
    }

    fun dispose(activity: Activity) {
        val session = sessionOf(activity)
        pause(activity)
        if (session != null && session.applied != Mode.NONE) applyMode(activity, session, Mode.NONE)
        sessions.removeAll { it.activity.get() === activity || it.activity.get() == null }
    }

    fun onTouch(activity: Activity, event: MotionEvent) {
        if (injectingNativeClear) return
        val session = sessionOf(activity) ?: return
        session.lastTouchAtMs = SystemClock.uptimeMillis()
        when (session.trackPinch(event, activity.resources.displayMetrics.density)) {
            PINCH_OUT -> if (!pinchKept && pinchGestureArmed()) keepPinchClear(activity, session)
            PINCH_IN -> if (pinchKept) {
                pinchKept = false
                clearNativeClearSchedule()
                nativeClearPage = null
                Log.i(TAG, "Douyin continuous clear released")
                session.start()
            }
        }
        // Temporary 3 s clear: any touch restores. Continuous clear ignores ordinary touches.
        if (session.applied == Mode.IDLE) applyMode(activity, session, Mode.NONE)
    }

    private fun keepPinchClear(activity: Activity, session: Session) {
        // Always arm on a recognized pinch-out. Feed walk may miss a frame right as Douyin
        // swaps pages for its own clear; waiting for media here used to drop the gesture.
        pinchKept = true
        // User pinch already entered native clear on this page; only re-ask after a page change.
        markUserClearedPage(activity)
        Log.i(TAG, "Douyin continuous clear kept across videos")
        if (session.applied == Mode.IDLE) applyMode(activity, session, Mode.NONE)
        session.start()
    }

    private fun markUserClearedPage(activity: Activity) {
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val screenW = decor.width
        val screenH = decor.height
        if (screenW <= 0 || screenH <= 0) return
        val media = feedMedia(decor, screenW, screenH, playersOnly = false)
        val pager = feedOf(media, screenW, screenH) ?: return
        val page = settledPage(media.firstOrNull(), pager, screenW, screenH) ?: return
        clearNativeClearSchedule()
        nativeClearPage = WeakReference(page)
        lastNativeClearAtMs = SystemClock.uptimeMillis()
    }

    /** Floating-dock callback; the dock is not attached in this build. */
    fun onDockIdleHidden(activity: Activity, hidden: Boolean) {
        val session = sessionOf(activity) ?: return
        if (pinchKept || session.applied == Mode.PINCH) return
        applyMode(activity, session, if (hidden && idleClearArmed()) Mode.IDLE else Mode.NONE)
    }

    private fun idleClearArmed(): Boolean =
        ModuleSettings.moduleHooksEnabled && ModuleSettings.douyinIdleAutoHideEnabled

    private fun pinchGestureArmed(): Boolean =
        ModuleSettings.moduleHooksEnabled && ModuleSettings.douyinPinchClearEnabled

    private fun applyMode(activity: Activity, session: Session, mode: Mode) {
        if (session.applied != mode) {
            if (session.applied != Mode.NONE) revealNonVideo()
            session.applied = mode
            lastWalkAtMs = 0L
        }
        when (mode) {
            Mode.NONE -> Unit
            Mode.IDLE -> concealIdle(activity, session)
            Mode.PINCH -> concealFeed(activity, session, PINCH_WALK_MS)
        }
    }

    private fun sessionOf(activity: Activity): Session? =
        sessions.firstOrNull { it.activity.get() === activity }

    private fun session(activity: Activity): Session =
        sessionOf(activity) ?: Session(activity).also { sessions.add(it) }

    private class Session(activity: Activity) : Runnable {
        val activity = WeakReference(activity)
        var foreground = true
        var lastTouchAtMs = SystemClock.uptimeMillis()
        var applied = Mode.NONE
        var statusApplied: Boolean? = null
        private var pinchTracking = false
        private var pinchReported = PINCH_NONE
        private var pinchStartSpan = 0f
        private var pinchLastSpan = 0f

        fun start() {
            val host = activity.get() ?: return
            val decor = host.window?.decorView ?: return
            decor.removeCallbacks(this)
            decor.post(this)
        }

        fun postSync() {
            val decor = activity.get()?.window?.decorView ?: return
            decor.post {
                statusApplied = null
                if (foreground) start()
            }
        }

        /**
         * Two-finger gestures. Reports as soon as the span crosses the threshold on MOVE, so a
         * later CANCEL from Douyin's native clear cannot erase the pinch-out.
         */
        fun trackPinch(event: MotionEvent, density: Float): Int {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP -> {
                    pinchTracking = false
                    pinchReported = PINCH_NONE
                }
                MotionEvent.ACTION_CANCEL -> {
                    val result = finishPinch(density)
                    pinchTracking = false
                    pinchReported = PINCH_NONE
                    return result
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    pinchTracking = event.pointerCount == 2
                    pinchReported = PINCH_NONE
                    if (pinchTracking) {
                        pinchStartSpan = span(event)
                        pinchLastSpan = pinchStartSpan
                    }
                }
                MotionEvent.ACTION_MOVE -> if (pinchTracking && event.pointerCount >= 2) {
                    pinchLastSpan = span(event)
                    if (pinchReported == PINCH_NONE) {
                        val direction = classifyPinch(pinchStartSpan, pinchLastSpan, density)
                        if (direction != PINCH_NONE) {
                            pinchReported = direction
                            return direction
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> if (pinchTracking) {
                    if (event.pointerCount >= 2) pinchLastSpan = span(event)
                    val result = finishPinch(density)
                    pinchTracking = event.pointerCount > 2
                    if (!pinchTracking) pinchReported = PINCH_NONE
                    return result
                }
            }
            return PINCH_NONE
        }

        private fun finishPinch(density: Float): Int {
            if (!pinchTracking) return PINCH_NONE
            if (pinchReported != PINCH_NONE) return PINCH_NONE
            return classifyPinch(pinchStartSpan, pinchLastSpan, density)
        }

        override fun run() {
            val host = activity.get() ?: return
            if (!foreground || host.isDestroyed || host.isFinishing) return
            val hideStatus = ModuleSettings.moduleHooksEnabled && ModuleSettings.douyinHideStatusBar
            if (statusApplied != hideStatus) {
                statusApplied = hideStatus
                applyStatusBar(host, hideStatus)
            }
            if (pinchKept && !pinchGestureArmed()) {
                pinchKept = false
                clearNativeClearSchedule()
                nativeClearPage = null
            }
            val idle = !pinchKept &&
                idleClearArmed() &&
                SystemClock.uptimeMillis() - lastTouchAtMs >= IDLE_HIDE_MS
            val mode = when {
                pinchKept -> Mode.PINCH
                idle -> Mode.IDLE
                else -> Mode.NONE
            }
            if (mode != Mode.PINCH) {
                clearNativeClearSchedule()
                if (mode == Mode.NONE) nativeClearPage = null
            }
            applyMode(host, this, mode)
            host.window?.decorView?.postOnAnimation(this)
        }
    }

    private fun span(event: MotionEvent): Float =
        hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))

    private fun classifyPinch(start: Float, end: Float, density: Float): Int {
        if (start < 12f * density) return PINCH_NONE
        val travel = 24f * density
        return when {
            end >= start * 1.12f && end - start >= travel -> PINCH_OUT
            end <= start * 0.90f && start - end >= travel -> PINCH_IN
            else -> PINCH_NONE
        }
    }

    /** Temporary 3 s clear: keep on-screen media, hide the rest; any touch restores. */
    private fun concealIdle(activity: Activity, session: Session) {
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastWalkAtMs < IDLE_WALK_MS) return
        lastWalkAtMs = now
        val screenW = decor.width
        val screenH = decor.height
        if (screenW <= 0 || screenH <= 0) return
        val media = onScreenMedia(decor, screenW, screenH)
        if (media.isEmpty()) {
            releaseUnsafeConcealed()
            return
        }
        protectedMedia = media
        releaseUnsafeConcealed()
        releaseDecorChrome(decor)
        for (item in media) concealAround(item, decor) { protectsMedia(it) }
        collapseDanmaku(decor)
        reassert()
        ensureWatcher(decor, session)
    }

    /**
     * Sticky continuous clear across videos.
     *
     * Default: after the settled page changes, inject a pinch-out so Douyin enters **native**
     * clear on that page; this method only keeps top tabs / bottom bar hidden.
     * [LEGACY_PAGE_OVERLAY_HIDE] restores the older per-page interaction-layer walk.
     */
    private fun concealFeed(activity: Activity, session: Session, minIntervalMs: Long) {
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastWalkAtMs < minIntervalMs) return
        lastWalkAtMs = now
        layoutDirty = false
        val screenW = decor.width
        val screenH = decor.height
        if (screenW <= 0 || screenH <= 0) return
        val media = feedMedia(decor, screenW, screenH, playersOnly = false)
        // Every picture or player on screen stays visible, inside the feed or not.
        protectedMedia = media
        releaseUnsafeConcealed()
        val pager = feedOf(media, screenW, screenH)
        if (pager == null) {
            // Stay armed: the next feed video on screen is cleared again.
            if (feedLostAtMs == 0L) {
                feedLostAtMs = now
            } else if (now - feedLostAtMs >= PINCH_FEED_LOST_MS && concealed.isNotEmpty()) {
                revealNonVideo()
            }
            clearNativeClearSchedule()
            return
        }
        feedLostAtMs = 0L
        releaseDecorChrome(decor)
        // Undo any prior blanket hide that swallowed seek / pause / speed on a new page.
        releaseNativeClearChrome()
        if (LEGACY_PAGE_OVERLAY_HIDE) {
            for (index in 0 until pager.childCount) {
                concealPageOverlay(pager.getChildAt(index))
            }
        } else {
            // Leave page-local chrome to Douyin native clear; only keep rails hidden.
            releaseFeedInteractionLayers()
            val page = settledPage(media.firstOrNull(), pager, screenW, screenH)
            if (page != null) scheduleNativeClear(activity, page, session)
        }
        // Native clear also drops 热点/推荐 and 首页/朋友. Keep them hidden across swipes.
        concealAround(pager, decor) { child ->
            protectsMedia(child) || holdsMedia(child, screenW, screenH) || keepsPinchChrome(child)
        }
        collapseDanmaku(decor)
        reassert()
        ensureWatcher(decor, session)
    }

    /** Page that owns the centred media and is close enough to count as settled. */
    private fun settledPage(
        media: View?,
        pager: ViewGroup,
        screenW: Int,
        screenH: Int,
    ): View? {
        if (media == null) return null
        val page = pageUnder(media, pager) ?: return null
        val loc = IntArray(2)
        media.getLocationOnScreen(loc)
        val cx = loc[0] + media.width / 2f
        val cy = loc[1] + media.height / 2f
        val dx = kotlin.math.abs(cx - screenW / 2f)
        val dy = kotlin.math.abs(cy - screenH / 2f)
        // Still flinging / half-swiped: wait.
        if (dx > screenW * 0.18f || dy > screenH * 0.18f) return null
        return page
    }

    private fun pageUnder(media: View, pager: ViewGroup): View? {
        var node: View? = media
        var child: View? = null
        while (node != null) {
            val parent = node.parent as? ViewGroup ?: return null
            if (parent === pager) return node
            child = node
            node = parent
        }
        return child
    }

    private fun scheduleNativeClear(activity: Activity, page: View, session: Session) {
        val already = nativeClearPage?.get()
        if (already === page) return
        val pending = nativeClearScheduledFor?.get()
        if (pending === page) return
        // Recent real touch: let the fling finish; session loop will retry next frames.
        if (SystemClock.uptimeMillis() - session.lastTouchAtMs < NATIVE_CLEAR_SETTLE_MS) return
        if (SystemClock.uptimeMillis() - lastNativeClearAtMs < NATIVE_CLEAR_COOLDOWN_MS) return
        clearNativeClearSchedule()
        nativeClearScheduledFor = WeakReference(page)
        nativeClearHost = WeakReference(activity)
        page.postDelayed(nativeClearRunnable, NATIVE_CLEAR_SETTLE_MS)
    }

    private fun clearNativeClearSchedule() {
        val page = nativeClearScheduledFor?.get()
        nativeClearScheduledFor = null
        page?.removeCallbacks(nativeClearRunnable)
    }

    private fun runNativeClearInject() {
        val page = nativeClearScheduledFor?.get()
        nativeClearScheduledFor = null
        if (!pinchKept || page == null || !page.isAttachedToWindow) return
        if (nativeClearPage?.get() === page) return
        val host = nativeClearHost?.get() ?: return
        val session = sessionOf(host)
        if (session != null && SystemClock.uptimeMillis() - session.lastTouchAtMs < 40L) {
            // Finger still down / just lifted mid-swipe — retry shortly.
            nativeClearScheduledFor = WeakReference(page)
            page.postDelayed(nativeClearRunnable, NATIVE_CLEAR_SETTLE_MS)
            return
        }
        if (injectPinchOut(page)) {
            nativeClearPage = WeakReference(page)
            lastNativeClearAtMs = SystemClock.uptimeMillis()
            Log.i(TAG, "Douyin native clear requested for settled page")
        }
    }

    /**
     * Synthetic two-finger expand on the settled page so Douyin runs its own clear.
     * Events are marked via [injectingNativeClear] so [onTouch] does not toggle sticky state.
     */
    private fun injectPinchOut(target: View): Boolean {
        val w = target.width
        val h = target.height
        if (w <= 0 || h <= 0) return false
        val density = target.resources.displayMetrics.density
        val cx = w / 2f
        val cy = h / 2f
        val start = 56f * density
        val end = 140f * density
        val downTime = SystemClock.uptimeMillis()
        injectingNativeClear = true
        try {
            dispatchPointers(target, downTime, downTime, MotionEvent.ACTION_DOWN, cx, cy - start / 2f)
            dispatchPointers(
                target,
                downTime,
                downTime + 8,
                MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                cx,
                cy - start / 2f,
                cx,
                cy + start / 2f,
            )
            var t = downTime + 16
            for (step in 1..4) {
                val span = start + (end - start) * (step / 4f)
                dispatchPointers(
                    target,
                    downTime,
                    t,
                    MotionEvent.ACTION_MOVE,
                    cx,
                    cy - span / 2f,
                    cx,
                    cy + span / 2f,
                )
                t += 12
            }
            dispatchPointers(
                target,
                downTime,
                t,
                MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                cx,
                cy - end / 2f,
                cx,
                cy + end / 2f,
            )
            dispatchPointers(target, downTime, t + 8, MotionEvent.ACTION_UP, cx, cy - end / 2f)
            return true
        } catch (error: Throwable) {
            Log.w(TAG, "Douyin native clear inject failed", error)
            return false
        } finally {
            injectingNativeClear = false
        }
    }

    private fun dispatchPointers(
        target: View,
        downTime: Long,
        eventTime: Long,
        action: Int,
        x0: Float,
        y0: Float,
        x1: Float = x0,
        y1: Float = y0,
    ) {
        val props = arrayOf(
            MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER },
            MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER },
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply { x = x0; y = y0; pressure = 1f; size = 1f },
            MotionEvent.PointerCoords().apply { x = x1; y = y1; pressure = 1f; size = 1f },
        )
        val pointerCount = if (
            action == MotionEvent.ACTION_DOWN ||
            action == MotionEvent.ACTION_UP ||
            (action and MotionEvent.ACTION_MASK) == MotionEvent.ACTION_UP
        ) 1 else 2
        val event = MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            pointerCount,
            props,
            coords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            0,
            0,
        )
        try {
            target.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    /** Put back interaction layers previously hidden by the legacy walk. */
    private fun releaseFeedInteractionLayers() {
        if (concealed.isEmpty()) return
        snapshotConcealed()
        for (view in scratch) {
            if (isFeedInteractionLayer(view) && !keepsPinchChrome(view)) release(view)
        }
        scratch.clear()
    }

    /** Put back Douyin clear chrome we may have hidden while a recycled page was still inflating. */
    private fun releaseNativeClearChrome() {
        if (concealed.isEmpty()) return
        snapshotConcealed()
        for (view in scratch) {
            if (keepsPinchChrome(view)) release(view)
        }
        scratch.clear()
    }

    private fun holdsMedia(view: View, screenW: Int, screenH: Int): Boolean {
        if (isFeedMedia(view, screenW, screenH)) return true
        if (view !is ViewGroup) return false
        for (index in 0 until view.childCount) {
            if (holdsMedia(view.getChildAt(index), screenW, screenH)) return true
        }
        return false
    }

    /**
     * Hide only known feed interaction overlays (like / comment / caption). Never blanket-hide
     * the page tree: that is what ate native clear controls on the next video after a swipe.
     */
    private fun concealPageOverlay(page: View) {
        if (page !is ViewGroup || page.visibility == View.GONE) return
        for (controls in findControlsLayers(page)) {
            if (protectsMedia(controls) || keepsPinchChrome(controls)) continue
            conceal(controls)
        }
    }

    /** Hide the siblings of [start] and of each ancestor below DecorView. */
    private inline fun concealAround(start: View, decor: ViewGroup, keep: (View) -> Boolean) {
        var node = start
        while (true) {
            val parent = node.parent as? ViewGroup ?: return
            if (parent === decor) return
            if (!isPager(parent)) {
                for (index in 0 until parent.childCount) {
                    val child = parent.getChildAt(index)
                    if (child === node || child.visibility == View.GONE) continue
                    if (keep(child)) release(child) else conceal(child)
                }
            }
            node = parent
        }
    }

    /**
     * Feed interaction roots only. PenetrateTouchRelativeLayout is the 40.7.0 like/caption layer;
     * skip anything that hosts seek / pause so native clear chrome stays.
     */
    private fun findControlsLayers(page: ViewGroup): List<View> {
        val found = ArrayList<View>(4)
        val stack = ArrayDeque<View>()
        stack.add(page)
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 256) {
            val view = stack.removeLast()
            if (view !== page && isFeedInteractionLayer(view) && !keepsPinchChrome(view)) {
                found.add(view)
                continue
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) stack.add(view.getChildAt(index))
            }
        }
        return found
    }

    private fun isFeedInteractionLayer(view: View): Boolean {
        val name = view.javaClass.simpleName
        return name == "PenetrateTouchRelativeLayout" ||
            name.contains("Interact", ignoreCase = true) ||
            name.contains("Digg", ignoreCase = true) ||
            name.contains("Share", ignoreCase = true) ||
            name.contains("Comment", ignoreCase = true) ||
            name.contains("Caption", ignoreCase = true) ||
            name.contains("DescLayout", ignoreCase = true)
    }

    /**
     * Chrome Douyin's own clear still shows: seek / pause / speed / close and any ancestor that
     * only exists to host them. Hiding these made continuous clear look emptier than native.
     */
    private fun keepsPinchChrome(view: View): Boolean {
        if (isNativeClearControl(view)) return true
        if (view !is ViewGroup) return false
        for (index in 0 until view.childCount) {
            if (keepsPinchChrome(view.getChildAt(index))) return true
        }
        return false
    }

    private fun isNativeClearControl(view: View): Boolean {
        if (view is AbsSeekBar) return true
        val name = view.javaClass.simpleName
        return name.contains("SeekBar", ignoreCase = true) ||
            name.contains("Progress", ignoreCase = true) ||
            name.contains("Play", ignoreCase = true) ||
            name.contains("Pause", ignoreCase = true) ||
            name.contains("Speed", ignoreCase = true) ||
            name.contains("Playback", ignoreCase = true) ||
            name == "LineProgressBar" ||
            name == "DProSeekBar" ||
            name == "CustomizedUISeekBar"
    }

    /** On-screen players, and pictures unless [playersOnly], nearest to the centre first. */
    private fun feedMedia(
        decor: ViewGroup,
        screenW: Int,
        screenH: Int,
        playersOnly: Boolean,
    ): List<View> {
        val players = ArrayList<View>(4)
        val pictures = ArrayList<View>(4)
        collectMedia(decor, screenW, screenH, players, pictures, feed = true)
        // Media in a branch an earlier pass hid still counts, or it could never come back.
        val media = ArrayList(onScreen(decor, players, throughConceal = true))
        if (!playersOnly) media.addAll(onScreen(decor, pictures, throughConceal = true))
        sortByCenterDistance(decor, media)
        return media
    }

    private fun feedOf(media: List<View>, screenW: Int, screenH: Int): ViewGroup? {
        for (item in media) {
            feedPagerOf(item, screenW, screenH)?.let { return it }
        }
        return null
    }

    /**
     * Douyin's feed pages are *ViewHolder* roots, so that pager wins over an inner container
     * whose name also says Pager. Otherwise the nearest pager whose page holds a player.
     */
    private fun feedPagerOf(media: View, screenW: Int, screenH: Int): ViewGroup? {
        var fallback: ViewGroup? = null
        var page: View = media
        var parent = media.parent
        while (parent is ViewGroup) {
            if (isPager(parent)) {
                if (page.javaClass.name.contains("ViewHolder")) return parent
                if (fallback == null && holdsPlayer(page, screenW, screenH)) fallback = parent
            }
            page = parent
            parent = parent.parent
        }
        return fallback
    }

    /** ViewPager- or RecyclerView-like: children are pages or items, never chrome to hide. */
    private fun isPager(view: View): Boolean = pagerTypes.getOrPut(view.javaClass) {
        var type: Class<*>? = view.javaClass
        var pager = false
        while (type != null && type != View::class.java) {
            val name = type.name
            if (name.contains("Pager") || name.contains("RecyclerView")) {
                pager = true
                break
            }
            type = type.superclass
        }
        pager
    }

    private fun holdsPlayer(view: View, screenW: Int, screenH: Int): Boolean {
        if (view is TextureView || view is SurfaceView) return isFeedPlayer(view, screenW, screenH)
        if (view !is ViewGroup) return false
        for (index in 0 until view.childCount) {
            if (holdsPlayer(view.getChildAt(index), screenW, screenH)) return true
        }
        return false
    }

    private fun isFeedMedia(view: View, screenW: Int, screenH: Int): Boolean = when (view) {
        is TextureView, is SurfaceView -> isFeedPlayer(view, screenW, screenH)
        is ImageView -> isFeedPicture(view, screenW, screenH)
        else -> false
    }

    /** Tall like a portrait video or wide like a landscape one. */
    private fun isFeedPlayer(view: View, screenW: Int, screenH: Int): Boolean =
        (view.width > screenW * 0.30f && view.height > screenH * 0.40f) ||
            (view.width > screenW * 0.60f && view.height > screenH * 0.15f)

    /** A gradient or flat-colour image is a readability mask, not a picture. */
    private fun isFeedPicture(view: ImageView, screenW: Int, screenH: Int): Boolean {
        val large = (view.width > screenW * 0.40f && view.height > screenH * 0.28f) ||
            (view.width > screenW * 0.25f && view.height > screenH * 0.60f)
        if (!large) return false
        val picture = view.drawable ?: return false
        return picture !is GradientDrawable && picture !is ColorDrawable
    }

    /** Put back anything that would black out the protected picture or player. */
    private fun releaseUnsafeConcealed() {
        if (concealed.isEmpty() || protectedMedia.isEmpty()) return
        fillProtectedChain()
        snapshotConcealed()
        for (view in scratch) {
            if (view in chain) release(view)
        }
        scratch.clear()
        chain.clear()
    }

    /** Every protected picture or player and its ancestors, for per-frame lookups. */
    private fun fillProtectedChain() {
        chain.clear()
        for (item in protectedMedia) {
            var current: View? = item
            while (current != null && chain.add(current)) current = current.parent as? View
        }
    }

    /** Status / nav chrome sits under DecorView; put it back if an older build hid it. */
    private fun releaseDecorChrome(decor: ViewGroup) {
        if (concealed.isEmpty()) return
        snapshotConcealed()
        for (view in scratch) {
            if (view.parent === decor) release(view)
        }
        scratch.clear()
    }

    private fun snapshotConcealed() {
        scratch.clear()
        scratch.addAll(concealed.keys)
    }

    private fun conceal(view: View) {
        if (protectsMedia(view)) return
        if (!concealed.containsKey(view)) {
            if (view.visibility == View.GONE) return
            concealed[view] = Saved(view.visibility)
        }
        holdHidden = true
        if (view.visibility == View.VISIBLE) writeVisibility(view, View.INVISIBLE)
    }

    private fun release(view: View) {
        val saved = concealed.remove(view) ?: return
        if (view.visibility != saved.visibility) writeVisibility(view, saved.visibility)
        if (concealed.isEmpty()) holdHidden = false
    }

    private fun writeVisibility(view: View, visibility: Int) {
        selfWrite = true
        try {
            view.visibility = visibility
        } finally {
            selfWrite = false
        }
    }

    private fun reassert() {
        if (concealed.isEmpty()) return
        fillProtectedChain()
        snapshotConcealed()
        for (view in scratch) {
            if (view in chain) {
                release(view)
                continue
            }
            if (view.isAttachedToWindow && view.visibility == View.VISIBLE) {
                writeVisibility(view, View.INVISIBLE)
            }
        }
        scratch.clear()
        chain.clear()
    }

    /** Detached (recycled) views are restored too, or they come back hidden later. */
    private fun revealNonVideo() {
        clearWatcher()
        clearNativeClearSchedule()
        lastWalkAtMs = 0L
        feedLostAtMs = 0L
        protectedMedia = emptyList()
        if (concealed.isEmpty()) {
            holdHidden = false
            return
        }
        val views = ArrayList<View>(concealed.size)
        val visibilities = ArrayList<Int>(concealed.size)
        for ((view, saved) in concealed) {
            views.add(view)
            visibilities.add(saved.visibility)
        }
        concealed.clear()
        holdHidden = false
        for (index in views.indices) {
            val view = views[index]
            if (view.visibility != visibilities[index]) writeVisibility(view, visibilities[index])
        }
    }

    private fun ensureWatcher(decor: View, session: Session) {
        if (watched === decor && watcher != null) return
        clearWatcher()
        val draw = ViewTreeObserver.OnPreDrawListener {
            val host = session.activity.get()
            if (host != null && layoutDirty && session.applied == Mode.PINCH) {
                concealFeed(host, session, PINCH_LAYOUT_WALK_MS)
            }
            reassert()
            true
        }
        val layout = ViewTreeObserver.OnGlobalLayoutListener { layoutDirty = true }
        decor.viewTreeObserver.addOnPreDrawListener(draw)
        decor.viewTreeObserver.addOnGlobalLayoutListener(layout)
        watcher = draw
        layoutWatcher = layout
        watched = decor
    }

    private fun clearWatcher() {
        val view = watched
        val draw = watcher
        val layout = layoutWatcher
        watcher = null
        layoutWatcher = null
        watched = null
        if (view == null) return
        val observer = view.viewTreeObserver
        if (!observer.isAlive) return
        if (draw != null) observer.removeOnPreDrawListener(draw)
        if (layout != null) observer.removeOnGlobalLayoutListener(layout)
    }

    /**
     * Video and animated photos use a surface. A still photo is a large ImageView and often
     * has no surface; keeping only the surface then hides the picture and leaves black.
     */
    private fun onScreenMedia(decor: View, screenW: Int, screenH: Int): List<View> {
        val surfaces = ArrayList<View>(4)
        val images = ArrayList<View>(4)
        collectMedia(decor, screenW, screenH, surfaces, images, feed = false)
        val shownSurfaces = onScreen(decor, surfaces, throughConceal = true)
        val shownImages = onScreen(decor, images, throughConceal = false)
        if (shownImages.isEmpty()) return closest(decor, shownSurfaces)?.let { listOf(it) }.orEmpty()
        if (shownSurfaces.isEmpty()) return closest(decor, shownImages)?.let { listOf(it) }.orEmpty()
        val photoOnTop = shownImages.any { image ->
            shownSurfaces.all { surface -> isDrawnAbove(image, surface) }
        }
        val chosen = if (photoOnTop) shownImages else shownSurfaces
        return closest(decor, chosen)?.let { listOf(it) }.orEmpty()
    }

    private fun onScreen(decor: View, views: List<View>, throughConceal: Boolean): List<View> {
        if (views.isEmpty()) return emptyList()
        val origin = IntArray(2)
        decor.getLocationOnScreen(origin)
        val left = origin[0]
        val top = origin[1]
        val right = left + decor.width
        val bottom = top + decor.height
        val location = IntArray(2)
        return views.filter { view ->
            val shown = if (throughConceal) shownThroughConceal(view) else view.isShown
            if (!shown || view.alpha <= 0.4f) return@filter false
            view.getLocationOnScreen(location)
            val cx = location[0] + view.width / 2
            val cy = location[1] + view.height / 2
            cx in left..right && cy in top..bottom
        }
    }

    /** View.isShown, except that our own INVISIBLE over a VISIBLE request does not count. */
    private fun shownThroughConceal(view: View): Boolean {
        var current: View = view
        while (true) {
            if (current.visibility != View.VISIBLE) {
                val saved = concealed[current] ?: return false
                if (current.visibility != View.INVISIBLE || saved.visibility != View.VISIBLE) return false
            }
            val parent = current.parent
            if (parent !is View) return parent != null
            current = parent
        }
    }

    private fun closest(decor: View, views: List<View>): View? {
        if (views.isEmpty()) return null
        val origin = IntArray(2)
        decor.getLocationOnScreen(origin)
        val midX = origin[0] + decor.width / 2
        val midY = origin[1] + decor.height / 2
        val location = IntArray(2)
        return views.minByOrNull { view ->
            view.getLocationOnScreen(location)
            val dx = location[0] + view.width / 2 - midX
            val dy = location[1] + view.height / 2 - midY
            dx * dx + dy * dy
        }
    }

    private fun sortByCenterDistance(decor: View, views: MutableList<View>) {
        if (views.size < 2) return
        val origin = IntArray(2)
        decor.getLocationOnScreen(origin)
        val midX = origin[0] + decor.width / 2
        val midY = origin[1] + decor.height / 2
        val location = IntArray(2)
        val distance = HashMap<View, Long>(views.size * 2)
        for (view in views) {
            view.getLocationOnScreen(location)
            val dx = (location[0] + view.width / 2 - midX).toLong()
            val dy = (location[1] + view.height / 2 - midY).toLong()
            distance[view] = dx * dx + dy * dy
        }
        views.sortBy { distance[it] ?: Long.MAX_VALUE }
    }

    private fun collectMedia(
        view: View,
        screenW: Int,
        screenH: Int,
        surfaces: MutableList<View>,
        images: MutableList<View>,
        feed: Boolean,
    ) {
        if (!view.isAttachedToWindow) return
        when (view) {
            is TextureView, is SurfaceView -> {
                val large = if (feed) isFeedPlayer(view, screenW, screenH)
                else view.width > screenW * 0.30f && view.height > screenH * 0.40f
                if (large) surfaces.add(view)
                return
            }
            is ImageView -> {
                val large = if (feed) isFeedPicture(view, screenW, screenH)
                else view.width > screenW * 0.40f && view.height > screenH * 0.28f
                if (large) images.add(view)
                return
            }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                collectMedia(view.getChildAt(index), screenW, screenH, surfaces, images, feed)
            }
        }
    }

    /** True when [above] is painted after [below] under their nearest common parent. */
    private fun isDrawnAbove(above: View, below: View): Boolean {
        val aboveChain = ArrayList<View>(8)
        val belowChain = ArrayList<View>(8)
        var current: View? = above
        while (current != null) {
            aboveChain.add(current)
            current = current.parent as? View
        }
        current = below
        while (current != null) {
            belowChain.add(current)
            current = current.parent as? View
        }
        var shared: View? = null
        var aboveChild: View? = null
        var belowChild: View? = null
        for (candidate in aboveChain) {
            val index = belowChain.indexOf(candidate)
            if (index < 0) continue
            shared = candidate
            val aboveIndex = aboveChain.indexOf(candidate)
            aboveChild = if (aboveIndex > 0) aboveChain[aboveIndex - 1] else null
            belowChild = if (index > 0) belowChain[index - 1] else null
            break
        }
        val parent = shared as? ViewGroup ?: return false
        if (aboveChild == null || belowChild == null) return aboveChild != null
        val aboveElevation = aboveChild.elevation
        val belowElevation = belowChild.elevation
        if (aboveElevation != belowElevation) return aboveElevation > belowElevation
        return parent.indexOfChild(aboveChild) > parent.indexOfChild(belowChild)
    }

    /** Ancestor-or-self of a protected picture or player. */
    private fun protectsMedia(view: View): Boolean {
        val media = protectedMedia
        for (index in media.indices) {
            var current: View? = media[index]
            while (current != null) {
                if (current === view) return true
                current = current.parent as? View
            }
        }
        return false
    }

    private fun collapseDanmaku(decor: ViewGroup) {
        if (!ModuleSettings.douyinCollapseDanmakuEnabled) return
        val found = ArrayList<View>(8)
        walkDanmaku(decor, 0, found)
        if (found.isEmpty()) {
            if (!reportedMiss) {
                reportedMiss = true
                Log.w(TAG, "Douyin danmaku view not found; class name has no Danmaku/Barrage")
            }
            return
        }
        for (view in found) {
            if (view.parent !== decor) conceal(view)
        }
    }

    private fun walkDanmaku(view: View, depth: Int, out: MutableList<View>) {
        if (depth > 16 || out.size >= 24) return
        val name = view.javaClass.name
        if (name.contains("Danmaku", ignoreCase = true) ||
            name.contains("danmu", ignoreCase = true) ||
            name.contains("Barrage", ignoreCase = true)
        ) {
            out.add(view)
            return
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                walkDanmaku(view.getChildAt(index), depth + 1, out)
            }
        }
    }
}
