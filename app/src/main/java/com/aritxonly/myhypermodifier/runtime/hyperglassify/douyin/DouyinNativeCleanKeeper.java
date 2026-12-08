package com.aritxonly.myhypermodifier;

import android.util.Log;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * 连续清屏 through Douyin's own pinch continuous play (supplied 41.4.0). With
 * {@code PinchViewModel.k0} set, a swipe in pinch clean mode skips the slide dismiss and the next
 * page binds straight into the pinch panel; pinch-in, back and the close button still exit.
 * Douyin only sets it for collection / watch-later lists behind an experiment, so open the list
 * whitelist and run the enable step itself when the experiment is off for this account.
 */
final class DouyinNativeCleanKeeper {
    private static final String TAG = "MyHyperModifier";
    private static final String FEATURE = "抖音连续清屏（原生清屏连播）";
    private static final String PINCH_COMPONENT = "com.ss.android.ugc.aweme.pinch.component.PinchComponent";
    private static final String PINCH_VIEW_MODEL = "com.ss.android.ugc.aweme.pinch.vm.PinchViewModel";
    /** Obfuscated per release: static Lazy experiment value plus the (eventType, tabName) whitelist. */
    private static final String[] CONTINUOUS_SWITCH = {"X.06L5"}; // 41.4.0 (410401)
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();
    /** Depth inside the detail-page decision; forcing the whitelist there stops friend / related pages opening it. */
    private static final ThreadLocal<Integer> DETAIL_CHECK = ThreadLocal.withInitial(() -> 0);
    private static volatile boolean ready;
    /** PinchViewModel clean-mode LiveData last written value (any feed). */
    private static volatile boolean cleanActive;
    // Main thread only: both hooks run inside the clean-mode LiveData observer.
    private static boolean continuousRan;
    private static boolean reported;

    private DouyinNativeCleanKeeper() {}

    /** Every continuous-play anchor is hooked; Douyin keeps clean mode itself and the view walk stands down. */
    static boolean ready() {
        return ready;
    }

    /** True while Douyin's native pinch clean mode LiveData is on. */
    static boolean cleanActive() {
        return cleanActive;
    }

    static void install(XposedModule module, ClassLoader loader, String packageName) {
        if (!ModuleScopePackage.DOUYIN.equals(packageName) || !INSTALLED.compareAndSet(false, true)) return;
        try {
            Class<?> viewModel = Class.forName(PINCH_VIEW_MODEL, false, loader);
            installCleanState(module, viewModel);
            Method whitelist = findWhitelist(loader);
            if (whitelist == null) {
                HookDiagnostics.unavailable(packageName, FEATURE, "continuous-play switch not found; view walk kept");
                return;
            }
            Class<?> component = Class.forName(PINCH_COMPONENT, false, loader);
            Method stable = component.getDeclaredMethod("handleStableViewEvent", boolean.class);
            Method continuous = component.getDeclaredMethod("updatePinchContinuousPlay", boolean.class);
            Method neighbours = component.getDeclaredMethod("handlePreNextViewHolder", boolean.class);
            continuous.setAccessible(true);
            neighbours.setAccessible(true);
            hook(module, whitelist, "whitelist", chain ->
                    armed() && DETAIL_CHECK.get() == 0 ? Boolean.TRUE : chain.proceed());
            Method detail = detailPageCheck(viewModel);
            if (detail != null) hook(module, detail, "detail-page", chain -> {
                DETAIL_CHECK.set(DETAIL_CHECK.get() + 1);
                try {
                    return chain.proceed();
                } finally {
                    DETAIL_CHECK.set(DETAIL_CHECK.get() - 1);
                }
            });
            hook(module, continuous, "continuous", chain -> {
                continuousRan = true;
                return chain.proceed();
            });
            // Fires when PinchViewModel's clean-mode LiveData turns on or off.
            hook(module, stable, "stable", chain -> {
                boolean enter = (Boolean) chain.getArg(0);
                cleanActive = enter;
                if (!armed()) return chain.proceed();
                continuousRan = false;
                Object result = chain.proceed();
                if (!continuousRan)
                    runWithoutExperiment(chain.getThisObject(), enter, continuous, neighbours);
                return result;
            });
            // Callers of the private and static targets; keep compiled copies from inlining them.
            deoptimize(module, stable);
            deoptimize(module, continuous);
            ready = true;
            HookDiagnostics.available(packageName, FEATURE);
        } catch (Throwable error) {
            HookDiagnostics.failure(packageName, FEATURE, error);
        }
    }

