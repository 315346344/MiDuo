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
 *
 * <p>Apply on layout / first settle, then only repair if Douyin resets scale. Avoid rewriting
 * transform every decoder frame — that fights the player and causes flicker/jank.
 */
final class DouyinPlayerTextureHooks {
    private static final String TAG = "MiDuo-Crop";
    private static final ThreadLocal<Integer> FEED = ThreadLocal.withInitial(() -> 0);
    private static boolean reported;
    private static final Set<TextureView> TEXTURES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<TextureView> LISTENED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<View> UNCLIPPED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final WeakHashMap<SurfaceTexture, int[]> BUFFER_SIZES = new WeakHashMap<>();
    private static final WeakHashMap<TextureView, CropState> STATE = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> CROPPING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final AtomicLong LAST_DIAG_MS = new AtomicLong();
    private static final String[] FACTORIES = {
            "X.11D1", // 41.5.0 (410501)
            "X.0Esm", // 41.4.0 (410401)
            "X.0GO1", // 40.7.0
    };

    private static final class CropState {
        int texW;
        int texH;
        int coverW;
        int coverH;
        float coverScale;
        int bufW;
        int bufH;
        float sx = 1f;
        float sy = 1f;
        boolean unclipped;
        boolean coverApplied;
        boolean transformApplied;
    }

