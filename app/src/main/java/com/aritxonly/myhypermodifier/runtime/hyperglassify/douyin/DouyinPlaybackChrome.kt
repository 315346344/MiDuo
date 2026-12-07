package com.aritxonly.myhypermodifier

import android.app.Activity
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.hypot

/**
 * Douyin playback extras. The floating dock is not shown.
 * Chrome clear keeps the on-screen video and conceals feed chrome around it.
 * Triggered by idle timer or pinch-out (mutually exclusive). Touch restores chrome.
 * Status-bar hiding stays on its own switch.
 *
 * Black-screen rule: never conceal a view that still contains the playing surface,
 * and never climb the ancestor chain past the feed page root.
 */
internal object DouyinPlaybackChrome {
    private const val VISIBILITY_MASK = 0x0000000C
    private const val PAGE_ROOT = "VideoViewHolderRootView"
    private const val MONITOR = "MonitorScrollFrameLayout"
    private const val CONTROLS = "PenetrateTouchRelativeLayout"
    private const val BOTTOM_BAR = "MainBottomTabContainer"

    /** True while idle chrome must stay invisible. View.setFlags checks this before the map. */
    @JvmField
    var holdHidden: Boolean = false

    private var restoring = false
    private class Saved(val visibility: Int, val alpha: Float)

    private val concealed = WeakHashMap<View, Saved>()
    private val hiddenDanmaku = WeakHashMap<View, Int>()
    private var watcher: ViewTreeObserver.OnPreDrawListener? = null
    private var watched: View? = null
    private var lastWalkAtMs = 0L
    private var reportedMiss = false
    private val sessions = java.util.concurrent.CopyOnWriteArrayList<Session>()

    init {
        ModuleSettings.onChanged {
            sessions.forEach { it.postSync() }
        }
    }

    /**
     * Douyin writes VISIBLE again after our pre-draw pass, which is the flicker.
     * Pin the visibility bits when the call is changing visibility of a concealed view.
     */
    @JvmStatic
    fun pinnedFlags(view: View, flags: Int, mask: Int): Int {
        if (!holdHidden || restoring) return flags
        if (mask and VISIBILITY_MASK != VISIBILITY_MASK) return flags
        if (!isConcealed(view)) return flags
        return (flags and VISIBILITY_MASK.inv()) or View.INVISIBLE
    }

    /** Feed buttons fade back in with setAlpha while their visibility flag is still VISIBLE. */
    @JvmStatic
    fun pinnedAlpha(view: View, alpha: Float): Float {
        if (!holdHidden || restoring || !isConcealed(view)) return alpha
        return 0f
    }

    private fun isConcealed(view: View): Boolean = try {
        concealed.containsKey(view)
    } catch (_: Throwable) {
        false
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
        session.lastTouchAtMs = android.os.SystemClock.uptimeMillis()
        session.statusApplied = null
        if (session.chromeHidden) {
            session.chromeHidden = false
            onDockIdleHidden(activity, false)
        }
        session.start()
    }

    fun pause(activity: Activity) {
        val session = sessions.firstOrNull { it.activity.get() === activity } ?: return
        session.foreground = false
        activity.window?.decorView?.removeCallbacks(session)
        if (session.chromeHidden) {
            session.chromeHidden = false
            onDockIdleHidden(activity, false)
        }
    }

    fun dispose(activity: Activity) {
        pause(activity)
        sessions.removeAll { it.activity.get() === activity || it.activity.get() == null }
    }

    /**
     * When pinch-clear is on, multi-touch is consumed so Douyin's native zoom does not run.
     * Returns true if the event must not reach Douyin.
     */
    @JvmStatic
    fun consumeTouch(activity: Activity, event: MotionEvent): Boolean {
        if (!ModuleSettings.moduleHooksEnabled || !ModuleSettings.douyinPinchClearEnabled) return false
        if (ModuleSettings.douyinIdleAutoHideEnabled) return false
        val session = session(activity)
        return session.onPinchEvent(event)
    }