    /** Track PinchViewModel clean-mode flag for status-bar-on-clear (41.4.0: {@code rG(Z)}). */
    private static void installCleanState(XposedModule module, Class<?> viewModel) {
        try {
            Method setClean = viewModel.getDeclaredMethod("rG", boolean.class);
            hook(module, setClean, "clean-state", chain -> {
                Object result = chain.proceed();
                cleanActive = (Boolean) chain.getArg(0);
                return result;
            });
            deoptimize(module, setClean);
        } catch (Throwable error) {
            Log.w(TAG, "Douyin clean-state tracker unavailable", error);
        }
    }

    private static boolean armed() {
        return ready && ModuleSettings.moduleHooksEnabled && ModuleSettings.douyinPinchClearEnabled;
    }

    private static void runWithoutExperiment(Object component, boolean enter, Method continuous, Method neighbours) {
        try {
            continuous.invoke(component, enter);
            // Its disable step hides neighbouring pages; without the experiment Douyin leaves them shown.
            if (!enter) neighbours.invoke(component, false);
            if (enter && !reported) {
                reported = true;
                Log.i(TAG, "Douyin native continuous clear enabled (experiment off)");
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(TAG, "Douyin native continuous clear step failed", error);
        }
    }

    private static Method findWhitelist(ClassLoader loader) {
        for (String name : CONTINUOUS_SWITCH) {
            Class<?> type;
            try {
                type = Class.forName(name, false, loader);
            } catch (ClassNotFoundException error) {
                continue;
            }
            boolean lazy = false;
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) && "kotlin.Lazy".equals(field.getType().getName())) lazy = true;
            }
            Method whitelist = null;
            int lists = 0;
            int values = 0;
            for (Method method : type.getDeclaredMethods()) {
                if (!Modifier.isStatic(method.getModifiers())) continue;
                Class<?>[] params = method.getParameterTypes();
                if (method.getReturnType() == boolean.class && params.length == 2 &&
                        params[0] == String.class && params[1] == String.class) {
                    whitelist = method;
                    lists++;
                } else if (method.getReturnType() == int.class && params.length == 0) {
                    values++;
                }
            }
            if (lazy && lists == 1 && values == 1) return whitelist;
        }
        return null;
    }

    /** {@code PinchViewModel} decision between in-feed pinch and the separate pinch detail page. */
    private static Method detailPageCheck(Class<?> viewModel) {
        Method found = null;
        for (Method method : viewModel.getDeclaredMethods()) {
            Class<?>[] params = method.getParameterTypes();
            if (method.getReturnType() != boolean.class || params.length != 4) continue;
            if (!"androidx.fragment.app.FragmentActivity".equals(params[0].getName()) ||
                    !"com.ss.android.ugc.aweme.feed.model.Aweme".equals(params[1].getName()) ||
                    params[2] != String.class || params[3] != String.class) continue;
            if (found != null) return null;
            found = method;
        }
        return found;
    }

    private static void deoptimize(XposedModule module, Method method) {
        try {
            module.deoptimize(method);
        } catch (Throwable ignored) {
        }
    }

    private static void hook(XposedModule module, Method method, String id, XposedInterface.Hooker hooker) {
        module.hook(method).setId("douyin-native-clean-" + id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(hooker);
    }
}
