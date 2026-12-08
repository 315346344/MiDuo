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
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Feed TextureView center-crop fill. On fold/wide portrait panels Douyin often lays the
 * TextureView out as 9:16 with black bars on the parent; {@code setTransform} cannot remove
 * those — cover with {@code setScaleX/Y} against the root (same approach as 18duo XHS crop).
 * Factory class is obfuscated per release ({@code X.0Esm} / {@code X.0GO1}).
 */
final class DouyinPlayerTextureHooks {
    private static final String TAG = "MyHyperModifier";
    private static final ThreadLocal<Integer> FEED = ThreadLocal.withInitial(() -> 0);
    private static boolean reported;
    private static final Set<TextureView> TEXTURES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final WeakHashMap<SurfaceTexture, int[]> BUFFER_SIZES = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> CROPPING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final String[] FACTORIES = {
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
                            applyCenterCrop(texture);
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
        Method create = findFactory(loader);
        if (create == null) throw new NoSuchMethodException("Douyin feed texture factory");
        Method output = create.getDeclaringClass().getMethod("getView");
        String factoryName = create.getDeclaringClass().getName();
        module.hook(feed.getDeclaredMethod("LJJIJIIJIL"))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (!DouyinTargetPolicy.enabled())
                        return chain.proceed();
                    Object result = withFeedDepth(chain);
                    trackPlayerTexture(chain.getThisObject(), videoView);
                    return result;
                });
        module.hook(create).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (!DouyinTargetPolicy.enabled() || FEED.get() == 0)
                return chain.proceed();
            Object result = chain.proceed(new Object[] {chain.getArg(0), false});
            Object view = result == null ? null : output.invoke(result);
            if (view instanceof TextureView) {
                trackTexture((TextureView) view);
                if (!reported) {
                    reported = true;
                    Log.w(TAG, "Douyin native feed texture selected (" + factoryName + ")");
                }
            }
            return result;
        });
        try {
            Class<?> keep = Class.forName(
                    "com.ss.android.ugc.playerkit.videoview.KeepSurfaceTextureView", false, loader);
            for (java.lang.reflect.Constructor<?> constructor : keep.getDeclaredConstructors()) {
                module.hook(constructor).setId("douyin-feed-texture-ctor-" + constructor.getParameterCount())
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                            Object result = chain.proceed();
                            if (FEED.get() > 0 && result instanceof TextureView)
                                trackTexture((TextureView) result);
                            return result;
                        });
            }
        } catch (ClassNotFoundException ignored) {
        }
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

    private static void trackPlayerTexture(Object player, Method videoView) {
        try {
            Object view = videoView.invoke(player);
            if (view instanceof TextureView) {
                trackTexture((TextureView) view);
            } else if (view instanceof View) {
                TextureView nested = findTexture((View) view, 0);
                if (nested != null) trackTexture(nested);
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

    private static void trackTexture(TextureView texture) {
        texture.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) { TEXTURES.add((TextureView) view); }
            public void onViewDetachedFromWindow(View view) { TEXTURES.remove((TextureView) view); }
        });
        TEXTURES.add(texture);
    }

    private static void applyCenterCrop(TextureView texture) {
        if (!ModuleSettings.douyinVideoCropFillEnabled) {
            resetCoverScale(texture);
            return;
        }
        int texW = texture.getWidth();
        int texH = texture.getHeight();
        if (texW < 2 || texH < 2) return;

        // Parent-level bars: TextureView is already video-sized; scale it to cover the window.
        int[] cover = coverSize(texture);
        if (cover != null) {
            float coverScale = Math.max(cover[0] / (float) texW, cover[1] / (float) texH);
            if (coverScale > 1.02f) {
                unclipParents(texture);
                texture.setPivotX(texW / 2f);
                texture.setPivotY(texH / 2f);
                if (Math.abs(texture.getScaleX() - coverScale) > 0.01f) texture.setScaleX(coverScale);
                if (Math.abs(texture.getScaleY() - coverScale) > 0.01f) texture.setScaleY(coverScale);
            }
        }

        // In-view bars: buffer aspect differs from the TextureView layout.
        int[] buffer = bufferSize(texture.getSurfaceTexture());
        if (buffer == null) return;
        float scale = Math.max(texW / (float) buffer[0], texH / (float) buffer[1]);
        float sx = buffer[0] * scale / texW;
        float sy = buffer[1] * scale / texH;
        if (Math.abs(sx - 1f) < 0.02f && Math.abs(sy - 1f) < 0.02f) return;
        Matrix matrix = new Matrix();
        matrix.setScale(sx, sy, texW / 2f, texH / 2f);
        texture.setTransform(matrix);
    }

    private static void resetCoverScale(TextureView texture) {
        if (texture.getScaleX() != 1f) texture.setScaleX(1f);
        if (texture.getScaleY() != 1f) texture.setScaleY(1f);
    }

    /** Prefer root window size; fall back to the largest ancestor still larger than the texture. */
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
