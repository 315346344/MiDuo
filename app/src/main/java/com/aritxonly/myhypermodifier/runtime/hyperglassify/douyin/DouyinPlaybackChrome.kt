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
import java.util.WeakHashMap

/**
 * Douyin playback extras beside the floating dock.
 * Idle auto-hide keeps a large on-screen video and conceals every other app view
 * (side buttons, caption, top bar, progress, danmaku, comment windows). A touch restores them.
 * Status-bar hiding stays on its own switch.
 */
internal object DouyinPlaybackChrome {
    private val concealed = WeakHashMap<View, Int>()
    private val blockedWindows = WeakHashMap<View, Int>()
    private val hiddenDanmaku = WeakHashMap<View, Int>()
    private var watcher: ViewTreeObserver.OnPreDrawListener? = null
    private var watched: View? = null
    private var lastWalkAtMs = 0L
    private var reportedMiss = false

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
                revealNonVideo()
                lastWalkAtMs = now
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
        if (!concealed.containsKey(view)) concealed[view] = view.visibility
        if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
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
        concealed.keys.toList().forEach { view ->
            if (!view.isAttachedToWindow) return@forEach
            if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
        }
    }

    private fun revealNonVideo() {
        clearWatcher()
        lastWalkAtMs = 0L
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
        snapshot.forEach { (view, visibility) ->
            if (view.isAttachedToWindow && view.visibility != visibility) view.visibility = visibility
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