    fun onTouch(activity: Activity, event: MotionEvent? = null) {
        val session = sessions.firstOrNull { it.activity.get() === activity } ?: return
        if (ModuleSettings.douyinPinchClearEnabled && !ModuleSettings.douyinIdleAutoHideEnabled) {
            // Pinch mode owns multi-touch in consumeTouch; single-finger restore lives there too.
            if (event != null && event.pointerCount >= 2) return
            if (event != null && event.actionMasked != MotionEvent.ACTION_DOWN &&
                event.actionMasked != MotionEvent.ACTION_UP
            ) {
                return
            }
        }
        session.lastTouchAtMs = android.os.SystemClock.uptimeMillis()
        if (!session.chromeHidden) return
        // Ignore the fingers that just finished a pinch-out clear.
        if (session.suppressRevealUntilUp) {
            if (event == null ||
                event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                session.suppressRevealUntilUp = false
            }
            return
        }
        session.chromeHidden = false
        onDockIdleHidden(activity, false)
    }

    private fun chromeClearArmed(): Boolean =
        ModuleSettings.moduleHooksEnabled &&
            (ModuleSettings.douyinIdleAutoHideEnabled || ModuleSettings.douyinPinchClearEnabled)

    private fun session(activity: Activity): Session {
        sessions.firstOrNull { it.activity.get() === activity }?.let { return it }
        return Session(activity).also { sessions.add(it) }
    }

    private class Session(activity: Activity) : Runnable {
        val activity = WeakReference(activity)
        var foreground = true
        var lastTouchAtMs = android.os.SystemClock.uptimeMillis()
        var chromeHidden = false
        var statusApplied: Boolean? = null
        var suppressRevealUntilUp = false
        private var pinchTracking = false
        private var pinchStartSpan = 0f
        private var pinchTriggered = false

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

        fun onPinchEvent(event: MotionEvent): Boolean {
            val host = activity.get() ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (event.pointerCount == 2) {
                        pinchTracking = true
                        pinchTriggered = false
                        pinchStartSpan = fingerSpan(event)
                        return true
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (pinchTracking && event.pointerCount >= 2) {
                        val span = fingerSpan(event)
                        if (!pinchTriggered &&
                            pinchStartSpan > 8f &&
                            span / pinchStartSpan >= 1.12f
                        ) {
                            pinchTriggered = true
                            suppressRevealUntilUp = true
                            lastTouchAtMs = android.os.SystemClock.uptimeMillis()
                            if (!chromeHidden) {
                                chromeHidden = true
                                onDockIdleHidden(host, true)
                            } else {
                                onDockIdleHidden(host, true)
                            }
                        }
                        return true
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (pinchTracking) {
                        if (event.pointerCount <= 2) pinchTracking = false
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val tracked = pinchTracking || pinchTriggered
                    pinchTracking = false
                    if (tracked) {
                        // Keep suppress until the final UP so the lift does not restore chrome.
                        suppressRevealUntilUp = pinchTriggered
                        pinchTriggered = false
                        return true
                    }
                    if (chromeHidden) {
                        suppressRevealUntilUp = false
                        chromeHidden = false
                        onDockIdleHidden(host, false)
                        return false
                    }
                }
                MotionEvent.ACTION_DOWN -> {
                    if (chromeHidden) {
                        chromeHidden = false
                        suppressRevealUntilUp = false
                        onDockIdleHidden(host, false)
                    }
                }
            }
            return false
        }

        override fun run() {
            val host = activity.get() ?: return
            if (!foreground || host.isDestroyed || host.isFinishing) return
            val enabled = ModuleSettings.moduleHooksEnabled
            val hideStatus = enabled && ModuleSettings.douyinHideStatusBar
            if (statusApplied != hideStatus) {
                statusApplied = hideStatus
                applyStatusBar(host, hideStatus)
            }
            val idle = enabled && ModuleSettings.douyinIdleAutoHideEnabled &&
                !ModuleSettings.douyinPinchClearEnabled
            val next = idle &&
                android.os.SystemClock.uptimeMillis() - lastTouchAtMs >= 3_000L
            if (idle) {
                if (next != chromeHidden || next) {
                    chromeHidden = next
                    onDockIdleHidden(host, next)
                }
            } else if (chromeHidden && ModuleSettings.douyinPinchClearEnabled) {
                onDockIdleHidden(host, true)
            }
            host.window?.decorView?.postOnAnimation(this)
        }
    }

