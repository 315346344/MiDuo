package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import android.app.Activity;
import android.app.Dialog;
import android.app.Presentation;
import android.content.SharedPreferences;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.function.Consumer;

/** Outer-screen camera video injection hooks (ported from 18duo n7). */
public abstract class VideoHooks {
    public static final String[] CAMERAS = {
            "com.android.camera",
            "com.oplus.camera",
            "com.vivo.camera",
            "com.sec.android.app.camera",
            "com.motorola.camera3",
            "com.transsion.camera",
            "com.huawei.camera",
    };
    private static final long[] RETRY_DELAYS_MS = {0, 80, 200, 400, 800, 1500, 2500};

    private static volatile Handler mainHandler;
    private static volatile za cachedConfig;
    private static volatile SharedPreferences prefs;
    private static volatile SharedPreferences.OnSharedPreferenceChangeListener prefsListener;
    private static volatile boolean loggedDisabled;
    private static volatile ViewGroup touchDecor;

    public static void install(XposedInterface xposed, SharedPreferences sharedPreferences) {
        prefs = sharedPreferences;
        registerPrefsListener(sharedPreferences);
        hookPresentationConstructors(xposed);
        hookDialogAndPresentation(xposed);
        hookDialogTouch(xposed);
        hookActivityLifecycle(xposed);
        fq.f("外屏视频 hook 安装完成");
    }

    public static boolean isCameraPackage(String packageName) {
        if (packageName == null) {
            return false;
        }
        for (String camera : CAMERAS) {
            if (camera.equals(packageName)) {
                return true;
            }
        }
        return false;
    }

    private static Handler main() {
        Handler handler = mainHandler;
        if (handler != null) {
            return handler;
        }
        Handler created = new Handler(Looper.getMainLooper());
        mainHandler = created;
        return created;
    }

    private static void registerPrefsListener(SharedPreferences sharedPreferences) {
        if (sharedPreferences == null || prefsListener != null) {
            return;
        }
        try {
            SharedPreferences.OnSharedPreferenceChangeListener listener =
                    (ignored, key) -> {
                        cachedConfig = null;
                        loggedDisabled = false;
                        try {
                            if (!za.h(prefs).a) {
                                main().post(() -> {
                                    zh0.f(false, "配置关闭");
                                    lr.q();
                                });
                            }
                        } catch (Throwable ignoredErr) {
                        }
                    };
            sharedPreferences.registerOnSharedPreferenceChangeListener(listener);
            prefsListener = listener;
        } catch (Throwable th) {
            fq.g("外屏视频配置监听注册失败：" + th);
        }
    }

    private static void injectWhenReady(Presentation presentation, int attempt) {
        za config = config();
        if (!config.a) {
            if (!loggedDisabled) {
                loggedDisabled = true;
                fq.f("模块在配置里是关闭状态，不做注入");
            }
            return;
        }
        ViewGroup decor = decorOf(presentation);
        if (decor != null && decor.isAttachedToWindow()) {
            injectOverlay(presentation, decor, config);
            return;
        }
        if (attempt < RETRY_DELAYS_MS.length) {
            try {
                main().postDelayed(
                        () -> injectWhenReady(presentation, attempt + 1),
                        RETRY_DELAYS_MS[attempt]);
            } catch (Throwable th) {
                fq.g("postDelayed 失败：" + th);
            }
        }
    }

