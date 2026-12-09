package com.aritxonly.myhypermodifier;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** Main-process-only lifecycle and app-owned tab input hooks for Douyin and Douyin Lite. */
final class DouyinHooks {
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();
    // Main-thread lifecycle/touch state only; never retain an Activity through a static value.
    private static final Set<Activity> CREATED = Collections.newSetFromMap(new WeakHashMap<>());
    private DouyinHooks() {}

    static void install(XposedModule module, ClassLoader loader, String packageName) {
        if (!INSTALLED.compareAndSet(false, true)) return;
        DouyinTargetPolicy.configure(packageName);
        DouyinNativeCleanKeeper.install(module, loader, packageName);
        try {
            Class<?> main = Class.forName("com.ss.android.ugc.aweme.main.MainActivity", false, loader);
            installChatVisibility(module, loader, main);
            installCollectionClearance(module, loader);
            hook(module, main.getDeclaredMethod("onCreate", Bundle.class), "create", chain -> {
                Activity activity = (Activity) chain.getThisObject();
                // AppCompat must create its own content/sub-decor first. Reading window.decorView
                // before this call forces framework decor installation ahead of its factory.
                Object result = chain.proceed();
                CREATED.add(activity);
                DouyinFloatingNavigation.attach(activity);
                return result;
            });
            hook(module, main.getDeclaredMethod("onResume"), "resume", chain -> {
                Object result = chain.proceed();
                Activity activity = (Activity) chain.getThisObject();
                if (CREATED.contains(activity)) DouyinFloatingNavigation.attach(activity);
                return result;
            });
            hook(module, main.getDeclaredMethod("onPause"), "pause", chain -> {
                Activity activity = (Activity) chain.getThisObject();
                if (CREATED.contains(activity)) DouyinFloatingNavigation.pause(activity);
                return chain.proceed();
            });
            hook(module, main.getDeclaredMethod("onDestroy"), "destroy", chain -> {
                Activity activity = (Activity) chain.getThisObject();
                if (CREATED.remove(activity)) DouyinFloatingNavigation.dispose(activity);
                return chain.proceed();
            });
            hook(module, main.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class), "touch", chain -> {
                // Observe before Douyin handles the event. Native clear can CANCEL the gesture
                // afterward, which would erase POINTER_UP and break continuous clear detection.
                Activity activity = (Activity) chain.getThisObject();
                if (CREATED.contains(activity)) {
                    DouyinFloatingNavigation.onTouchEvent(activity, (MotionEvent) chain.getArg(0));
                }
                return chain.proceed();
            });
            hook(module, main.getDeclaredMethod("onWindowFocusChanged", boolean.class), "focus", chain -> {
                Object result = chain.proceed();
                Activity activity = (Activity) chain.getThisObject();
                if (CREATED.contains(activity)) DouyinFloatingNavigation.focus(activity, (boolean) chain.getArg(0));
                return result;
            });
            try { installChromePin(module); }
            catch (Throwable error) { module.log(Log.WARN, "MyHyperModifier", "Douyin chrome pin unavailable", error); }
            // Floating dock immersion is gone; do not install WindowGuard leftovers.
            try { DouyinPlayerTextureHooks.install(module, loader); }
            catch (Throwable error) { module.log(Log.WARN, "MyHyperModifier", "Douyin player texture unavailable", error); }
            try { DouyinImageCropHooks.install(module); }
            catch (Throwable error) { module.log(Log.WARN, "MyHyperModifier", "Douyin image crop unavailable", error); }
            try { DouyinVideoPositionHooks.install(module, loader); }
            catch (Throwable error) { module.log(Log.WARN, "MyHyperModifier", "Douyin video position unavailable", error); }
            Class<?> space = Class.forName("com.ss.android.ugc.aweme.feed.ui.bottom.BottomSpace", false, loader);
            for (java.lang.reflect.Constructor<?> constructor : space.getDeclaredConstructors()) {
                module.hook(constructor).setId("douyin-feed-space-" + constructor.getParameterCount())
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                            Object result = chain.proceed();
                            // Register before inflation supplies LayoutParams / the first measure.
                            // This path never touches Decor or the AppCompat content hierarchy.
                            DouyinFeedExpansion.registerSpacer((View) chain.getThisObject());
                            return result;
                        });
            }
            hook(module, space.getDeclaredMethod("LIZIZ", int.class, String.class), "feed-space-visibility", chain -> {
                int requested = (int) chain.getArg(0);
                int effective = DouyinFeedExpansion.nativeVisibility((View) chain.getThisObject(), requested);
                if (effective == requested) return chain.proceed();
                return chain.proceed(new Object[] {effective, chain.getArg(1)});
            });
            for (String viewClass : new String[] {
                    "com.ss.android.ugc.aweme.ad.feed.VideoViewHolderRootView",
                    "com.ss.android.ugc.aweme.o.seekbar.DProSeekBar",
                    "com.ss.android.ugc.aweme.feed.widget.LineProgressBar",
                    "com.ss.android.ugc.aweme.feed.ui.seekbar.CustomizedUISeekBar"}) {
                Class<?> page = Class.forName(viewClass, false, loader);
                for (java.lang.reflect.Constructor<?> constructor : page.getDeclaredConstructors()) {
                    module.hook(constructor).setId("douyin-feed-controls-" + viewClass + constructor.getParameterCount())
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                                Object result = chain.proceed();
                                if (DouyinTargetPolicy.enabled())
                                    DouyinFloatingNavigation.onFeedPageCreated((View) chain.getThisObject());
                                return result;
                            });
                }
            }
            try { installNativeBarTouch(module, loader); }
            catch (Throwable error) {
                module.log(Log.WARN, "MyHyperModifier", "Douyin native bar touch unavailable", error);
            }
        } catch (Throwable error) {
            module.log(Log.ERROR, "MyHyperModifier", "Could not install Douyin navigation", error);
            HookDiagnostics.failure(packageName, "抖音柔光底栏", error);
        }
    }

    /**
     * Mute native bottom-tab input while the floating bar replaces it. Prefer stable types
     * ({@code MainBottomTabContainer} + {@code BottomTab}'s FrameLayout superclass); fall back to
     * the 40.7.0 obfuscated child ({@code X.0gnN}) when those are missing.
     */
    private static void installNativeBarTouch(XposedModule module, ClassLoader loader)
            throws ReflectiveOperationException {
        XposedInterface.Hooker block = chain -> {
            if (!CREATED.isEmpty() && DouyinFloatingNavigation.blocksNativeInput((View) chain.getThisObject()))
                return true;
            return chain.proceed();
        };
        int hooked = 0;
        try {
            Class<?> container = Class.forName(
                    "com.ss.android.ugc.aweme.homepage.tab.bottom.ui.tabbar.container.MainBottomTabContainer",
                    false, loader);
            hook(module, nativeTouchMethod(container), "native-bar-container", block);
            hooked++;
        } catch (ReflectiveOperationException ignored) {
        }
        try {
            Class<?> tab = Class.forName(
                    "com.ss.android.ugc.aweme.homepage.tab.ui.bottom.BottomTab", false, loader);
            Class<?> base = tab.getSuperclass();
            if (base != null && View.class.isAssignableFrom(base) && base != View.class &&
                    base != android.widget.FrameLayout.class) {
                hook(module, nativeTouchMethod(base), "native-bar-tab", block);
                hooked++;
            }
        } catch (ReflectiveOperationException ignored) {
        }
        if (hooked > 0) return;
        Class<?> legacy = Class.forName("X.0gnN", false, loader);
        hook(module, nativeTouchMethod(legacy), "native-bar-touch", block);
    }

    private static void installChatVisibility(XposedModule module, ClassLoader loader, Class<?> main) {
        try {
            Class<?> chat = Class.forName("com.ss.android.ugc.aweme.im.business.chat.root.RipsChatRoomFullScreenFragment", false, loader);
            Method getActivity = chat.getMethod("getActivity");
            hook(module, chat.getDeclaredMethod("onViewCreated", View.class, Bundle.class), "chat-view", chain -> {
                Object result = chain.proceed();
                Object owner = getActivity.invoke(chain.getThisObject());
                if (main.isInstance(owner))
                    DouyinFloatingNavigation.onChatViewCreated((Activity) owner, (View) chain.getArg(0));
                return result;
            });
        } catch (ReflectiveOperationException error) {
            module.log(Log.WARN, "MyHyperModifier", "Douyin chat visibility unavailable; follow native bar state", error);
        }
    }

    private static void installCollectionClearance(XposedModule module, ClassLoader loader) {
        try {
            XposedInterface.Hooker created = chain -> {
                Object result = chain.proceed();
                if (result instanceof View) DouyinFloatingNavigation.onCollectionCreated((View) result);
                return result;
            };
            Class<?> mix = Class.forName("com.ss.android.ugc.aweme.feed.quick.uimodule.FeedBottomMixModule", false, loader);
            hook(module, mix.getDeclaredMethod("onCreateView", android.content.Context.class, android.view.ViewGroup.class),
                    "collection-view", created);
            Class<?> flux = Class.forName("com.ss.android.ugc.aweme.flux.register.bottom.bar.FeedBottomMixComponentRegister", false, loader);
            hook(module, collectionFluxMethod(flux), "collection-flux-view", created);
        } catch (ReflectiveOperationException error) {
            module.log(Log.WARN, "MyHyperModifier", "Douyin collection anchor unavailable; follow native footer", error);
        }
    }

    private static Method collectionFluxMethod(Class<?> type) throws NoSuchMethodException {
        // Avoid feeding the app's non-Java obfuscated parameter name to Lint's type parser.
        // This metadata search runs once at installation, never during creation/layout/drawing.
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals("LJIIIIZZ") && method.getParameterCount() == 3 &&
                    method.getReturnType() == View.class) return method;
        }
        throw new NoSuchMethodException("Douyin collection view factory");
    }

    // Prefer a declared override; MainBottomTabContainer / BottomTab base use onTouchEvent.
    private static Method nativeTouchMethod(Class<?> bar) throws NoSuchMethodException {
        try {
            return bar.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
        } catch (NoSuchMethodException ignored) {
            return bar.getDeclaredMethod("onTouchEvent", MotionEvent.class);
        }
    }

    /**
     * Douyin sets controls VISIBLE again after our pass. Pin the flag write itself.
     * Alpha is never pinned: a surface under a parent with alpha 0 composites as black.
     */
    private static void installChromePin(XposedModule module) throws NoSuchMethodException {
        Method setFlags = View.class.getDeclaredMethod("setFlags", int.class, int.class);
        module.hook(setFlags).setId("douyin-chrome-visibility")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (!DouyinPlaybackChrome.holdHidden) return chain.proceed();
                    int flags = (int) chain.getArg(0);
                    int mask = (int) chain.getArg(1);
                    int pinned = DouyinPlaybackChrome.pinnedFlags((View) chain.getThisObject(), flags, mask);
                    if (pinned == flags) return chain.proceed();
                    return chain.proceed(new Object[] {pinned, mask});
                });
    }

    private static void hook(XposedModule module, Method method, String id, XposedInterface.Hooker hooker) {
        module.hook(method).setId("douyin-floating-navigation-" + id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(hooker);
    }
}