    private fun fingerSpan(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        return hypot(
            (event.getX(0) - event.getX(1)).toDouble(),
            (event.getY(0) - event.getY(1)).toDouble(),
        ).toFloat()
    }

    fun onDockIdleHidden(activity: Activity, hidden: Boolean) {
        val clean = hidden && chromeClearArmed()
        if (!clean) {
            revealNonVideo()
        } else {
            concealNonVideo(activity)
        }
        val collapseDanmaku = clean && ModuleSettings.douyinCollapseDanmakuEnabled
        if (!collapseDanmaku) {
            restoreDanmaku()
            return
        }
        val root = activity.window?.decorView as? ViewGroup ?: return
        val found = ArrayList<View>(8)
        walkDanmaku(root, 0, found)
        if (found.isEmpty()) {
            if (!reportedMiss) {
                reportedMiss = true
                android.util.Log.w(
                    "MyHyperModifier",
                    "Douyin danmaku view not found; class name has no Danmaku/Barrage",
                )
            }
            return
        }
        found.forEach { view ->
            if (!hiddenDanmaku.containsKey(view)) hiddenDanmaku[view] = view.visibility
            if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
        }
    }

    private fun concealNonVideo(activity: Activity) {
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastWalkAtMs >= 350L) {
            lastWalkAtMs = now
            val screenW = decor.width
            val screenH = decor.height
            if (screenW <= 0 || screenH <= 0) return
            val video = largestVideo(decor, screenW, screenH)
            if (video == null) {
                // No trusted surface this pass. Keep prior chrome state; never expand conceal blind.
                releaseUnsafeConcealed(null)
                return
            }
            val keep = HashSet<View>()
            var current: View? = video
            while (current != null) {
                keep.add(current)
                current = current.parent as? View
            }
            releaseUnsafeConcealed(keep)

            val page = ancestorNamed(video, PAGE_ROOT)
            val monitor = ancestorNamed(video, MONITOR) as? ViewGroup
            if (monitor != null) {
                // 40.7.0: video and PenetrateTouchRelativeLayout are siblings under the monitor.
                for (index in 0 until monitor.childCount) {
                    val child = monitor.getChildAt(index)
                    if (child in keep || child.visibility == View.GONE) continue
                    if (containsSurface(child)) continue
                    conceal(child)
                }
            } else if (page is ViewGroup) {
                for (index in 0 until page.childCount) {
                    val child = page.getChildAt(index)
                    if (child in keep || child.visibility == View.GONE) continue
                    if (containsSurface(child)) continue
                    conceal(child)
                }
            }

            // Bottom tab bar and other named chrome outside the page root.
            walkChrome(decor, keep, 0)
        }
        reassert()
        ensureWatcher(decor)
    }

    /** Put back anything that would black out the playing surface. */
    private fun releaseUnsafeConcealed(keep: Set<View>?) {
        val snapshot = concealed.entries.toList()
        snapshot.forEach { (view, saved) ->
            val unsafe = (keep != null && view in keep) || containsSurface(view)
            if (!unsafe) return@forEach
            restoring = true
            try {
                concealed.remove(view)
                if (view.isAttachedToWindow) {
                    if (view.alpha != saved.alpha) view.alpha = saved.alpha
                    if (view.visibility != saved.visibility) view.visibility = saved.visibility
                }
            } finally {
                restoring = false
            }
        }
        if (concealed.isEmpty()) holdHidden = false
    }

