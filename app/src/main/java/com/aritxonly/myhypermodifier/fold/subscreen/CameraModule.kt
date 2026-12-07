package com.aritxonly.myhypermodifier.fold.subscreen

import android.content.SharedPreferences
import com.aritxonly.myhypermodifier.fold.subscreen.hooks.VideoHooks
import com.aritxonly.myhypermodifier.fold.subscreen.hooks.WallpaperHooks
import com.aritxonly.myhypermodifier.fold.subscreen.hooks.fq
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

/**
 * Second LSPosed entry (java_init.list) for outer-screen camera video + wallpaper
 * right-align. No license/activation gate — hooks always run when the module loads.
 */
class CameraModule : XposedModule() {
    @Volatile
    private var processName: String = ""

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        try {
            processName = param.processName
        } catch (_: Throwable) {
        }
        fq.a(this)
        val framework = try {
            "${frameworkName} ${frameworkVersion} api=$apiVersion"
        } catch (_: Throwable) {
            "unknown"
        }
        fq.f("CameraModule loaded: $processName / $framework")
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        try {
            val packageName = param.packageName
            val remote = remotePrefs()
            if (WallpaperHooks.isMiWallpaper(packageName)) {
                fq.f("加载到 $packageName，安装外屏壁纸右对齐 hook")
                try {
                    WallpaperHooks.install(this, param.defaultClassLoader, remote)
                } catch (th: Throwable) {
                    fq.d("壁纸 hook 安装失败", th)
                }
                return
            }
            if (VideoHooks.isCameraPackage(packageName) && packageName == processName) {
                fq.f("加载到 $packageName，开始安装外屏视频 hook")
                try {
                    VideoHooks.install(this, remote)
                } catch (th: Throwable) {
                    fq.d("外屏视频 hook 安装失败", th)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun remotePrefs(): SharedPreferences? {
        return try {
            getRemotePreferences(ConfigPrefsBridge.PREFS)
        } catch (th: Throwable) {
            fq.g("读取远程偏好失败，仅依赖 config.json：$th")
            null
        }
    }
}
