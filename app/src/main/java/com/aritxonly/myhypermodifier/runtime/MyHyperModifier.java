package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.SharedPreferences;
import android.util.Log;

import com.aritxonly.myhypermodifier.fold18.FoldSystemUiEntry;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * LSPosed entry point of the standalone soft-glass navigation module.
 *
 * <p>App injection is Douyin only. SystemUI still carries fold / hinge hooks.
 */
public final class MyHyperModifier extends XposedModule {
    private static final String TAG = "SoftGlassNav";
    private static final String SYSTEM_UI = "com.android.systemui";
    private static final String DOUYIN = "com.ss.android.ugc.aweme";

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
            if (preferences != null) {
                ModuleSettings.loadImmediately();
            }
            // Fold hooks must run even when remote prefs failed (defaults + hinge capture).
            FoldSystemUiEntry.installIfNeeded(this, param.getClassLoader(), preferences);
            return;
        }

        ModuleSettings.ensureLoaded();
        ClassLoader classLoader = param.getClassLoader();
        installSafely(packageName, "抖音悬浮底栏",
                () -> DouyinHooks.install(this, classLoader, packageName));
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
            HookDiagnostics.failure(packageName, feature, error);
        }
    }
}