    private fun conceal(view: View) {
        if (containsSurface(view)) return
        if (!concealed.containsKey(view)) concealed[view] = Saved(view.visibility, view.alpha)
        holdHidden = true
        if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
        // Leaf chrome uses alpha pin against Douyin fades. Large containers stay visibility-only.
        if (view !is ViewGroup && view.alpha != 0f) view.alpha = 0f
        if (view is ViewGroup && view.childCount == 0 && view.alpha != 0f) view.alpha = 0f
    }

    private fun reassert() {
        concealed.entries.toList().forEach { (view, _) ->
            if (!view.isAttachedToWindow) return@forEach
            if (containsSurface(view)) {
                releaseUnsafeConcealed(setOf(view))
                return@forEach
            }
            if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
            if (view !is ViewGroup && view.alpha != 0f) view.alpha = 0f
        }
    }

    private fun revealNonVideo() {
        clearWatcher()
        lastWalkAtMs = 0L
        restoring = true
        try {
            val snapshot = concealed.entries.toList()
            concealed.clear()
            holdHidden = false
            snapshot.forEach { (view, saved) ->
                if (!view.isAttachedToWindow) return@forEach
                if (view.alpha != saved.alpha) view.alpha = saved.alpha
                if (view.visibility != saved.visibility) view.visibility = saved.visibility
            }
        } finally {
            restoring = false
            holdHidden = false
        }
    }

    private fun ensureWatcher(decor: View) {
        if (watched === decor && watcher != null) return
        clearWatcher()
        val listener = ViewTreeObserver.OnPreDrawListener {
            reassert()
            true
        }
        decor.viewTreeObserver.addOnPreDrawListener(listener)
        watcher = listener
        watched = decor
    }

    private fun clearWatcher() {
        val view = watched
        val listener = watcher
        watcher = null
        watched = null
        if (view != null && listener != null && view.viewTreeObserver.isAlive) {
            view.viewTreeObserver.removeOnPreDrawListener(listener)
        }
    }

    private fun largestVideo(root: View, screenW: Int, screenH: Int): View? {
        val found = ArrayList<View>(4)
        collectVideos(root, screenW, screenH, found)
        return found.maxByOrNull { it.width.toLong() * it.height.toLong() }
    }

    private fun collectVideos(view: View, screenW: Int, screenH: Int, out: MutableList<View>) {
        if (view is TextureView || view is SurfaceView) {
            if (view.isAttachedToWindow &&
                view.width > screenW * 0.35f &&
                view.height > screenH * 0.45f
            ) {
                out.add(view)
            }
            return
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                collectVideos(view.getChildAt(index), screenW, screenH, out)
            }
        }
    }

    private fun containsSurface(view: View): Boolean {
        if (view is TextureView || view is SurfaceView) return true
        if (view !is ViewGroup) return false
        for (index in 0 until view.childCount) {
            if (containsSurface(view.getChildAt(index))) return true
        }
        return false
    }

    private fun ancestorNamed(view: View, simpleName: String): View? {
        var current: View? = view
        while (current != null) {
            if (current.javaClass.simpleName == simpleName) return current
            current = current.parent as? View
        }
        return null
    }

    private fun walkChrome(view: View, keep: Set<View>, depth: Int) {
        if (depth > 18) return
        if (view in keep || view.visibility == View.GONE) return
        val name = view.javaClass.simpleName
        val hide =
            name == CONTROLS ||
                name == BOTTOM_BAR ||
                name == "DProSeekBar" ||
                name == "CustomizedUISeekBar" ||
                name == "LineProgressBar" ||
                name.contains("Danmaku", ignoreCase = true) ||
                name.contains("Barrage", ignoreCase = true)
        if (hide && !containsSurface(view)) {
            conceal(view)
            return
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                walkChrome(view.getChildAt(index), keep, depth + 1)
            }
        }
    }

    private fun restoreDanmaku() {
        val snapshot = hiddenDanmaku.entries.toList()
        hiddenDanmaku.clear()
        snapshot.forEach { (view, visibility) ->
            if (view.isAttachedToWindow && view.visibility != visibility) view.visibility = visibility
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
