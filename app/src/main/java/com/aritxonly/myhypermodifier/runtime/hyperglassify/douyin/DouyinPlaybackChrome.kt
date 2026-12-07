package com.aritxonly.myhypermodifier

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.WeakHashMap

/**
 * Douyin playback extras that sit next to the floating dock:
 * hide the status bar, and collapse bullet-comment views while the dock is idle-hidden.
 */
internal object DouyinPlaybackChrome {
    private val hiddenDanmaku = WeakHashMap<View, Int>()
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
        val collapse = hidden &&
            ModuleSettings.douyinIdleAutoHideEnabled &&
            ModuleSettings.douyinCollapseDanmakuEnabled
        if (!collapse) {
            restoreDanmaku()
            return
        }
        val root = activity.window?.decorView as? ViewGroup ?: return
        val found = ArrayList<View>(8)
        walk(root, 0, found)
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

    private fun restoreDanmaku() {
        val snapshot = hiddenDanmaku.entries.toList()
        hiddenDanmaku.clear()
        snapshot.forEach { (view, visibility) ->
            if (view.isAttachedToWindow && view.visibility != visibility) view.visibility = visibility
        }
    }

    private fun walk(view: View, depth: Int, out: MutableList<View>) {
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
                walk(view.getChildAt(index), depth + 1, out)
            }
        }
    }
}
