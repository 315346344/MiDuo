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
 * Feed TextureView center-crop. Factory class is obfuscated per Douyin release
 * ({@code X.0GO1} in 40.7.0, {@code X.0Esm} in 41.4.0); resolved by name list then shape.
 */
final class DouyinPlayerTextureHooks {
    private static final String TAG = "MyHyperModifier";
    private static final ThreadLocal<Integer> FEED = ThreadLocal.withInitial(() -> 0);
    private static boolean reported;
    private static final Set<TextureView> TEXTURES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final WeakHashMap<SurfaceTexture, int[]> BUFFER_SIZES = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> CROPPING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    /** Obfuscated surface factory; first match with (ViewGroup,Z) + getView wins. */
    private static final String[] FACTORIES = {
            "X.0Esm", // 41.4.0 (410401)
            "X.0GO1", // 40.7.0
    };

    static void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        // TextureView.mUpdateListener calls updateLayer() for every decoder frame.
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
        // Public API: decoder announces buffer size here; more reliable than hidden fields.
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
                    // Recycled players reuse a tagged surface and skip the factory; still track them.
                    Object result = withFeedDepth(chain);
                    trackPlayerTexture(chain.getThisObject(), videoView);
                    return result;
                });
        module.hook(create).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (!DouyinTargetPolicy.enabled() || FEED.get() == 0)
                return chain.proceed();
            // false branch wraps KeepSurfaceTextureView; preserve native ownership.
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
            if (view instanceof TextureView) trackTexture((TextureView) view);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    private static void trackTexture(TextureView texture) {
        texture.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) { TEXTURES.add((TextureView) view); }
            public void onViewDetachedFromWindow(View view) { TEXTURES.remove((TextureView) view); }
        });
        TEXTURES.add(texture);
    }

    /**
     * After the player writes its fit matrix, replace it with a centered cover crop when the
     * video and the view share orientation. A mismatch (landscape clip on a portrait phone) is
     * left to the player. Turning the switch off leaves the next player matrix in place.
     */
    private static void applyCenterCrop(TextureView texture) {
        if (!ModuleSettings.douyinVideoCropFillEnabled) return;
        int viewW = texture.getWidth();
        int viewH = texture.getHeight();
        if (viewW < 2 || viewH < 2) return;
        int[] buffer = bufferSize(texture.getSurfaceTexture());
        if (buffer == null) return;
        float viewAspect = viewW / (float) viewH;
        float bufferAspect = buffer[0] / (float) buffer[1];
        if ((viewAspect < 1f) != (bufferAspect < 1f)) return;
        float scale = Math.max(viewW / (float) buffer[0], viewH / (float) buffer[1]);
        float sx = buffer[0] * scale / viewW;
        float sy = buffer[1] * scale / viewH;
        if (Math.abs(sx - 1f) < 0.02f && Math.abs(sy - 1f) < 0.02f) return;
        Matrix matrix = new Matrix();
        matrix.setScale(sx, sy, viewW / 2f, viewH / 2f);
        texture.setTransform(matrix);
    }

    private static int[] bufferSize(SurfaceTexture surface) {
        if (surface == null) return null;
        int[] cached = BUFFER_SIZES.get(surface);
        if (cached != null && cached[0] > 2 && cached[1] > 2) return cached;
        // Fallback for surfaces sized before our setDefaultBufferSize hook ran.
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
