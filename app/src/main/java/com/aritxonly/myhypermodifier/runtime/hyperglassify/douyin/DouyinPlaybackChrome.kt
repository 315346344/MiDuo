package com.aritxonly.myhypermodifier

import android.app.Activity
import android.content.ContextWrapper
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Douyin playback extras. The floating dock is not shown.
 * Idle auto-hide keeps a large on-screen video and conceals every other app view
 * (side buttons, caption, top bar, progress, danmaku, comment windows). A touch restores them.
 * Status-bar hiding stays on its own switch.
 */
internal object DouyinPlaybackChrome {
    private const val VISIBILITY_MASK = 0x0000000C

    /** True while idle chrome must stay invisible. View.setFlags checks this before the map. */
    @JvmField
    var holdHidden: Boolean = false

    private var restoring = false
    private class Saved(val visibility: Int, val alpha: Float)

    private val concealed = WeakHashMap<View, Saved>()
    private val blockedWindows = WeakHashMap<View, Int>()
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
        if (session.idleHidden) {
            session.idleHidden = false
            onDockIdleHidden(activity, false)
        }
        session.start()
    }

    fun pause(activity: Activity) {
        val session = sessions.firstOrNull { it.activity.get() === activity } ?: return
        session.foreground = false
        activity.window?.decorView?.removeCallbacks(session)
        if (session.idleHidden) {
            session.idleHidden = false
            onDockIdleHidden(activity, false)
        }
    }

    fun dispose(activity: Activity) {
        pause(activity)
        sessions.removeAll { it.activity.get() === activity || it.activity.get() == null }
    }

    fun onTouch(activity: Activity) {
        val session = sessions.firstOrNull { it.activity.get() === activity } ?: return
        session.lastTouchAtMs = android.os.SystemClock.uptimeMillis()
        if (!session.idleHidden) return
        session.idleHidden = false
        onDockIdleHidden(activity, false)
    }

    private fun session(activity: Activity): Session {
        sessions.firstOrNull { it.activity.get() === activity }?.let { return it }
        return Session(activity).also { sessions.add(it) }
    }

    private class Session(activity: Activity) : Runnable {
        val activity = WeakReference(activity)
        var foreground = true
        var lastTouchAtMs = android.os.SystemClock.uptimeMillis()
        var idleHidden = false
        var statusApplied: Boolean? = null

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

        override fun run() {
            val host = activity.get() ?: return
            if (!foreground || host.isDestroyed || host.isFinishing) return
            val enabled = ModuleSettings.moduleHooksEnabled
            val hideStatus = enabled && ModuleSettings.douyinHideStatusBar
            if (statusApplied != hideStatus) {
                statusApplied = hideStatus
                applyStatusBar(host, hideStatus)
            }
            val next = enabled && ModuleSettings.douyinIdleAutoHideEnabled &&
                android.os.SystemClock.uptimeMillis() - lastTouchAtMs >= 3_000L
            if (next != idleHidden || next) {
                idleHidden = next
                onDockIdleHidden(host, next)
            }
            host.window?.decorView?.postOnAnimation(this)
        }
    }

    fun onDockIdleHidden(activity: Activity, hidden: Boolean) {
        val clean = hidden && ModuleSettings.douyinIdleAutoHideEnabled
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
        if (now - lastWalkAtMs >= 400L) {
            lastWalkAtMs = now
            val screenW = decor.width
            val screenH = decor.height
            if (screenW <= 0 || screenH <= 0) return
            val roots = activityRoots(activity, decor)
            val videos = ArrayList<View>(4)
            for (root in roots) collectVideos(root, screenW, screenH, videos)
            if (videos.isEmpty()) {
                // A feed frame can report no surface for one pass. Revealing here flashes the chrome.
                return
            }
            val keep = HashSet<View>()
            for (video in videos) {
                var current: View? = video
                while (current != null) {
                    keep.add(current)
                    current = current.parent as? View
                }
            }
            for (root in roots) {
                if (root !in keep) {
                    // Comment sheets and other activity windows sit above the feed.
                    concealWindow(root)
                    continue
                }
                for (kept in keep) {
                    val parent = kept.parent as? ViewGroup ?: continue
                    if (parent !== root && !isUnder(root, parent)) continue
                    for (index in 0 until parent.childCount) {
                        val child = parent.getChildAt(index)
                        if (child in keep || child.visibility == View.GONE) continue
                        conceal(child)
                    }
                }
            }
        }
        reassert()
        ensureWatcher(decor)
    }

    private fun conceal(view: View) {
        if (!concealed.containsKey(view)) concealed[view] = Saved(view.visibility, view.alpha)
        holdHidden = true
        if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
        if (view.alpha != 0f) view.alpha = 0f
    }

    private fun concealWindow(root: View) {
        conceal(root)
        val params = root.layoutParams as? WindowManager.LayoutParams ?: return
        if (blockedWindows.containsKey(root)) return
        val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (params.flags and flag != 0) {
            blockedWindows[root] = params.flags
            return
        }
        val previous = params.flags
        params.flags = previous or flag
        val manager = root.context.getSystemService(WindowManager::class.java)
        if (manager == null) {
            params.flags = previous
            return
        }
        val updated = runCatching { manager.updateViewLayout(root, params) }.isSuccess
        if (updated) blockedWindows[root] = previous else params.flags = previous
    }

    private fun reassert() {
        concealed.entries.toList().forEach { (view, _) ->
            if (!view.isAttachedToWindow) return@forEach
            if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
            if (view.alpha != 0f) view.alpha = 0f
        }
    }

    private fun revealNonVideo() {
        clearWatcher()
        lastWalkAtMs = 0L
        restoring = true
        try {
            val windows = blockedWindows.entries.toList()
            blockedWindows.clear()
            windows.forEach { (view, flags) ->
                val params = view.layoutParams as? WindowManager.LayoutParams ?: return@forEach
                if (!view.isAttachedToWindow || params.flags == flags) return@forEach
                params.flags = flags
                val manager = view.context.getSystemService(WindowManager::class.java) ?: return@forEach
                runCatching { manager.updateViewLayout(view, params) }
            }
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

    private fun activityRoots(activity: Activity, decor: ViewGroup): List<ViewGroup> {
        val roots = ArrayList<ViewGroup>(4)
        roots.add(decor)
        runCatching {
            val clazz = Class.forName("android.view.WindowManagerGlobal")
            val instance = clazz.getMethod("getInstance").invoke(null)
            val field = clazz.getDeclaredField("mViews")
            field.isAccessible = true
            val views = field.get(instance) as? Iterable<*> ?: return roots
            for (item in views) {
                val view = item as? ViewGroup ?: continue
                if (view === decor || !view.isAttachedToWindow) continue
                if (activityOf(view) !== activity) continue
                roots.add(view)
            }
        }
        return roots
    }

    private fun isUnder(root: View, view: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === root) return true
            current = current.parent as? View
        }
        return false
    }

    private fun activityOf(view: View): Activity? {
        var context = view.context
        while (context is ContextWrapper) {
            if (context is Activity) return context
            context = context.baseContext
        }
        return null
    }

    /** Large on-screen video layers only, so a shop or profile page is left alone. */
    private fun collectVideos(view: View, screenW: Int, screenH: Int, out: MutableList<View>) {
        if (view is TextureView || view is SurfaceView) {
            if (view.isAttachedToWindow &&
                view.width > screenW * 0.30f &&
                view.height > screenH * 0.40f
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
