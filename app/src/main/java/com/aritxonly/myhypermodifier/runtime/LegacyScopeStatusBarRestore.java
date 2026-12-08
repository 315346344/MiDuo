package com.aritxonly.myhypermodifier;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * LSPosed keeps previously checked packages after scope.list shrinks. Those processes still load
 * this module even though Java hooks no longer target them (支付宝 / 米家 / 高德 / B 站 / 淘宝 /
 * 京东 / QQ / QQ 音乐 / 小红书 / 微博 / 微信 / 桌面 / 相机 / 壁纸 / …). Old dock immersion could
 * leave fullscreen / sticky flags that hide the system clock. Restore status bars only — no dock.
 */
final class LegacyScopeStatusBarRestore {
    private static final String TAG = "SoftGlassNav";
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();

    private LegacyScopeStatusBarRestore() {}

    static void install(XposedModule module, String packageName) {
        if (!INSTALLED.compareAndSet(false, true)) return;
        try {
            Method create = Activity.class.getDeclaredMethod("onCreate", Bundle.class);
            Method resume = Activity.class.getDeclaredMethod("onResume");
            Method focus = Activity.class.getDeclaredMethod(
                    "onWindowFocusChanged", boolean.class);
            hook(module, create, chain -> {
                Object result = chain.proceed();
                schedule((Activity) chain.getThisObject());
                return result;
            });
            hook(module, resume, chain -> {
                Object result = chain.proceed();
                schedule((Activity) chain.getThisObject());
                return result;
            });
            hook(module, focus, chain -> {
                Object result = chain.proceed();
                if ((boolean) chain.getArg(0)) {
                    schedule((Activity) chain.getThisObject());
                }
                return result;
            });
            Log.i(TAG, "Legacy status-bar restore installed in " + packageName
                    + " (" + ModuleScopePackage.labelFor(packageName) + ")");
        } catch (Throwable error) {
            INSTALLED.set(false);
            Log.w(TAG, "Legacy status-bar restore unavailable in " + packageName, error);
        }
    }

    private static void schedule(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        restore(activity);
        View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        if (decor == null) return;
        // Beat apps that re-apply immersive flags right after resume.
        decor.post(() -> restore(activity));
        decor.postDelayed(() -> restore(activity), 320L);
    }

    @SuppressWarnings("deprecation")
    private static void restore(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Window window = activity.getWindow();
        if (window == null) return;
        try {
            View decor = window.getDecorView();
            WindowInsetsControllerCompat controller =
                    WindowCompat.getInsetsController(window, decor);
            controller.show(WindowInsetsCompat.Type.statusBars());
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            // Clear only hide flags. Keep LAYOUT_FULLSCREEN so edge-to-edge apps stay intact.
            int flags = decor.getSystemUiVisibility();
            int clear = View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            if ((flags & clear) != 0) {
                decor.setSystemUiVisibility(flags & ~clear);
            }
        } catch (Throwable error) {
            Log.w(TAG, "Could not restore status bars", error);
        }
    }

    private static void hook(XposedModule module, Method method, XposedInterface.Hooker hooker) {
        module.hook(method)
                .setId("legacy-status-bar-" + method.getName())
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(hooker);
    }
}
