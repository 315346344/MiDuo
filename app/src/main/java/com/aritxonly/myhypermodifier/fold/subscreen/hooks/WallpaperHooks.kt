package com.aritxonly.myhypermodifier.fold.subscreen.hooks

import android.app.Application
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.SharedPreferences
import android.os.SystemClock
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicLong

/**
 * Outer-screen image wallpaper right-align hooks (ported from 18duo eo0).
 *
 * Pref keys: wallpaperRight, wallpaperOuterW, wallpaperOuterH (SharedPreferences `config`).
 */
object WallpaperHooks {
    private const val MIWALLPAPER = "com.miui.miwallpaper"

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var lastReloadElapsed = 0L
    @Volatile private var config: OuterConfig = OuterConfig(false, 0, 0)
    private val lastLogAt = AtomicLong()
    @Volatile private var lastSurfaceKey: String = ""

    data class OuterConfig(
        val enabled: Boolean,
        val outerW: Int,
        val outerH: Int,
    ) {
        fun matchesSurface(width: Int, height: Int): Boolean {
            if (!enabled || outerW <= 0 || outerH <= 0) return false
            if (width == outerW && height == outerH) return true
            return width == outerH && height == outerW
        }
    }

    @JvmStatic
    fun isMiWallpaper(packageName: String?): Boolean = MIWALLPAPER == packageName

    @JvmStatic
    fun install(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        sharedPreferences: SharedPreferences?,
    ) {
        prefs = sharedPreferences
        reloadConfig(force = true)
        val method = findCropMethod(classLoader)
        if (method == null) {
            fq.g("壁纸：没找到 changeMvpMatrixCrop，图片壁纸右对齐不生效（视频壁纸不受影响）")
            return
        }
        hookCrop(xposed, method)
    }

    private fun findCropMethod(classLoader: ClassLoader): Method? {
        return try {
            val clazz = Class.forName(
                "com.miui.miwallpaper.opengl.ordinary.AnimImageGLProgram",
                false,
                classLoader,
            )
            clazz.declaredMethods.firstOrNull { isCropMethod(it) }
        } catch (th: Throwable) {
            fq.g("壁纸：加载 com.miui.miwallpaper.opengl.ordinary.AnimImageGLProgram 失败：$th")
            null
        }
    }

    private fun isCropMethod(method: Method): Boolean {
        if (method.name != "changeMvpMatrixCrop") return false
        if (method.returnType != FloatArray::class.java) return false
        val params = method.parameterTypes
        val f = Float::class.javaPrimitiveType
        return params.size == 4 &&
            params[0] == f && params[1] == f && params[2] == f && params[3] == f
    }

    private fun hookCrop(xposed: XposedInterface, method: Method) {
        try {
            xposed.hook(method).intercept { chain ->
                val proceed = chain.proceed()
                try {
                    if (proceed !is FloatArray) return@intercept proceed
                    reloadConfig(force = false)
                    val width = Math.round((chain.getArg(2) as Number).toFloat())
                    val height = Math.round((chain.getArg(3) as Number).toFloat())
                    rightAlign(proceed, width, height)
                } catch (th: Throwable) {
                    fq.g("壁纸右对齐失败：$th")
                    proceed
                }
            }
            val c = config
            fq.f("壁纸：图片裁切适配已载入（外屏 ${c.outerW}x${c.outerH}）")
        } catch (th: Throwable) {
            fq.d("壁纸 hook 安装失败", th)
        }
    }

    private fun reloadConfig(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastReloadElapsed < 2000L) return
        lastReloadElapsed = now
        val shared = prefs ?: return
        try {
            config = OuterConfig(
                enabled = shared.getBoolean("wallpaperRight", false),
                outerW = shared.getInt("wallpaperOuterW", 0),
                outerH = shared.getInt("wallpaperOuterH", 0),
            )
        } catch (_: Throwable) {
        }
    }

    private fun rightAlign(matrix: FloatArray, width: Int, height: Int): FloatArray {
        val c = config
        if (matrix.size < 16 || !c.matchesSurface(width, height) || isLockScreenWallpaper()) {
            return matrix
        }
        logSurfaceOnce(width, height, c)
        val kx = matrix[0]
        if (kx > 1.001f &&
            kx.isFinite() &&
            matrix[12].isFinite() &&
            kotlin.math.abs(matrix[12]) <= 0.001f
        ) {
            val tx = 1.0f - kx
            matrix[12] = tx
            logThrottled("图片壁纸右对齐 kx=$kx tx=$tx")
        }
        return matrix
    }

    private fun isLockScreenWallpaper(): Boolean {
        return try {
            val app = Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Application
                ?: return false
            val keyguard = app.getSystemService(KeyguardManager::class.java) ?: return false
            if (!keyguard.isKeyguardLocked) return false
            val wallpaper = WallpaperManager.getInstance(app) ?: return false
            wallpaper.getWallpaperId(WallpaperManager.FLAG_LOCK) >= 0
        } catch (_: Throwable) {
            false
        }
    }

    private fun logSurfaceOnce(width: Int, height: Int, c: OuterConfig) {
        val key = "${width}x$height"
        if (key == lastSurfaceKey) return
        lastSurfaceKey = key
        fq.f("壁纸：见到 surface $key（配置的外屏 ${c.outerW}x${c.outerH}）")
    }

    private fun logThrottled(message: String) {
        val now = System.currentTimeMillis()
        val prev = lastLogAt.get()
        if (now - prev < 5000L || !lastLogAt.compareAndSet(prev, now)) return
        fq.f("壁纸：$message")
    }
}
