package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.view.TextureView;
import android.view.ViewGroup;
import android.view.View;
import java.lang.reflect.Field;
import java.util.Set;
import java.util.Collections;
import java.util.WeakHashMap;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** Supplied 40.7.0: use the player's own texture wrapper within feed initialization only. */
final class DouyinPlayerTextureHooks {
    private static final ThreadLocal<Integer> FEED = ThreadLocal.withInitial(() -> 0);
    private static boolean reported;
    private static final Set<TextureView> TEXTURES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final ThreadLocal<Boolean> CROPPING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    static void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        // TextureView.mUpdateListener calls updateLayer() for every decoder frame.
        // updateLayerAndInvalidate() covers opacity/visibility changes, not the steady video path.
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
        Class<?> feed = Class.forName("com.ss.android.ugc.aweme.feed.ui.FeedVideoPlayerView", false, loader);
        Field parent = feed.getDeclaredField("a");
        parent.setAccessible(true);
        Class<?> factory = Class.forName("X.0GO1", false, loader);
        Method create = factoryMethod(factory);
        Method output = outputMethod(factory);
        module.hook(feed.getDeclaredMethod("LJJIJIIJIL"))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (!DouyinTargetPolicy.enabled())
                        return chain.proceed();
                    ViewGroup group = (ViewGroup) parent.get(chain.getThisObject());
                    if (group == null || !homepage(group.getContext())) return chain.proceed();
                    int depth = FEED.get();
                    FEED.set(depth + 1);
                    try { return chain.proceed(); }
                    finally { if (depth == 0) FEED.remove(); else FEED.set(depth); }
                });
        module.hook(create).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (!DouyinTargetPolicy.enabled() || FEED.get() == 0)
                return chain.proceed();
            // Verified false branch wraps KeepSurfaceTextureView; preserve native ownership.
            Object result = chain.proceed(new Object[] {chain.getArg(0), false});
            Object view = result == null ? null : output.invoke(result);
            if (view instanceof TextureView) {
                TextureView texture = (TextureView) view;
                texture.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    public void onViewAttachedToWindow(View view) { TEXTURES.add((TextureView) view); }
                    public void onViewDetachedFromWindow(View view) { TEXTURES.remove((TextureView) view); }
                });
                if (texture.isAttachedToWindow()) TEXTURES.add(texture);
                if (!reported) {
                    reported = true;
                    android.util.Log.w("MyHyperModifier", "Douyin native feed texture selected (40.7.0)");
                }
            }
            return result;
        });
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

    private static Field bufferWidth;
    private static Field bufferHeight;
    private static boolean bufferFieldsResolved;

    private static int[] bufferSize(SurfaceTexture surface) {
        if (surface == null) return null;
        if (!bufferFieldsResolved) {
            bufferFieldsResolved = true;
            try {
                bufferWidth = SurfaceTexture.class.getDeclaredField("mDefaultBufferWidth");
                bufferHeight = SurfaceTexture.class.getDeclaredField("mDefaultBufferHeight");
                bufferWidth.setAccessible(true);
                bufferHeight.setAccessible(true);
            } catch (ReflectiveOperationException ignored) {
                bufferWidth = null;
                bufferHeight = null;
            }
        }
        if (bufferWidth == null || bufferHeight == null) return null;
        try {
            int width = bufferWidth.getInt(surface);
            int height = bufferHeight.getInt(surface);
            if (width > 2 && height > 2) return new int[] {width, height};
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return null;
    }

    private static Method factoryMethod(Class<?> type) throws NoSuchMethodException {
        return type.getDeclaredMethod("LJIILIIL", ViewGroup.class, boolean.class);
    }
    private static Method outputMethod(Class<?> type) throws NoSuchMethodException { return type.getMethod("getView"); }
    private static boolean homepage(Context context) {
        for (int i = 0; context != null && i < 12; i++) {
            String name = context.getClass().getName();
            if (name.equals("com.ss.android.ugc.aweme.main.MainActivity") || name.equals("com.ss.android.ugc.aweme.splash.SplashActivity")) return true;
            if (!(context instanceof ContextWrapper)) return false;
            Context next = ((ContextWrapper) context).getBaseContext();
            if (next == context) return false;
            context = next;
        }
        return false;
    }
}
