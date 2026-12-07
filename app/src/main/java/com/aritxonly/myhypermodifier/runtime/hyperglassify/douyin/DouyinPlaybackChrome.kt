package com.aritxonly.myhypermodifier

import android.app.Activity
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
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
 * Black-screen rule: only the on-screen surface is kept, and any view that still
 * contains a surface is left alone. Visibility is pinned; alpha is not.
 */
internal object DouyinPlaybackChrome {
    private const val VISIBILITY_MASK = 0x0000000C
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
    /** Views that are the current picture or player. Their ancestor chains stay visible. */
    private var protectedMedia: List<View> = emptyList()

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

    /**
     * Do not force alpha to 0. A TextureView or SurfaceView whose parent alpha is 0
     * composites as black, which is the intermittent black screen.
     */
    @JvmStatic
    fun pinnedAlpha(view: View, alpha: Float): Float = alpha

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
        private var pinchStartX = 0f
        private var pinchStartY = 0f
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
                    if (event.pointerCount >= 2) {
                        pinchTracking = true
                        pinchTriggered = false
                        pinchStartSpan = fingerSpan(event)
                        pinchStartX = fingerMidX(event)
                        pinchStartY = fingerMidY(event)
                        return true
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!pinchTracking && event.pointerCount >= 2) {
                        pinchTracking = true
                        pinchStartSpan = fingerSpan(event)
                        pinchStartX = fingerMidX(event)
                        pinchStartY = fingerMidY(event)
                    }
                    if (pinchTracking && event.pointerCount >= 2) {
                        considerPinch(host, event)
                        return true
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (event.pointerCount >= 2 && pinchTracking) {
                        // The lift event still carries both fingers. MOVE is sometimes coalesced away.
                        considerPinch(host, event)
                    }
                    if (pinchTracking && event.pointerCount <= 2) {
                        pinchTracking = false
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val tracked = pinchTracking || pinchTriggered
                    pinchTracking = false
                    if (tracked) {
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
                    // The pinch's own finger-up must not restore chrome, but the next tap must.
                    suppressRevealUntilUp = false
                    if (chromeHidden) {
                        chromeHidden = false
                        onDockIdleHidden(host, false)
                    }
                }
            }
            return false
        }