    private static void hidePreviewViews(View view, View keep) {
        if (view == keep) {
            return;
        }
        if ((view instanceof SurfaceView
                || view instanceof TextureView
                || view instanceof GLSurfaceView)
                && view.getVisibility() == View.VISIBLE) {
            view.setVisibility(View.INVISIBLE);
            fq.f("已隐藏取景视图 " + view.getClass().getSimpleName());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                hidePreviewViews(group.getChildAt(i), keep);
            }
        }
    }

    private static za config() {
        za existing = cachedConfig;
        if (existing != null) {
            return existing;
        }
        za loaded;
        try {
            loaded = za.h(prefs);
        } catch (Throwable th) {
            fq.d("读取配置失败，使用默认值", th);
            loaded = za.c();
        }
        cachedConfig = loaded;
        zh0.d(loaded);
        fq.f("配置 source=" + loaded.k
                + " enabled=" + loaded.a
                + " video=" + loaded.b
                + " mute=" + loaded.c
                + " fit=" + loaded.d
                + " placement=" + loaded.i);
        return loaded;
    }

    private static boolean forwardToggleTouch(Presentation presentation, MotionEvent event) {
        ViewGroup decor = decorOf(presentation);
        if (decor == null) {
            return false;
        }
        View toggle = decor.findViewWithTag("subscreen_video_toggle");
        if (toggle == null) {
            return false;
        }
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN) {
            if ((action != MotionEvent.ACTION_MOVE
                    && action != MotionEvent.ACTION_UP
                    && action != MotionEvent.ACTION_CANCEL)
                    || touchDecor != decor) {
                return false;
            }
            boolean handled = dispatchCopy(toggle, event);
            if (action != MotionEvent.ACTION_MOVE) {
                touchDecor = null;
            }
            return handled;
        }
        if (!hit(toggle, event)) {
            return false;
        }
        fq.f("按钮命中 DOWN (" + ((int) event.getX()) + "," + ((int) event.getY()) + ")");
        touchDecor = decor;
        return dispatchCopy(toggle, event);
    }

    private static ViewGroup decorOf(Presentation presentation) {
        if (presentation.getWindow() == null) {
            return null;
        }
        View decor = presentation.getWindow().getDecorView();
        return decor instanceof ViewGroup ? (ViewGroup) decor : null;
    }

    private static String dumpTree(View view, int depth, int[] counter) {
        if (depth > 3) {
            return "";
        }
        if (counter[0] > 36) {
            return "";
        }
        counter[0]++;
        StringBuilder sb = new StringBuilder("\n");
        for (int i = 0; i < depth; i++) {
            sb.append("  ");
        }
        sb.append(view.getClass().getSimpleName());
        if (view.getId() != View.NO_ID) {
            sb.append(" id=0x").append(Integer.toHexString(view.getId()));
        }
        sb.append(' ').append(view.getWidth()).append('x').append(view.getHeight())
                .append(" vis=").append(view.getVisibility());
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                sb.append(dumpTree(group.getChildAt(i), depth + 1, counter));
            }
        }
        return sb.toString();
    }

    private static boolean dispatchCopy(View view, MotionEvent event) {
        MotionEvent copy = MotionEvent.obtain(event);
        try {
            return view.dispatchTouchEvent(copy);
        } catch (Throwable th) {
            fq.g("转发触摸给按钮失败：" + th);
            return false;
        } finally {
            copy.recycle();
        }
    }

    private static int displayIdOf(Activity activity) {
        try {
            return activity.getWindowManager().getDefaultDisplay().getDisplayId();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean hit(View view, MotionEvent event) {
        return event.getX() >= view.getLeft()
                && event.getX() <= view.getRight()
                && event.getY() >= view.getTop()
                && event.getY() <= view.getBottom();
    }

    private static void hookActivityLifecycle(XposedInterface xposed) {
        hookMethod(xposed, Activity.class, "onResume", "Activity.onResume", new Class[0], obj -> {
            if (!(obj instanceof Activity)) {
                return;
            }
            Activity activity = (Activity) obj;
            za config = config();
            if (!config.a || !config.h || "outer".equals(config.i)) {
                main().post(lr::q);
            } else if (displayIdOf(activity) == 0) {
                main().post(() -> {
                    try {
                        lr.z(activity);
                    } catch (Throwable th) {
                        fq.d("显示内屏按钮失败", th);
                    }
                });
            }
        });
        hookMethod(xposed, Activity.class, "onStop", "Activity.onStop", new Class[0], obj -> {
            if (obj instanceof Activity && displayIdOf((Activity) obj) == 0) {
                main().post(lr::q);
            }
        });
    }

    private static void hookExecutable(
            XposedInterface xposed,
            Executable executable,
            String label,
            Consumer<Object> after) {
        try {
            xposed.hook(executable).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    after.accept(chain.getThisObject());
                    return result;
                } catch (Throwable th) {
                    fq.d("注入失败（" + label + "）", th);
                    return result;
                }
            });
        } catch (Throwable th) {
            fq.g("hook 跳过（" + label + "）：" + th);
        }
    }

    private static void hookMethod(
            XposedInterface xposed,
            Class<?> cls,
            String name,
            String label,
            Class<?>[] params,
            Consumer<Object> after) {
        try {
            Method method = cls.getDeclaredMethod(name, params);
            method.setAccessible(true);
            hookExecutable(xposed, method, label, after);
        } catch (Throwable th) {
            fq.g(label + " hook 跳过：" + th);
        }
    }

    private static void hookDialogAndPresentation(XposedInterface xposed) {
        hookMethod(xposed, Dialog.class, "show", "Dialog.show", new Class[0], obj -> {
            if (obj instanceof Presentation) {
                injectWhenReady((Presentation) obj, 0);
            }
        });
        hookMethod(xposed, Presentation.class, "onStart", "Presentation.onStart", new Class[0],
                obj -> {
                    if (obj instanceof Presentation) {
                        injectWhenReady((Presentation) obj, 0);
                    }
                });
    }

    private static void hookDialogTouch(XposedInterface xposed) {
        try {
            Method method = Dialog.class.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
            method.setAccessible(true);
            xposed.hook(method).intercept(chain -> {
                Object self = chain.getThisObject();
                if (!(self instanceof Presentation)) {
                    return chain.proceed();
                }
                Object arg = chain.getArg(0);
                if (!(arg instanceof MotionEvent)) {
                    return chain.proceed();
                }
                try {
                    if (forwardToggleTouch((Presentation) self, (MotionEvent) arg)) {
                        return Boolean.TRUE;
                    }
                } catch (Throwable th) {
                    fq.g("转发触摸给按钮失败：" + th);
                }
                return chain.proceed();
            });
        } catch (Throwable th) {
            fq.g("Dialog.dispatchTouchEvent hook 跳过：" + th);
        }
    }

    private static void hookPresentationConstructors(XposedInterface xposed) {
        for (Constructor<?> constructor : Presentation.class.getDeclaredConstructors()) {
            hookExecutable(xposed, constructor, "Presentation 构造", obj -> {
                if (obj instanceof Presentation) {
                    fq.f("Presentation 构造：" + obj.getClass().getName());
                    injectWhenReady((Presentation) obj, 0);
                }
            });
        }
    }

    private static void injectOverlay(Presentation presentation, ViewGroup decor, za config) {
        if (decor.findViewWithTag("subscreen_video_overlay") != null) {
            return;
        }
        int displayId = -1;
        try {
            Display display = presentation.getDisplay();
            if (display != null) {
                displayId = display.getDisplayId();
            }
        } catch (Throwable ignored) {
        }
        if (displayId == 0) {
            fq.f("跳过默认屏上的 Presentation（displayId=" + displayId + "）");
            return;
        }
        if (config.f > 0 && displayId != config.f) {
            fq.f("displayId=" + displayId + " 不在目标范围（target=" + config.f + "）");
            return;
        }
        try {
            f20 overlay = new f20(decor, config, displayId);
            overlay.e();
            if (config.g) {
                hidePreviewViews(decor, overlay.d);
            }
            fq.f("已在 displayId=" + displayId
                    + " 注入外屏视图（decor=" + decor.getClass().getSimpleName()
                    + ", children=" + decor.getChildCount() + "）");
            fq.f("view tree:" + dumpTree(decor, 0, new int[]{0}));
        } catch (Throwable th) {
            fq.d("注入失败", th);
        }
    }
}
