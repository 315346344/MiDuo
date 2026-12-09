package com.aritxonly.myhypermodifier;

import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.util.Log;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Shared hooks for 「视频位置优化」and 「仅裁切四周全缺」(mutually exclusive with each other and
 * crop-fill):
 * <ul>
 *   <li>Four-side letterbox: slot cover transform; if the view is smaller than the window on both
 *       axes, min-scale until one axis touches (classifies as portrait or landscape).</li>
 *   <li>Position optimize only: remaining portrait pillarbox → left-align, empty right;
 *       landscape stays native.</li>
 *   <li>Four-side-only: skip non-four-side videos entirely (leave native, no left-align).</li>
 * </ul>
 */
final class DouyinVideoPositionHooks {
    private static final String TAG = "MiDuo-Pos";
    private static final Set<TextureView> TEXTURES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<TextureView> LISTENED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<SurfaceView> SURFACES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<SurfaceView> SURFACE_LISTENED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final WeakHashMap<SurfaceTexture, int[]> BUFFER_SIZES = new WeakHashMap<>();
    private static final WeakHashMap<View, Float> PINNED_TX = new WeakHashMap<>();
    private static final WeakHashMap<View, Float> PINNED_SCALE = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> APPLYING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final AtomicLong LAST_DIAG_MS = new AtomicLong();
    private static final String[] FACTORIES = {
            "X.11D1",
            "X.0Esm",
            "X.0GO1",
    };

    private DouyinVideoPositionHooks() {}

