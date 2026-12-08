package com.aritxonly.myhypermodifier;

import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.util.Log;
import android.view.TextureView;
import android.view.ViewGroup;
import android.view.View;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.Collections;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Feed TextureView center-crop fill. On fold/wide portrait panels Douyin often lays the
 * TextureView out as 9:16 with black bars on the parent; {@code setTransform} cannot remove
 * those — cover by scaling the TextureView against the window with {@code setScaleX/Y}.
 * Factory class is obfuscated per release ({@code X.11D1} / {@code X.0Esm} / {@code X.0GO1}).
 */
final class DouyinPlayerTextureHooks {
    private static final String TAG = "MiDuo-Crop";
    private static final ThreadLocal<Integer> FEED = ThreadLocal.withInitial(() -> 0);
    private static boolean reported;
    private static final Set<TextureView> TEXTURES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final WeakHashMap<SurfaceTexture, int[]> BUFFER_SIZES = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> CROPPING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final AtomicLong LAST_DIAG_MS = new AtomicLong();
    private static final String[] FACTORIES = {
            "X.11D1", // 41.5.0 (410501)
            "X.0Esm", // 41.4.0 (410401)
            "X.0GO1", // 40.7.0
    };

    static void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        module.hook(TextureView.class.getDeclaredMethod("updateLayer"))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    TextureView texture = (TextureView) chain.getThisObject();
                    if (TEXTURES.contains(texture) && !Boolean.TRUE.equals(CROPPING.get())) {
                        NativeGpuBackdrop.onNativeTextureFrame(texture);
                        CROPPING.set(Boolean.TRUE);
                        try {
                            applyCenterCrop(texture, "frame");
                        } finally {
                            CROPPING.set(Boolean.FALSE);
                        }
                    }
                    return result;
                });
        module.hook(SurfaceTexture.class.getDeclaredMethod("setDefaultBufferSize", int.class, int.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    int width = (Integer) chain.getArg(0);
                    int height = (Integer) chain.getArg(1);
                    Object result = chain.proceed();
                    if (width > 2 && height > 2)
                        BUFFER_SIZES.put((SurfaceTexture) chain.getThisObject(), new int[] {width, height});
                    return result;
                });
        Class<?> feed = Class.forName("com.ss.android.ugc.aweme.feed.ui.FeedVideoPlayerView", false, loader);
        Method videoView = feed.getMethod("getVideoView");
        module.hook(feed.getDeclaredMethod("LJJIJIIJIL"))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (!DouyinTargetPolicy.enabled())
                        return chain.proceed();
                    Object result = withFeedDepth(chain);
                    trackPlayerTexture(chain.getThisObject(), videoView, "feed-init");
                    return result;
                });
        // KeepSurface tracking must install even when the obfuscated factory name moved.
        try {
            Class<?> keep = Class.forName(
                    "com.ss.android.ugc.playerkit.videoview.KeepSurfaceTextureView", false, loader);
            for (java.lang.reflect.Constructor<?> constructor : keep.getDeclaredConstructors()) {
                module.hook(constructor).setId("douyin-feed-texture-ctor-" + constructor.getParameterCount())
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                            Object result = chain.proceed();
                            if (result instanceof TextureView)
                                trackTexture((TextureView) result, "keep-ctor");
                            return result;
                        });
            }
        } catch (ClassNotFoundException ignored) {
        }
        Method create = findFactory(loader);
        String factoryName = "-";
        if (create != null) {
            Method output = create.getDeclaringClass().getMethod("getView");
            factoryName = create.getDeclaringClass().getName();
            module.hook(create).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!DouyinTargetPolicy.enabled() || FEED.get() == 0)
                    return chain.proceed();
                Object result = chain.proceed(new Object[] {chain.getArg(0), false});
                Object view = result == null ? null : output.invoke(result);
                if (view instanceof TextureView) {
                    trackTexture((TextureView) view, "factory");
                    if (!reported) {
                        reported = true;
                        Log.w(TAG, "factory ready " + create.getDeclaringClass().getName());
                    }
                } else {
                    diag("factory-miss view=" + (view == null ? "null" : view.getClass().getName()));
                }
                return result;
            });
        } else {
            Log.w(TAG, "factory not found; KeepSurface tracking only");
        }
        Log.w(TAG, "hooks installed factory=" + factoryName
                + " cropEnabled=" + ModuleSettings.douyinVideoCropFillEnabled);
    }

    private static Object withFeedDepth(XposedInterface.Chain chain) throws Throwable {
        int depth = FEED.get();
        FEED.set(depth + 1);
        try {
            return chain.proceed();
        } finally {
            if (depth == 0) FEED.remove();
            else FEED.set(depth);
        }
    }

    private static void trackPlayerTexture(Object player, Method videoView, String why) {
        try {
            Object view = videoView.invoke(player);
            if (view instanceof TextureView) {
                trackTexture((TextureView) view, why);
            } else if (view instanceof View) {
                TextureView nested = findTexture((View) view, 0);
                if (nested != null) trackTexture(nested, why + "-nested");
                else diag(why + " miss type=" + view.getClass().getName());
            } else {
                diag(why + " miss view=" + view);
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            diag(why + " error " + error.getClass().getSimpleName());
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
        texture.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) { TEXTURES.add((TextureView) view); }
            public void onViewDetachedFromWindow(View view) { TEXTURES.remove((TextureView) view); }
        });
        texture.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (!TEXTURES.contains(texture) || Boolean.TRUE.equals(CROPPING.get())) return;
            CROPPING.set(Boolean.TRUE);
            try {
                applyCenterCrop(texture, "layout");
            } finally {
                CROPPING.set(Boolean.FALSE);
            }
        });
        TEXTURES.add(texture);
        diag("track " + why + " " + texture.getClass().getSimpleName()
                + " " + texture.getWidth() + "x" + texture.getHeight()
                + " tracked=" + TEXTURES.size());
    }

    private static void applyCenterCrop(TextureView texture, String why) {
        if (!ModuleSettings.douyinVideoCropFillEnabled) {
            resetCoverScale(texture);
            return;
        }
        if (!looksLikeFeed(texture)) {
            diagSkip(why, texture, "not-feed-sized", null, null, 0f);
            return;
        }
        int texW = texture.getWidth();
        int texH = texture.getHeight();
        if (texW < 2 || texH < 2) return;

        int[] cover = coverSize(texture);
        float coverScale = 0f;
        if (cover != null) {
            coverScale = Math.max(cover[0] / (float) texW, cover[1] / (float) texH);
            if (coverScale > 1.02f) {
                unclipParents(texture);
                texture.setPivotX(texW / 2f);
                texture.setPivotY(texH / 2f);
                if (Math.abs(texture.getScaleX() - coverScale) > 0.01f) texture.setScaleX(coverScale);
                if (Math.abs(texture.getScaleY() - coverScale) > 0.01f) texture.setScaleY(coverScale);
                diagApply(why, texture, cover, coverScale, "scale");
            }
        }

        int[] buffer = bufferSize(texture.getSurfaceTexture());
        if (buffer == null) {
            if (coverScale <= 1.02f) diagSkip(why, texture, "no-buffer", cover, null, coverScale);
            return;
        }
        float scale = Math.max(texW / (float) buffer[0], texH / (float) buffer[1]);
        float sx = buffer[0] * scale / texW;
        float sy = buffer[1] * scale / texH;
        if (Math.abs(sx - 1f) < 0.02f && Math.abs(sy - 1f) < 0.02f) {
            if (coverScale <= 1.02f) diagSkip(why, texture, "already-filled", cover, buffer, coverScale);
            return;
        }
        Matrix matrix = new Matrix();
        matrix.setScale(sx, sy, texW / 2f, texH / 2f);
        texture.setTransform(matrix);
        diagApply(why, texture, cover, coverScale, "transform sx=" + sx + " sy=" + sy
                + " buf=" + buffer[0] + "x" + buffer[1]);
    }

    private static boolean looksLikeFeed(TextureView texture) {
        int w = texture.getWidth();
        int h = texture.getHeight();
        if (w < 64 || h < 64) return false;
        View root = texture.getRootView();
        if (root == null || root.getWidth() < 2 || root.getHeight() < 2) return true;
        return (long) w * h >= (long) root.getWidth() * root.getHeight() / 5L;
    }

    private static void resetCoverScale(TextureView texture) {
        if (texture.getScaleX() != 1f) texture.setScaleX(1f);
        if (texture.getScaleY() != 1f) texture.setScaleY(1f);
    }

    private static int[] coverSize(TextureView texture) {
        View root = texture.getRootView();
        if (root != null && root.getWidth() > texture.getWidth() + 2 && root.getHeight() > 2)
            return new int[] {root.getWidth(), root.getHeight()};
        View node = texture;
        int bestW = 0;
        int bestH = 0;
        for (int i = 0; i < 10; i++) {
            Object parent = node.getParent();
            if (!(parent instanceof View)) break;
            node = (View) parent;
            int w = node.getWidth();
            int h = node.getHeight();
            if (w > bestW && h > bestH) {
                bestW = w;
                bestH = h;
            }
        }
        if (bestW > texture.getWidth() + 2 && bestH > 2) return new int[] {bestW, bestH};
        return null;
    }

    private static void unclipParents(View texture) {
        Object parent = texture.getParent();
        View node = parent instanceof View ? (View) parent : null;
        for (int i = 0; node != null && i < 8; i++) {
            if (node instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) node;
                if (group.getClipChildren()) group.setClipChildren(false);
                if (group.getClipToPadding()) group.setClipToPadding(false);
            }
            Object next = node.getParent();
            node = next instanceof View ? (View) next : null;
        }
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

    private static void diagApply(String why, TextureView texture, int[] cover, float coverScale, String detail) {
        if (!diagAllowed()) return;
        Log.w(TAG, "apply " + why + " tex=" + texture.getWidth() + "x" + texture.getHeight()
                + " cover=" + (cover == null ? "-" : cover[0] + "x" + cover[1])
                + " scaleX=" + texture.getScaleX() + " want=" + coverScale
                + " " + detail
                + " enabled=" + ModuleSettings.douyinVideoCropFillEnabled
                + " tracked=" + TEXTURES.size());
    }

    private static void diagSkip(String why, TextureView texture, String reason, int[] cover,
            int[] buffer, float coverScale) {
        if (!diagAllowed()) return;
        Log.w(TAG, "skip " + why + " reason=" + reason
                + " tex=" + texture.getWidth() + "x" + texture.getHeight()
                + " cover=" + (cover == null ? "-" : cover[0] + "x" + cover[1])
                + " buf=" + (buffer == null ? "-" : buffer[0] + "x" + buffer[1])
                + " coverScale=" + coverScale
                + " scaleX=" + texture.getScaleX()
                + " enabled=" + ModuleSettings.douyinVideoCropFillEnabled
                + " tracked=" + TEXTURES.size());
    }

    private static void diag(String message) {
        if (!diagAllowed()) return;
        Log.w(TAG, message);
    }

    private static boolean diagAllowed() {
        long now = android.os.SystemClock.uptimeMillis();
        long prev = LAST_DIAG_MS.get();
        if (now - prev < 1000L) return false;
        return LAST_DIAG_MS.compareAndSet(prev, now);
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
                    if (create != null) { create = null; break; }
                    create = method;
                }
            }
            if (create != null && hasView) return create;
        }
        return null;
    }
}
