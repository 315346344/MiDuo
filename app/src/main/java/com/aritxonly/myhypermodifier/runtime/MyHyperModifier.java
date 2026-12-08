package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.Choreographer;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.aritxonly.myhypermodifier.fold18.FoldSystemUiEntry;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * LSPosed entry point of the standalone soft-glass navigation module.
 *
 * <p>App injection is Douyin only. SystemUI still carries the gesture handle and fold hooks.
 */
public final class MyHyperModifier extends XposedModule {
    private static final String TAG = "SoftGlassNav";
    private static final String SYSTEM_UI = "com.android.systemui";
    private static final String DOUYIN = "com.ss.android.ugc.aweme";

    private static final AtomicBoolean HANDLE_HOOKS_SCHEDULED = new AtomicBoolean();
    private static final AtomicBoolean HANDLE_HOOKS_RUNNING = new AtomicBoolean();
    private static final ScheduledExecutorService DEFERRED_WORKER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "SoftGlassNav-systemui-deferred");
                thread.setDaemon(true);
                return thread;
            });
    private static final long FALLBACK_DELAY_MS = 5_000L;
    private static final long FRAME_SETTLE_DELAY_MS = 300L;

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        String packageName = param.getPackageName();
        String processName = Application.getProcessName();
        if (!packageName.equals(processName)) return;

        // Recommended scope is SystemUI + Douyin only. LSPosed may still inject leftover packages
        // (WeChat / Taobao / …) from older installs — restore their status bars, install nothing else.
        if (!DOUYIN.equals(packageName) && !SYSTEM_UI.equals(packageName)) {
            installSafely(packageName, "遗留作用域状态栏恢复",
                    () -> LegacyScopeStatusBarRestore.install(this, packageName));
            return;
        }

        SharedPreferences preferences = null;
        try {
            preferences = getRemotePreferences("modifier_settings");
        } catch (Throwable error) {
            Log.w(TAG, "Remote preferences unavailable for " + packageName, error);
            // SystemUI fold hooks can still install with defaults; other packages need prefs.
            if (!SYSTEM_UI.equals(packageName)) {
                return;
            }
        }
        if (preferences != null) {
            ModuleSettings.setRemotePreferences(preferences);
        }

        if (SYSTEM_UI.equals(packageName)) {
            // SystemUI needs the saved gesture-handle mode before its first draw callback.
            if (preferences != null) {
                ModuleSettings.loadImmediately();
            }
            // Fold hooks must run even when remote prefs failed (defaults + hinge capture).
            FoldSystemUiEntry.installIfNeeded(this, param.getClassLoader(), preferences);
            scheduleDeferredHandleHooks(param.getClassLoader());
            return;
        }

        ModuleSettings.ensureLoaded();
        ClassLoader classLoader = param.getClassLoader();
        installSafely(packageName, "抖音悬浮底栏",
                () -> DouyinHooks.install(this, classLoader, packageName));
    }

    /**
     * Other LSPosed modules also hook {@code ClassLoader.loadClass}. Installing SystemUI hooks
     * inside that nested callback can exceed the process-startup ANR deadline, so the handle
     * hooks are installed after the first frame on a worker thread, with a timed fallback.
     */
    private void scheduleDeferredHandleHooks(ClassLoader classLoader) {
        if (classLoader == null || !HANDLE_HOOKS_SCHEDULED.compareAndSet(false, true)) return;
        Runnable install = () -> {
            if (!ModuleSettings.moduleHooksEnabled) return;
            if (!HANDLE_HOOKS_RUNNING.compareAndSet(false, true)) return;
            installSafely(SYSTEM_UI, "手势提示线",
                    () -> GestureHandleHooks.install(this, classLoader));
        };
        try {
            DEFERRED_WORKER.schedule(install, FALLBACK_DELAY_MS, TimeUnit.MILLISECONDS);
            Choreographer.getInstance().postFrameCallback(frame -> DEFERRED_WORKER.schedule(
                    install, FRAME_SETTLE_DELAY_MS, TimeUnit.MILLISECONDS));
            // If the master switch was off during the deferred window, install once it turns on.
            ModuleSettings.onChanged(() -> {
                if (!ModuleSettings.moduleHooksEnabled || HANDLE_HOOKS_RUNNING.get()) return;
                DEFERRED_WORKER.execute(install);
            });
        } catch (Throwable error) {
            HANDLE_HOOKS_SCHEDULED.set(false);
            HookDiagnostics.failure(SYSTEM_UI, "手势提示线调度", error);
        }
    }

    @FunctionalInterface
    private interface HookInstall {
        void run() throws Throwable;
    }

    private void installSafely(String packageName, String feature, HookInstall install) {
        try {
            install.run();
            HookDiagnostics.ready(packageName);
        } catch (Throwable error) {
            if (error instanceof VirtualMachineError || error instanceof ThreadDeath) throw (Error) error;
            HookDiagnostics.failure(packageName, feature, error);
        }
    }
}