        private fun considerPinch(host: Activity, event: MotionEvent) {
            if (pinchTriggered) return
            val span = fingerSpan(event)
            val dragged = hypot(
                (fingerMidX(event) - pinchStartX).toDouble(),
                (fingerMidY(event) - pinchStartY).toDouble(),
            )
            val spread = pinchStartSpan > 1f && span - pinchStartSpan >= 28f
            val slide = dragged >= 48.0
            if (!spread && !slide) return
            pinchTriggered = true
            suppressRevealUntilUp = true
            lastTouchAtMs = android.os.SystemClock.uptimeMillis()
            chromeHidden = true
            onDockIdleHidden(host, true)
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

    private fun fingerMidX(event: MotionEvent): Float =
        if (event.pointerCount < 2) event.x else (event.getX(0) + event.getX(1)) / 2f

    private fun fingerMidY(event: MotionEvent): Float =
        if (event.pointerCount < 2) event.y else (event.getY(0) + event.getY(1)) / 2f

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
            if (!protectsMedia(view)) conceal(view)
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
            val media = onScreenMedia(decor, screenW, screenH)
            if (media.isEmpty()) {
                // No trusted picture or player this pass. Keep prior chrome state.
                releaseUnsafeConcealed(null)
                return
            }
            protectedMedia = media
            val keep = HashSet<View>()
            for (item in media) {
                var current: View? = item
                while (current != null) {
                    keep.add(current)
                    current = current.parent as? View
                }
            }
            releaseUnsafeConcealed(keep)
            // Hide siblings of every kept picture/player, up to the decor.
            // A branch that still holds one of them is left alone.
            for (item in media) {
                var node: View? = item
                while (node != null && node !== decor) {
                    val parent = node.parent as? ViewGroup ?: break
                    for (index in 0 until parent.childCount) {
                        val child = parent.getChildAt(index)
                        if (child === node || child.visibility == View.GONE) continue
                        if (protectsMedia(child)) continue
                        conceal(child)
                    }
                    node = parent
                }
            }
        }
        reassert()
        ensureWatcher(decor)
    }

    /** Put back anything that would black out the playing surface. */
    private fun releaseUnsafeConcealed(keep: Set<View>?) {
        val snapshot = concealed.entries.toList()
        snapshot.forEach { (view, saved) ->
            val unsafe = (keep != null && view in keep) || protectsMedia(view)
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
        if (protectsMedia(view)) return
        if (!concealed.containsKey(view)) concealed[view] = Saved(view.visibility, view.alpha)
        holdHidden = true
        if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
    }

    private fun reassert() {
        concealed.entries.toList().forEach { (view, _) ->
            if (!view.isAttachedToWindow) return@forEach
            if (protectsMedia(view)) {
                releaseUnsafeConcealed(setOf(view))
                return@forEach
            }
            if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
        }
    }

    private fun revealNonVideo() {
        clearWatcher()
        lastWalkAtMs = 0L
        restoring = true
        try {
            val snapshot = concealed.entries.toList()
            concealed.clear()
            protectedMedia = emptyList()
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

    /**
     * Video and animated photos use a surface. A still photo is a large ImageView and often
     * has no surface; keeping only the surface then hides the picture and leaves black.
     * When a still is drawn above the player, keep the still. Otherwise keep the player
     * so a video poster does not cover playback.
     */
    private fun onScreenMedia(decor: View, screenW: Int, screenH: Int): List<View> {
        val surfaces = ArrayList<View>(4)
        val images = ArrayList<View>(4)
        collectMedia(decor, screenW, screenH, surfaces, images)
        val shownSurfaces = onScreen(decor, surfaces)
        val shownImages = onScreen(decor, images)
        if (shownImages.isEmpty()) return closest(decor, shownSurfaces)?.let { listOf(it) }.orEmpty()
        if (shownSurfaces.isEmpty()) return closest(decor, shownImages)?.let { listOf(it) }.orEmpty()
        val photoOnTop = shownImages.any { image ->
            shownSurfaces.all { surface -> isDrawnAbove(image, surface) }
        }
        val chosen = if (photoOnTop) shownImages else shownSurfaces
        return closest(decor, chosen)?.let { listOf(it) }.orEmpty()
    }

    private fun onScreen(decor: View, views: List<View>): List<View> {
        if (views.isEmpty()) return emptyList()
        val origin = IntArray(2)
        decor.getLocationOnScreen(origin)
        val left = origin[0]
        val top = origin[1]
        val right = left + decor.width
        val bottom = top + decor.height
        val location = IntArray(2)
        return views.filter { view ->
            view.getLocationOnScreen(location)
            val cx = location[0] + view.width / 2
            val cy = location[1] + view.height / 2
            view.isShown && view.alpha > 0.4f && cx in left..right && cy in top..bottom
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

    private fun collectMedia(
        view: View,
        screenW: Int,
        screenH: Int,
        surfaces: MutableList<View>,
        images: MutableList<View>,
    ) {
        if (!view.isAttachedToWindow) return
        val wide = view.width > screenW * 0.40f
        val tall = view.height > screenH * 0.28f
        when (view) {
            is TextureView, is SurfaceView -> {
                if (view.width > screenW * 0.30f && view.height > screenH * 0.40f) surfaces.add(view)
                return
            }
            is ImageView -> {
                if (wide && tall) images.add(view)
                return
            }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                collectMedia(view.getChildAt(index), screenW, screenH, surfaces, images)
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

    private fun protectsMedia(view: View): Boolean {
        val media = protectedMedia
        if (media.isEmpty()) return false
        if (view in media) return true
        if (view !is ViewGroup) return false
        for (index in 0 until view.childCount) {
            if (protectsMedia(view.getChildAt(index))) return true
        }
        return false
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