    static void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        module.hook(View.class.getDeclaredMethod("setTranslationX", float.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object self = chain.getThisObject();
                    if (self instanceof View && armed() && !Boolean.TRUE.equals(APPLYING.get())) {
                        Float pinned = PINNED_TX.get(self);
                        if (pinned != null && Math.abs((Float) chain.getArg(0) - pinned) > 1f)
                            return chain.proceed(new Object[] {pinned});
                    }
                    return chain.proceed();
                });
        module.hook(View.class.getDeclaredMethod("setScaleX", float.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object self = chain.getThisObject();
                    if (self instanceof View && armed() && !Boolean.TRUE.equals(APPLYING.get())) {
                        Float pinned = PINNED_SCALE.get(self);
                        float want = (Float) chain.getArg(0);
                        if (pinned != null && pinned > 1.02f && Math.abs(want - pinned) > 0.02f)
                            return chain.proceed(new Object[] {pinned});
                    }
                    return chain.proceed();
                });
        module.hook(View.class.getDeclaredMethod("setScaleY", float.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object self = chain.getThisObject();
                    if (self instanceof View && armed() && !Boolean.TRUE.equals(APPLYING.get())) {
                        Float pinned = PINNED_SCALE.get(self);
                        float want = (Float) chain.getArg(0);
                        if (pinned != null && pinned > 1.02f && Math.abs(want - pinned) > 0.02f)
                            return chain.proceed(new Object[] {pinned});
                    }
                    return chain.proceed();
                });
        module.hook(TextureView.class.getDeclaredMethod("updateLayer"))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    TextureView texture = (TextureView) chain.getThisObject();
                    if (TEXTURES.contains(texture) && !Boolean.TRUE.equals(APPLYING.get()))
                        schedule(texture, "frame");
                    return result;
                });
        module.hook(TextureView.class.getDeclaredMethod("setTransform", Matrix.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    TextureView texture = (TextureView) chain.getThisObject();
                    if (!armed() || !TEXTURES.contains(texture) || Boolean.TRUE.equals(APPLYING.get()))
                        return chain.proceed();
                    if (fourSideMode() && !isFourSideCase(texture)) return chain.proceed();
                    Matrix cover = coverTransform(texture);
                    if (cover == null) return chain.proceed();
                    APPLYING.set(Boolean.TRUE);
                    try {
                        return chain.proceed(new Object[] {cover});
                    } finally {
                        APPLYING.set(Boolean.FALSE);
                    }
                });
        module.hook(SurfaceTexture.class.getDeclaredMethod("setDefaultBufferSize", int.class, int.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    int width = (Integer) chain.getArg(0);
                    int height = (Integer) chain.getArg(1);
                    Object result = chain.proceed();
                    if (width > 2 && height > 2) {
                        SurfaceTexture surface = (SurfaceTexture) chain.getThisObject();
                        BUFFER_SIZES.put(surface, new int[] {width, height});
                        for (TextureView texture : TEXTURES) {
                            if (texture.getSurfaceTexture() == surface)
                                schedule(texture, "buffer");
                        }
                    }
                    return result;
                });
        try {
            Class<?> keep = Class.forName(
                    "com.ss.android.ugc.playerkit.videoview.KeepSurfaceTextureView", false, loader);
            for (Constructor<?> constructor : keep.getDeclaredConstructors()) {
                module.hook(constructor).setId("douyin-pos-keep-" + constructor.getParameterCount())
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                            Object result = chain.proceed();
                            if (result instanceof TextureView)
                                trackTexture((TextureView) result, "keep-ctor");
                            return result;
                        });
            }
        } catch (ClassNotFoundException ignored) {
        }
        for (Constructor<?> constructor : TextureView.class.getDeclaredConstructors()) {
            module.hook(constructor).setId("douyin-pos-tv-" + constructor.getParameterCount())
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object result = chain.proceed();
                        if (result instanceof TextureView)
                            trackTexture((TextureView) result, "tv-ctor");
                        return result;
                    });
        }
        for (Constructor<?> constructor : SurfaceView.class.getDeclaredConstructors()) {
            module.hook(constructor).setId("douyin-pos-sv-" + constructor.getParameterCount())
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object result = chain.proceed();
                        if (result instanceof SurfaceView)
                            trackSurface((SurfaceView) result, "sv-ctor");
                        return result;
                    });
        }
        try {
            Class<?> feed = Class.forName("com.ss.android.ugc.aweme.feed.ui.FeedVideoPlayerView", false, loader);
            Method videoView = feed.getMethod("getVideoView");
            module.hook(feed.getDeclaredMethod("LJJIJIIJIL"))
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object result = chain.proceed();
                        if (DouyinTargetPolicy.enabled())
                            trackPlayer(chain.getThisObject(), videoView, "feed-init");
                        return result;
                    });
            Method create = findFactory(loader);
            if (create != null) {
                Method output = create.getDeclaringClass().getMethod("getView");
                module.hook(create).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    Object view = result == null ? null : output.invoke(result);
                    if (view instanceof TextureView)
                        trackTexture((TextureView) view, "factory");
                    return result;
                });
            }
        } catch (ReflectiveOperationException ignored) {
        }
        Log.w(TAG, "position/four-side hooks installed pos="
                + ModuleSettings.douyinVideoPositionOptimizeEnabled
                + " fourSide=" + ModuleSettings.douyinVideoFourSideCropEnabled);
    }

    private static boolean armed() {
        return (ModuleSettings.douyinVideoPositionOptimizeEnabled
                || ModuleSettings.douyinVideoFourSideCropEnabled)
                && !ModuleSettings.douyinVideoCropFillEnabled
                && DouyinTargetPolicy.enabled();
    }

    private static boolean fourSideMode() {
        return ModuleSettings.douyinVideoFourSideCropEnabled
                && !ModuleSettings.douyinVideoPositionOptimizeEnabled
                && !ModuleSettings.douyinVideoCropFillEnabled
                && DouyinTargetPolicy.enabled();
    }

    /** Outer margins on both axes, or one outer margin plus inner letterbox (looks four-sided). */
    private static boolean isFourSideCase(TextureView texture) {
        int texW = texture.getWidth();
        int texH = texture.getHeight();
        if (texW < 2 || texH < 2) return false;
        View root = texture.getRootView();
        if (root == null || root.getWidth() < 2 || root.getHeight() < 2) return false;
        boolean outerL = texW < root.getWidth() - 8;
        boolean outerT = texH < root.getHeight() - 8;
        if (outerL && outerT) return true;
        return (outerL || outerT) && coverTransform(texture) != null;
    }

    private static boolean isFourSideCase(SurfaceView surface) {
        int w = surface.getWidth();
        int h = surface.getHeight();
        if (w < 2 || h < 2) return false;
        View root = surface.getRootView();
        if (root == null || root.getWidth() < 2 || root.getHeight() < 2) return false;
        return w < root.getWidth() - 8 && h < root.getHeight() - 8;
    }

    private static void trackPlayer(Object player, Method videoView, String why) {
        try {
            Object view = videoView.invoke(player);
            if (view instanceof TextureView)
                trackTexture((TextureView) view, why);
            else if (view instanceof View) {
                TextureView nested = findTexture((View) view, 0);
                if (nested != null) trackTexture(nested, why + "-nested");
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    private static TextureView findTexture(View view, int depth) {
        if (view instanceof TextureView) return (TextureView) view;
        if (!(view instanceof ViewGroup) || depth > 6) return null;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            TextureView found = findTexture(group.getChildAt(i), depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    private static void trackTexture(TextureView texture, String why) {
        TEXTURES.add(texture);
        if (LISTENED.add(texture)) {
            texture.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View view) {
                    TEXTURES.add((TextureView) view);
                    schedule((TextureView) view, "attach");
                }
                public void onViewDetachedFromWindow(View view) {
                    TEXTURES.remove((TextureView) view);
                    resetView(view);
                }
            });
            texture.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l == or - ol && b - t == ob - ot) return;
                schedule((TextureView) v, "layout");
            });
            diag("track-tv " + why + " " + texture.getWidth() + "x" + texture.getHeight());
        }
        schedule(texture, why);
    }

    private static void trackSurface(SurfaceView surface, String why) {
        SURFACES.add(surface);
        if (SURFACE_LISTENED.add(surface)) {
            surface.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View view) {
                    SURFACES.add((SurfaceView) view);
                    scheduleSurface((SurfaceView) view, "attach");
                }
                public void onViewDetachedFromWindow(View view) {
                    SURFACES.remove((SurfaceView) view);
                    resetView(view);
                }
            });
            surface.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l == or - ol && b - t == ob - ot) return;
                scheduleSurface((SurfaceView) v, "layout");
            });
            diag("track-sv " + why + " " + surface.getWidth() + "x" + surface.getHeight());
        }
        scheduleSurface(surface, why);
    }

    private static void schedule(TextureView texture, String why) {
        if (!TEXTURES.contains(texture) || Boolean.TRUE.equals(APPLYING.get())) return;
        Runnable task = () -> {
            if (!TEXTURES.contains(texture) || Boolean.TRUE.equals(APPLYING.get())) return;
            APPLYING.set(Boolean.TRUE);
            try {
                applyTexture(texture, why);
            } finally {
                APPLYING.set(Boolean.FALSE);
            }
        };
        if (texture.isAttachedToWindow()) texture.post(task);
        else task.run();
    }

    private static void scheduleSurface(SurfaceView surface, String why) {
        if (!SURFACES.contains(surface) || Boolean.TRUE.equals(APPLYING.get())) return;
        Runnable task = () -> {
            if (!SURFACES.contains(surface) || Boolean.TRUE.equals(APPLYING.get())) return;
            APPLYING.set(Boolean.TRUE);
            try {
                applySurface(surface, why);
            } finally {
                APPLYING.set(Boolean.FALSE);
            }
        };
        if (surface.isAttachedToWindow()) surface.post(task);
        else task.run();
    }

    private static void applyTexture(TextureView texture, String why) {
        if (!armed()) {
            resetView(texture);
            return;
        }
        if (!looksLikeMedia(texture)) return;
        int texW = texture.getWidth();
        int texH = texture.getHeight();
        if (texW < 2 || texH < 2) return;

        View root = texture.getRootView();
        if (root == null || root.getWidth() < 2 || root.getHeight() < 2) return;
        int winW = root.getWidth();
        int winH = root.getHeight();

        Matrix cover = coverTransform(texture);
        boolean fourSideOnly = fourSideMode();
        if (fourSideOnly) {
            boolean outerL = texW < winW - 8;
            boolean outerT = texH < winH - 8;
            boolean fourSide = (outerL && outerT) || ((outerL || outerT) && cover != null);
            if (!fourSide) {
                resetView(texture);
                diag("4side " + why + " skip-native tex=" + texW + "x" + texH);
                return;
            }
        }

        // Step 1: fill slot when buffer is letterboxed inside the TextureView.
        boolean filledSlot = false;
        if (cover != null) {
            texture.setTransform(cover);
            filledSlot = true;
        }

        // Step 2: view smaller than window on both axes → grow until one axis touches.
        float grow = 1f;
        if (texW < winW - 8 && texH < winH - 8) {
            grow = Math.min(winW / (float) texW, winH / (float) texH);
            if (grow > 1.02f) {
                texture.setPivotX(0f);
                texture.setPivotY(texH / 2f);
                PINNED_SCALE.put(texture, grow);
                if (Math.abs(texture.getScaleX() - grow) > 0.01f) texture.setScaleX(grow);
                if (Math.abs(texture.getScaleY() - grow) > 0.01f) texture.setScaleY(grow);
            }
        } else {
            PINNED_SCALE.remove(texture);
            if (texture.getScaleX() != 1f) texture.setScaleX(1f);
            if (texture.getScaleY() != 1f) texture.setScaleY(1f);
        }

        if (fourSideOnly) {
            clearTranslation(texture);
            diag("4side " + why + " tex=" + texW + "x" + texH
                    + " grow=" + grow + " filledSlot=" + filledSlot);
            return;
        }

        float visualW = texW * texture.getScaleX();
        // Position mode: portrait still narrower → left-align, empty right.
        if (visualW < winW - 8) {
            leftAlign(texture);
            diag("pos " + why + " portrait-left tex=" + texW + "x" + texH
                    + " grow=" + grow + " filledSlot=" + filledSlot
                    + " tx=" + texture.getTranslationX());
        } else {
            clearTranslation(texture);
            diag("pos " + why + " landscape-or-full tex=" + texW + "x" + texH
                    + " grow=" + grow + " filledSlot=" + filledSlot);
        }
    }

    private static void applySurface(SurfaceView surface, String why) {
        if (!armed()) {
            resetView(surface);
            return;
        }
        if (!looksLikeMedia(surface)) return;
        int w = surface.getWidth();
        int h = surface.getHeight();
        if (w < 2 || h < 2) return;
        View root = surface.getRootView();
        if (root == null || root.getWidth() < 2 || root.getHeight() < 2) return;
        int winW = root.getWidth();
        int winH = root.getHeight();

        boolean fourSideOnly = fourSideMode();
        if (fourSideOnly && !isFourSideCase(surface)) {
            resetView(surface);
            diag("4side-sv " + why + " skip-native sv=" + w + "x" + h);
            return;
        }

        float grow = 1f;
        if (w < winW - 8 && h < winH - 8) {
            grow = Math.min(winW / (float) w, winH / (float) h);
            if (grow > 1.02f) {
                surface.setPivotX(0f);
                surface.setPivotY(h / 2f);
                PINNED_SCALE.put(surface, grow);
                if (Math.abs(surface.getScaleX() - grow) > 0.01f) surface.setScaleX(grow);
                if (Math.abs(surface.getScaleY() - grow) > 0.01f) surface.setScaleY(grow);
            }
        } else {
            PINNED_SCALE.remove(surface);
            if (surface.getScaleX() != 1f) surface.setScaleX(1f);
            if (surface.getScaleY() != 1f) surface.setScaleY(1f);
        }

        if (fourSideOnly) {
            clearTranslation(surface);
            diag("4side-sv " + why + " sv=" + w + "x" + h + " grow=" + grow);
            return;
        }

        float visualW = w * surface.getScaleX();
        if (visualW < winW - 8) {
            leftAlign(surface);
            diag("pos-sv " + why + " portrait-left sv=" + w + "x" + h
                    + " grow=" + grow + " tx=" + surface.getTranslationX());
        } else {
            clearTranslation(surface);
            diag("pos-sv " + why + " landscape-or-full sv=" + w + "x" + h + " grow=" + grow);
        }
    }

    private static void leftAlign(View media) {
        View root = media.getRootView();
        if (root == null) return;
        int[] loc = new int[2];
        int[] rootLoc = new int[2];
        media.getLocationInWindow(loc);
        root.getLocationInWindow(rootLoc);
        float delta = rootLoc[0] - loc[0];
        if (Math.abs(delta) < 1f) {
            PINNED_TX.put(media, media.getTranslationX());
            return;
        }
        float next = media.getTranslationX() + delta;
        PINNED_TX.put(media, next);
        media.setTranslationX(next);
    }

    private static void clearTranslation(View media) {
        PINNED_TX.remove(media);
        if (media.getTranslationX() != 0f) media.setTranslationX(0f);
    }

    private static void resetView(View media) {
        PINNED_TX.remove(media);
        PINNED_SCALE.remove(media);
        if (media.getTranslationX() != 0f) media.setTranslationX(0f);
        if (media.getScaleX() != 1f) media.setScaleX(1f);
        if (media.getScaleY() != 1f) media.setScaleY(1f);
    }

    private static Matrix coverTransform(TextureView texture) {
        int texW = texture.getWidth();
        int texH = texture.getHeight();
        if (texW < 2 || texH < 2) return null;
        int[] buffer = bufferSize(texture.getSurfaceTexture());
        if (buffer == null) return null;
        float scale = Math.max(texW / (float) buffer[0], texH / (float) buffer[1]);
        float sx = buffer[0] * scale / texW;
        float sy = buffer[1] * scale / texH;
        if (Math.abs(sx - 1f) < 0.02f && Math.abs(sy - 1f) < 0.02f) return null;
        Matrix matrix = new Matrix();
        matrix.setScale(sx, sy, texW / 2f, texH / 2f);
        return matrix;
    }

    private static int[] bufferSize(SurfaceTexture surface) {
        if (surface == null) return null;
        int[] cached = BUFFER_SIZES.get(surface);
        if (cached != null && cached[0] > 2 && cached[1] > 2) return cached;
        try {
            java.lang.reflect.Field width = SurfaceTexture.class.getDeclaredField("mDefaultBufferWidth");
            java.lang.reflect.Field height = SurfaceTexture.class.getDeclaredField("mDefaultBufferHeight");
            width.setAccessible(true);
            height.setAccessible(true);
            int w = width.getInt(surface);
            int h = height.getInt(surface);
            if (w > 2 && h > 2) {
                int[] size = new int[] {w, h};
                BUFFER_SIZES.put(surface, size);
                return size;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return null;
    }

    private static boolean looksLikeMedia(View view) {
        int w = view.getWidth();
        int h = view.getHeight();
        if (w < 2 || h < 2) return true;
        if (w < 64 || h < 64) return false;
        View root = view.getRootView();
        if (root == null || root.getWidth() < 2 || root.getHeight() < 2) return true;
        return (long) w * h >= (long) root.getWidth() * root.getHeight() / 5L;
    }

    private static Method findFactory(ClassLoader loader) {
        for (String name : FACTORIES) {
            Class<?> type;
            try {
                type = Class.forName(name, false, loader);
            } catch (ClassNotFoundException error) {
                continue;
            }
            Method create = null;
            boolean hasView = false;
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().equals("getView") && method.getParameterCount() == 0 &&
                        View.class.isAssignableFrom(method.getReturnType())) hasView = true;
                if (!Modifier.isStatic(method.getModifiers())) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params.length == 2 && params[0] == ViewGroup.class && params[1] == boolean.class &&
                        method.getReturnType() == type) {
                    if (create != null) {
                        create = null;
                        break;
                    }
                    create = method;
                }
            }
            if (create != null && hasView) return create;
        }
        return null;
    }

    private static void diag(String message) {
        long now = android.os.SystemClock.uptimeMillis();
        long prev = LAST_DIAG_MS.get();
        if (now - prev < 1000L) return;
        if (!LAST_DIAG_MS.compareAndSet(prev, now)) return;
        Log.w(TAG, message);
    }
}
