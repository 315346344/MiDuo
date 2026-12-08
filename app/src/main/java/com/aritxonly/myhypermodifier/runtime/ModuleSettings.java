package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Process-local snapshot of the companion app's settings.
 *
 * <p>Trimmed port of the upstream HyperModifier runtime settings: only the keys required by the
 * soft-glass bottom bar (Douyin) and the gesture handle are
 * loaded. The loading, retry and change-notification mechanics are kept identical to upstream so
 * the adapters can keep using the same call contract.
 */
final class ModuleSettings {
    private static final String TAG = "SoftGlassNav";
    private static final AtomicBoolean SETTINGS_LOADED = new AtomicBoolean();
    private static final AtomicBoolean LOAD_IN_FLIGHT = new AtomicBoolean();
    private static final AtomicBoolean RELOAD_REQUESTED = new AtomicBoolean();
    private static final AtomicBoolean LOAD_FAILURE_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean REMOTE_LISTENER_REGISTERED = new AtomicBoolean();
    private static final AtomicInteger LOAD_FAILURES = new AtomicInteger();
    private static final AtomicLong NEXT_LOAD_UPTIME_MS = new AtomicLong();
    private static final CopyOnWriteArrayList<Runnable> LOAD_LISTENERS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Runnable> CHANGE_LISTENERS = new CopyOnWriteArrayList<>();
    private static final ExecutorService SETTINGS_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "SoftGlassNav-settings");
        thread.setDaemon(true);
        return thread;
    });

    static volatile boolean moduleHooksEnabled = true;
    /** Large-screen behaviour override: 0 auto, 1 phone, 2 foldable, 3 tablet. */
    static volatile int deviceModeOverride = LargeScreenDevicePolicy.AUTO;
    static volatile String diagnosticToken = "";
    private static volatile String lastLoadStatus = "not-requested";
    private static volatile SharedPreferences remotePreferences;

    /** Serialized navigation glass recipe consumed by NavigationGlassRuntime. */
    static volatile String navigationGlassParameters = "";

    /** Extra bottom inset (dp) applied when the native navigation bar is hidden. */
    static volatile float hyperGlassifyHiddenNavigationLift =
            ModuleDefaultValues.HYPER_GLASSIFY_HIDDEN_NAVIGATION_LIFT;

    // ---- Gesture handle ----------------------------------------------------
    static volatile boolean gestureHandleEnabled = false;
    static volatile Map<String, String> gestureHandleAppModes = Collections.emptyMap();
    static volatile String gestureHandlePreset = GestureHandlePresets.STOCK;
    static volatile boolean gestureHandleTouchReveal = false;
    static volatile boolean gestureHandleSwipeMotion = false;
    static volatile float gestureHandleTouchAreaDp = GestureHandleTouchArea.DEFAULT_DP;
    static volatile Set<String> gestureHandleScopePackages = Collections.emptySet();

    // ---- Douyin -----------------------------------------------------------
    static volatile boolean douyinFloatingNavigationEnabled = true;
    /** After 3 s idle, temporary clear until the next touch. Mutually exclusive with pinch clear. */
    static volatile boolean douyinIdleAutoHideEnabled = true;
    /** Pinch-out sticky clear across videos until pinch-in. Mutually exclusive with 3 s clear. */
    static volatile boolean douyinPinchClearEnabled = false;
    static volatile boolean douyinCollapseDanmakuEnabled = false;
    static volatile boolean douyinVideoCropFillEnabled = false;
    static volatile boolean douyinHideStatusBar = false;
    static volatile float douyinDockWidthFraction = 1f;
    static volatile boolean douyinLiteFloatingNavigationEnabled = false;
    /** Newline list of `package|label` tabs omitted from the floating capsule. */
    static volatile String dockHiddenTabs = "";

    static boolean dockTabVisible(String packageName, String label) {
        if (packageName == null || label == null || dockHiddenTabs == null || dockHiddenTabs.isEmpty()) {
            return true;
        }
        String needle = packageName + "|" + label;
        for (String line : dockHiddenTabs.split("\n")) {
            if (needle.equals(line.trim())) return false;
        }
        return true;
    }

    private ModuleSettings() {
    }

    /**
     * Connects this target process to the LSPosed-owned preferences bridge. Must be called from
     * the Xposed entry point: target apps cannot reliably resolve the module's provider.
     */
    static void setRemotePreferences(SharedPreferences preferences) {
        if (preferences == null) {
            moduleHooksEnabled = false;
            diagnosticToken = "";
            return;
        }
        remotePreferences = preferences;
        try {
            moduleHooksEnabled = preferences.getBoolean("module_hooks_enabled", true);
            String token = preferences.getString("diagnostic_token", "");
            diagnosticToken = token == null ? "" : token;
        } catch (Throwable throwable) {
            moduleHooksEnabled = false;
            diagnosticToken = "";
            Log.w(TAG, "Could not read early hook safety gates", throwable);
        }
        if (!REMOTE_LISTENER_REGISTERED.compareAndSet(false, true)) return;
        try {
            preferences.registerOnSharedPreferenceChangeListener(
                    (sharedPreferences, key) -> scheduleReload());
        } catch (Throwable throwable) {
            // Read-only bridges still deliver the initial snapshot; a scope restart refreshes.
            Log.w(TAG, "Remote settings changes are not observable", throwable);
        }
    }

    /** Never performs provider IPC on SystemUI's startup or resource-resolution thread. */
    static void markLoaded(Context context) {
        scheduleLoad(context);
    }

    static boolean loadImmediately(Context context) {
        if (SETTINGS_LOADED.get()) return true;
        if (!LOAD_IN_FLIGHT.compareAndSet(false, true)) return SETTINGS_LOADED.get();
        try {
            if (!load()) {
                scheduleRetry();
                return false;
            }
            publishLoadedSettings();
            return true;
        } finally {
            finishLoad();
        }
    }

    static boolean loadImmediately() {
        if (SETTINGS_LOADED.get()) return true;
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Object application = activityThread.getMethod("currentApplication").invoke(null);
            return application instanceof Context && loadImmediately((Context) application);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void ensureLoaded() {
        if (SETTINGS_LOADED.get()) return;
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Object application = activityThread.getMethod("currentApplication").invoke(null);
            if (application instanceof Context) scheduleLoad((Context) application);
        } catch (Throwable ignored) {
            // The application has not been attached yet; a later hooked call retries safely.
        }
    }

    static boolean isLoaded() {
        return SETTINGS_LOADED.get();
    }

    static String loadStatus() {
        return lastLoadStatus;
    }

    static void onLoaded(Runnable listener) {
        if (SETTINGS_LOADED.get()) {
            listener.run();
            return;
        }
        LOAD_LISTENERS.add(listener);
        if (SETTINGS_LOADED.get() && LOAD_LISTENERS.remove(listener)) listener.run();
    }

    static void onChanged(Runnable listener) {
        CHANGE_LISTENERS.addIfAbsent(listener);
        if (SETTINGS_LOADED.get()) listener.run();
    }

    private static void notifyLoaded() {
        for (Runnable listener : LOAD_LISTENERS) {
            if (LOAD_LISTENERS.remove(listener)) {
                try {
                    listener.run();
                } catch (Throwable throwable) {
                    Log.w(TAG, "Settings load listener failed", throwable);
                }
            }
        }
    }

    private static void scheduleLoad(Context context) {
        if (SETTINGS_LOADED.get() || remotePreferences == null) return;
        long now = SystemClock.uptimeMillis();
        if (now < NEXT_LOAD_UPTIME_MS.get() || !LOAD_IN_FLIGHT.compareAndSet(false, true)) return;
        try {
            lastLoadStatus = "scheduled";
            SETTINGS_EXECUTOR.execute(() -> {
                try {
                    if (load()) publishLoadedSettings();
                    else scheduleRetry();
                } finally {
                    finishLoad();
                }
            });
        } catch (RuntimeException exception) {
            LOAD_IN_FLIGHT.set(false);
            scheduleRetry();
        }
    }

    private static void scheduleReload() {
        if (remotePreferences == null) return;
        RELOAD_REQUESTED.set(true);
        if (!LOAD_IN_FLIGHT.compareAndSet(false, true)) return;
        try {
            SETTINGS_EXECUTOR.execute(() -> {
                try {
                    while (RELOAD_REQUESTED.getAndSet(false)) {
                        if (load()) publishLoadedSettings();
                        else scheduleRetry();
                    }
                } finally {
                    finishLoad();
                }
            });
        } catch (RuntimeException exception) {
            LOAD_IN_FLIGHT.set(false);
            scheduleRetry();
        }
    }

    private static void finishLoad() {
        LOAD_IN_FLIGHT.set(false);
        if (RELOAD_REQUESTED.get()) scheduleReload();
    }

    private static void publishLoadedSettings() {
        SETTINGS_LOADED.set(true);
        notifyLoaded();
        for (Runnable listener : CHANGE_LISTENERS) {
            try {
                listener.run();
            } catch (Throwable throwable) {
                Log.w(TAG, "Settings change listener failed", throwable);
            }
        }
        LOAD_FAILURES.set(0);
        NEXT_LOAD_UPTIME_MS.set(0L);
        LOAD_FAILURE_LOGGED.set(false);
    }

    private static void scheduleRetry() {
        int failures = Math.min(LOAD_FAILURES.incrementAndGet(), 5);
        long delayMs = Math.min(30_000L, 1_000L << failures);
        NEXT_LOAD_UPTIME_MS.set(SystemClock.uptimeMillis() + delayMs);
        if (LOAD_FAILURE_LOGGED.compareAndSet(false, true)) {
            Log.w(TAG, "Settings unavailable; retrying in background (" + lastLoadStatus + ")");
        }
    }

    private static boolean load() {
        try {
            SharedPreferences preferences = remotePreferences;
            if (preferences == null) {
                lastLoadStatus = "remote-unavailable";
                return false;
            }
            lastLoadStatus = "remote-preferences";
            Bundle values = preferencesToBundle(preferences);
            moduleHooksEnabled = values.getBoolean("module_hooks_enabled", true);
            gestureHandleEnabled = values.getBoolean("gesture_handle_enabled", false);
            gestureHandlePreset = GestureHandlePresets.fromStored(
                    values.getString("gesture_handle_preset"),
                    values.getBoolean("gesture_handle_module_preset", false));
            boolean newModuleDefaults = GestureHandlePresets.MODULE.equals(gestureHandlePreset)
                    && !values.containsKey("gesture_handle_app_modes");
            gestureHandleAppModes = GestureHandleRules.decode(
                    values.getString("gesture_handle_app_modes", ""));
            gestureHandleTouchReveal = values.getBoolean(
                    "gesture_handle_touch_reveal", newModuleDefaults);
            gestureHandleSwipeMotion = values.getBoolean(
                    "gesture_handle_swipe_motion", newModuleDefaults);
            gestureHandleTouchAreaDp = GestureHandleTouchArea.normalize(values.getFloat(
                    "gesture_handle_touch_area_dp", GestureHandleTouchArea.DEFAULT_DP));
            Set<String> scope = new HashSet<>();
            for (String name : values.getString("gesture_handle_scope_packages", "").split("\n")) {
                if (!name.isEmpty()) scope.add(name);
            }
            gestureHandleScopePackages = Collections.unmodifiableSet(scope);

            navigationGlassParameters = values.getString("navigation_glass_parameters", "");
            hyperGlassifyHiddenNavigationLift = Math.max(0f, Math.min(48f, values.getFloat(
                    "hyper_glassify_hidden_navigation_lift",
                    ModuleDefaultValues.HYPER_GLASSIFY_HIDDEN_NAVIGATION_LIFT)));

            douyinFloatingNavigationEnabled = values.getBoolean(
                    "douyin_floating_navigation_enabled",
                    ModuleDefaultValues.DOUYIN_FLOATING_NAVIGATION_ENABLED);
            douyinIdleAutoHideEnabled = values.getBoolean("douyin_idle_auto_hide_enabled", true);
            // Prefer the 3 s path if an older build left both on.
            douyinPinchClearEnabled = values.getBoolean("douyin_pinch_clear_enabled", false)
                    && !douyinIdleAutoHideEnabled;
            douyinCollapseDanmakuEnabled = values.getBoolean("douyin_collapse_danmaku_enabled", false);
            douyinVideoCropFillEnabled = values.getBoolean("douyin_video_crop_fill_enabled", false);
            douyinHideStatusBar = values.getBoolean("douyin_hide_status_bar", false);
            douyinDockWidthFraction = values.getFloat("douyin_dock_width_fraction", 1f);
            douyinLiteFloatingNavigationEnabled = values.getBoolean(
                    "douyin_lite_floating_navigation_enabled", false);
            String hidden = values.getString("dock_hidden_tabs", "");
            dockHiddenTabs = hidden == null ? "" : hidden;

            String token = values.getString("diagnostic_token", "");
            diagnosticToken = token == null ? "" : token;
            lastLoadStatus = "loaded";
            return true;
        } catch (Throwable throwable) {
            lastLoadStatus = "exception";
            Log.w(TAG, "Could not load module settings", throwable);
            return false;
        }
    }

    /** Normalizes remote preference types, which may not match the expected primitive. */
    private static Bundle preferencesToBundle(SharedPreferences preferences) {
        Bundle bundle = new Bundle();
        Map<String, ?> all = preferences.getAll();
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Boolean) bundle.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) bundle.putInt(key, (Integer) value);
            else if (value instanceof Long) bundle.putLong(key, (Long) value);
            else if (value instanceof Float) bundle.putFloat(key, (Float) value);
            else if (value instanceof String) bundle.putString(key, (String) value);
        }
        return bundle;
    }
}
