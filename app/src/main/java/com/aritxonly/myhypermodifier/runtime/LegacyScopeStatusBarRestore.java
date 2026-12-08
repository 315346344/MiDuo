package com.aritxonly.myhypermodifier;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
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
 * this module even though Java hooks no longer target them (微信 / 淘宝 / …). Old dock immersion
 * and HyperOS immersive stubs could leave fullscreen / sticky flags that hide the system clock.
 *
 * <p>Restore is not a one-shot: apps re-apply hide flags after resume, so visibility writes are
 * stripped as they happen. Recommended fix remains unchecking leftover scope + force-stop.
 */
final class LegacyScopeStatusBarRestore {
    private static final String TAG = "SoftGlassNav";
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();

    /** Hide-only bits. LAYOUT_FULLSCREEN stays so edge-to-edge apps keep drawing under the bar. */
    @SuppressWarnings("deprecation")
    private static final int HIDE_STATUS_FLAGS = View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_IMMERSIVE
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;

    private LegacyScopeStatusBarRestore() {}

    static void install(XposedModule module, String packageName) {
        if (!INSTALLED.compareAndSet(false, true)) return;
        try {
            hookLifecycle(module);
            hookSystemUiVisibility(module);
            hookWindowFlags(module);
            hookInsetsController(module);
            Log.i(TAG, "Legacy status-bar restore installed in " + packageName
                    + " (" + ModuleScopePackage.labelFor(packageName) + ")");
        } catch (Throwable error) {
            INSTALLED.set(false);
            Log.w(TAG, "Legacy status-bar restore unavailable in " + packageName, error);
        }
    }

    private static void hookLifecycle(XposedModule module) throws NoSuchMethodException {
        Method create = Activity.class.getDeclaredMethod("onCreate", Bundle.class);
        Method resume = Activity.class.getDeclaredMethod("onResume");
        Method focus = Activity.class.getDeclaredMethod("onWindowFocusChanged", boolean.class);
        hook(module, create, "create", chain -> {
            Object result = chain.proceed();
            schedule((Activity) chain.getThisObject());
            return result;
        });
        hook(module, resume, "resume", chain -> {
            Object result = chain.proceed();
            schedule((Activity) chain.getThisObject());
            return result;
        });
        hook(module, focus, "focus", chain -> {
            Object result = chain.proceed();
            if ((boolean) chain.getArg(0)) {
                schedule((Activity) chain.getThisObject());
            }
            return result;
        });
    }

    @SuppressWarnings("deprecation")
    private static void hookSystemUiVisibility(XposedModule module) throws NoSuchMethodException {
        Method setFlags = View.class.getMethod("setSystemUiVisibility", int.class);
        hook(module, setFlags, "sysui", chain -> {
            int flags = (int) chain.getArg(0);
            if ((flags & HIDE_STATUS_FLAGS) == 0) return chain.proceed();
            return chain.proceed(new Object[] {flags & ~HIDE_STATUS_FLAGS});
        });
    }

    private static void hookWindowFlags(XposedModule module) throws NoSuchMethodException {
        int fullscreen = WindowManager.LayoutParams.FLAG_FULLSCREEN;
        Method setFlags = Window.class.getMethod("setFlags", int.class, int.class);
        hook(module, setFlags, "window-flags", chain -> {
            int flags = (int) chain.getArg(0);
            int mask = (int) chain.getArg(1);
            if ((mask & fullscreen) == 0) return chain.proceed();
            // Never allow FLAG_FULLSCREEN to stick in leftover-scope apps.
            return chain.proceed(new Object[] {flags & ~fullscreen, mask});
        });
        Method addFlags = Window.class.getMethod("addFlags", int.class);
        hook(module, addFlags, "window-add", chain -> {
            int flags = (int) chain.getArg(0);
            if ((flags & fullscreen) == 0) return chain.proceed();
            int kept = flags & ~fullscreen;
            if (kept == 0) return null;
            return chain.proceed(new Object[] {kept});
        });
    }

    private static void hookInsetsController(XposedModule module) {
        int statusBars = WindowInsets.Type.statusBars();
        String[] names = {
                "android.view.InsetsController",
                "android.view.WindowInsetsControllerImpl",
                "com.android.internal.view.WindowInsetsControllerImpl",
        };
        for (String name : names) {
            try {
                Class<?> type = Class.forName(name);
                Method hide = type.getMethod("hide", int.class);
                hook(module, hide, "insets-hide-" + type.getSimpleName(), chain -> {
                    int types = (int) chain.getArg(0);
                    if ((types & statusBars) == 0) return chain.proceed();
                    int kept = types & ~statusBars;
                    if (kept == 0) return null;
                    return chain.proceed(new Object[] {kept});
                });
                Log.i(TAG, "Legacy status-bar restore pinned " + name + ".hide");
                return;
            } catch (Throwable ignored) {
                // Try the next HyperOS / AOSP name.
            }
        }
        Log.w(TAG, "Legacy status-bar restore: InsetsController.hide not hooked");
    }

    private static void schedule(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        restore(activity);
        View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        if (decor == null) return;
        // Beat apps that re-apply immersive flags right after resume / first layout.
        decor.post(() -> restore(activity));
        decor.postDelayed(() -> restore(activity), 320L);
        decor.postDelayed(() -> restore(activity), 1_200L);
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
            controller.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_DEFAULT);
            controller.show(WindowInsetsCompat.Type.statusBars());
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            int flags = decor.getSystemUiVisibility();
            if ((flags & HIDE_STATUS_FLAGS) != 0) {
                decor.setSystemUiVisibility(flags & ~HIDE_STATUS_FLAGS);
            }
            releaseHyperOsImmersiveStub(decor);
        } catch (Throwable error) {
            Log.w(TAG, "Could not restore status bars", error);
        }
    }

    /**
     * Older SoftGlass / Douyin WindowGuard paths forced HyperOS DecorViewImmersiveStub on. That
     * can keep system bars in an immersive state after the dock code is gone.
     */
    private static void releaseHyperOsImmersiveStub(View decor) {
        try {
            Method getStub = findMethod(decor.getClass(), "getDecorViewImmersiveStub");
            if (getStub == null) return;
            Object stub = getStub.invoke(decor);
            if (stub == null) return;
            Method setter = findMethod(stub.getClass(), "setForceImmersiveNavBar", boolean.class);
            Method forceAll = findMethod(stub.getClass(), "setForceImmersive", boolean.class);
            if (setter != null) setter.invoke(stub, false);
            if (forceAll != null) forceAll.invoke(stub, false);
            Method colors = findMethod(
                    decor.getClass(), "updateColorViews", WindowInsets.class, boolean.class);
            if (colors != null) colors.invoke(decor, null, false);
        } catch (Throwable ignored) {
            // Device / ROM without the HyperOS stub — ignore.
        }
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... args) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Method method = current.getDeclaredMethod(name, args);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    private static void hook(
            XposedModule module, Method method, String id, XposedInterface.Hooker hooker) {
        module.hook(method)
                .setId("legacy-status-bar-" + id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(hooker);
    }
}