    static void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        module.hook(TextureView.class.getDeclaredMethod("updateLayer"))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    TextureView texture = (TextureView) chain.getThisObject();
                    if (TEXTURES.contains(texture) && !Boolean.TRUE.equals(CROPPING.get())) {
                        NativeGpuBackdrop.onNativeTextureFrame(texture);
                        CROPPING.set(Boolean.TRUE);
                        try {
                            // Repair only — full crop runs on layout / first settle.
                            repairIfDrifted(texture);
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
        TEXTURES.add(texture);
        if (LISTENED.add(texture)) {
            texture.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View view) {
                    TEXTURES.add((TextureView) view);
                    scheduleCrop((TextureView) view, "attach");
                }
                public void onViewDetachedFromWindow(View view) {
                    TEXTURES.remove((TextureView) view);
                    STATE.remove((TextureView) view);
                }
            });
            texture.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l == or - ol && b - t == ob - ot) return;
                scheduleCrop(texture, "layout");
            });
            diag("track " + why + " " + texture.getClass().getSimpleName()
                    + " " + texture.getWidth() + "x" + texture.getHeight()
                    + " tracked=" + TEXTURES.size());
        }
        scheduleCrop(texture, why);
    }

    private static void scheduleCrop(TextureView texture, String why) {
        if (!TEXTURES.contains(texture) || Boolean.TRUE.equals(CROPPING.get())) return;
        Runnable task = () -> {
            if (!TEXTURES.contains(texture) || Boolean.TRUE.equals(CROPPING.get())) return;
            CROPPING.set(Boolean.TRUE);
            try {
                applyCenterCrop(texture, why, /*force*/ true);
            } finally {
                CROPPING.set(Boolean.FALSE);
            }
        };
        if (texture.isAttachedToWindow()) texture.post(task);
        else task.run();
    }

    /** Cheap per-frame path: only rewrite if Douyin reset our scale/transform. */
    private static void repairIfDrifted(TextureView texture) {
        if (!ModuleSettings.douyinVideoCropFillEnabled) {
            CropState state = STATE.get(texture);
            if (state != null && (state.coverApplied || state.transformApplied)) {
                resetCoverScale(texture);
                STATE.remove(texture);
            }
            return;
        }
        CropState state = STATE.get(texture);
        if (state == null) {
            applyCenterCrop(texture, "frame-init", true);
            return;
        }
        if (state.coverApplied && state.coverScale > 1.02f) {
            if (Math.abs(texture.getScaleX() - state.coverScale) > 0.02f ||
                    Math.abs(texture.getScaleY() - state.coverScale) > 0.02f) {
                texture.setPivotX(state.texW / 2f);
                texture.setPivotY(state.texH / 2f);
                texture.setScaleX(state.coverScale);
                texture.setScaleY(state.coverScale);
            }
            return;
        }
        if (state.transformApplied) {
            Matrix current = new Matrix();
            float[] values = new float[9];
            texture.getTransform(current);
            current.getValues(values);
            if (Math.abs(values[Matrix.MSCALE_X] - state.sx) > 0.03f ||
                    Math.abs(values[Matrix.MSCALE_Y] - state.sy) > 0.03f) {
                current.setScale(state.sx, state.sy, state.texW / 2f, state.texH / 2f);
                texture.setTransform(current);
            }
        }
    }

    private static void applyCenterCrop(TextureView texture, String why, boolean force) {
        if (!ModuleSettings.douyinVideoCropFillEnabled) {
            resetCoverScale(texture);
            STATE.remove(texture);
            return;
        }
        if (!looksLikeFeed(texture)) return;
        int texW = texture.getWidth();
        int texH = texture.getHeight();
        if (texW < 2 || texH < 2) return;

        int[] cover = coverSize(texture);
        float coverScale = 0f;
        int coverW = 0;
        int coverH = 0;
        if (cover != null) {
            coverW = cover[0];
            coverH = cover[1];
            coverScale = Math.max(coverW / (float) texW, coverH / (float) texH);
        }

        CropState state = STATE.get(texture);
        if (state == null) {
            state = new CropState();
            STATE.put(texture, state);
        }
        boolean sameGeometry = !force &&
                state.texW == texW && state.texH == texH &&
                state.coverW == coverW && state.coverH == coverH;
        if (sameGeometry && state.coverApplied && coverScale > 1.02f) {
            if (Math.abs(texture.getScaleX() - state.coverScale) > 0.02f) {
                texture.setScaleX(state.coverScale);
                texture.setScaleY(state.coverScale);
            }
            return;
        }

        state.texW = texW;
        state.texH = texH;
        state.coverW = coverW;
        state.coverH = coverH;
        state.coverScale = coverScale;

        // Parent-level bars: scale the view once. Skip setTransform — rewriting it every frame
        // fights Douyin's fit matrix and causes flicker.
        if (coverScale > 1.02f) {
            if (!state.unclipped) {
                unclipParents(texture);
                state.unclipped = true;
            }
            texture.setPivotX(texW / 2f);
            texture.setPivotY(texH / 2f);
            if (Math.abs(texture.getScaleX() - coverScale) > 0.01f) texture.setScaleX(coverScale);
            if (Math.abs(texture.getScaleY() - coverScale) > 0.01f) texture.setScaleY(coverScale);
            state.coverApplied = true;
            state.transformApplied = false;
            diagApply(why, texture, cover, coverScale, "scale-once");
            return;
        }

        // In-view bars only when the TextureView already fills the window.
        int[] buffer = bufferSize(texture.getSurfaceTexture());
        if (buffer == null) return;
        if (!force && state.bufW == buffer[0] && state.bufH == buffer[1] && state.transformApplied) {
            return;
        }
        float scale = Math.max(texW / (float) buffer[0], texH / (float) buffer[1]);
        float sx = buffer[0] * scale / texW;
        float sy = buffer[1] * scale / texH;
        if (Math.abs(sx - 1f) < 0.02f && Math.abs(sy - 1f) < 0.02f) {
            state.transformApplied = false;
            return;
        }
        Matrix matrix = new Matrix();
        matrix.setScale(sx, sy, texW / 2f, texH / 2f);
        texture.setTransform(matrix);
        state.bufW = buffer[0];
        state.bufH = buffer[1];
        state.sx = sx;
        state.sy = sy;
        state.transformApplied = true;
        state.coverApplied = false;
        diagApply(why, texture, cover, coverScale, "transform-once sx=" + sx + " sy=" + sy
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
            if (node instanceof ViewGroup && UNCLIPPED.add(node)) {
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
