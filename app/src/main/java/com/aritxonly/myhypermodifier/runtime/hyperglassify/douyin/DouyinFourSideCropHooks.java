package com.aritxonly.myhypermodifier;

import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.util.Log;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.ViewGroup;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.Collections;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * 「仅裁切四周全缺」— copied from {@link DouyinPlayerTextureHooks} crop-fill path, but only
 * applied when the player shows letterbox on all four sides (outer margins on both axes, or one
 * outer margin plus inner fit letterbox). Other ratios stay native.
 */
final class DouyinFourSideCropHooks {
    private static final String TAG = "MiDuo-4Side";
    private static final ThreadLocal<Integer> FEED = ThreadLocal.withInitial(() -> 0);
    private static boolean reported;
    private static final Set<TextureView> TEXTURES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<TextureView> LISTENED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<SurfaceView> SURFACES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<SurfaceView> SURFACE_LISTENED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final WeakHashMap<SurfaceView, Float> SURFACE_SCALE = new WeakHashMap<>();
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

    private static boolean armed() {
        return ModuleSettings.douyinVideoFourSideCropEnabled
                && !ModuleSettings.douyinVideoCropFillEnabled
                && DouyinTargetPolicy.enabled();
    }

    /**
     * Same geometry crop-fill uses: both axes short of the cover target, or slot needs scale
     * and the buffer is letterboxed inside the TextureView (picture has bars on all four sides).
     */
    private static boolean isFourSideCase(TextureView texture, int[] cover, float coverScale) {
        int texW = texture.getWidth();
        int texH = texture.getHeight();
        if (texW < 2 || texH < 2) return false;
        if (cover != null && texW < cover[0] - 8 && texH < cover[1] - 8) return true;
        return coverScale > 1.02f && hasInnerLetterbox(texture);
    }

    private static boolean isFourSideCase(SurfaceView surface, int[] cover) {
        int w = surface.getWidth();
        int h = surface.getHeight();
        if (w < 2 || h < 2 || cover == null) return false;
        return w < cover[0] - 8 && h < cover[1] - 8;
    }

    private static boolean hasInnerLetterbox(TextureView texture) {
        int texW = texture.getWidth();
        int texH = texture.getHeight();
        if (texW < 2 || texH < 2) return false;
        int[] buffer = bufferSize(texture.getSurfaceTexture());
        if (buffer == null) return false;
        float scale = Math.max(texW / (float) buffer[0], texH / (float) buffer[1]);
        float sx = buffer[0] * scale / texW;
        float sy = buffer[1] * scale / texH;
        return Math.abs(sx - 1f) >= 0.02f || Math.abs(sy - 1f) >= 0.02f;
    }

    private static void clearTexture(TextureView texture) {
        DouyinImageCropHooks.PINNED_MEDIA_SCALE.remove(texture);
        resetCoverScale(texture);
        STATE.remove(texture);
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
                            repairIfDrifted(texture);
                        } finally {
                            CROPPING.set(Boolean.FALSE);
                        }
                    }
                    return result;
                });
        // Replace Douyin's fit matrix with cover when the TextureView already fills the window.
        module.hook(TextureView.class.getDeclaredMethod("setTransform", Matrix.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    TextureView texture = (TextureView) chain.getThisObject();
                    if (!armed() || !TEXTURES.contains(texture) ||
                            Boolean.TRUE.equals(CROPPING.get())) {
                        return chain.proceed();
                    }
                    int[] coverTarget = coverSize(texture);
                    float coverScale = 0f;
                    if (coverTarget != null) {
                        coverScale = Math.max(coverTarget[0] / (float) texture.getWidth(),
                                coverTarget[1] / (float) texture.getHeight());
                    }
                    if (!isFourSideCase(texture, coverTarget, coverScale)) return chain.proceed();
                    // Copied from crop-fill: prefer cover over Douyin's fit matrix.
                    Matrix cover = coverTransform(texture);
                    if (cover == null) return chain.proceed();
                    CROPPING.set(Boolean.TRUE);
                    try {
                        return chain.proceed(new Object[] {cover});
                    } finally {
                        CROPPING.set(Boolean.FALSE);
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
                        // Buffer often arrives after first layout; settle transform then.
                        for (TextureView texture : TEXTURES) {
                            if (texture.getSurfaceTexture() == surface)
                                scheduleCrop(texture, "buffer");
                        }
                    }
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
            for (Constructor<?> constructor : keep.getDeclaredConstructors()) {
                module.hook(constructor).setId("douyin-4side-keep-ctor-" + constructor.getParameterCount())
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                            Object result = chain.proceed();
                            if (result instanceof TextureView)
                                trackTexture((TextureView) result, "keep-ctor");
                            return result;
                        });
            }
        } catch (ClassNotFoundException ignored) {
        }
        // Live Photo / lightbox often uses plain TextureView + SurfaceView, not KeepSurface/feed factory.
        for (Constructor<?> constructor : TextureView.class.getDeclaredConstructors()) {
            module.hook(constructor).setId("douyin-4side-tv-ctor-" + constructor.getParameterCount())
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object result = chain.proceed();
                        if (result instanceof TextureView)
                            trackTexture((TextureView) result, "tv-ctor");
                        return result;
                    });
        }
        for (Constructor<?> constructor : SurfaceView.class.getDeclaredConstructors()) {
            module.hook(constructor).setId("douyin-4side-sv-ctor-" + constructor.getParameterCount())
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object result = chain.proceed();
                        if (result instanceof SurfaceView)
                            trackSurface((SurfaceView) result, "sv-ctor");
                        return result;
                    });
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
                + " cropEnabled=" + armed());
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
                    TextureView texture = (TextureView) view;
                    TEXTURES.remove(texture);
                    STATE.remove(texture);
                    DouyinImageCropHooks.PINNED_MEDIA_SCALE.remove(texture);
                    // Recycled feed items must start at identity or the next page inherits cover scale.
                    if (texture.getScaleX() != 1f) texture.setScaleX(1f);
                    if (texture.getScaleY() != 1f) texture.setScaleY(1f);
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
                applyCenterCrop(texture, why, true);
            } finally {
                CROPPING.set(Boolean.FALSE);
            }
        };
        if (texture.isAttachedToWindow()) texture.post(task);
        else task.run();
    }

    private static void repairIfDrifted(TextureView texture) {
        if (!armed()) {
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
        int texW = texture.getWidth();
        int texH = texture.getHeight();
        if (texW < 2 || texH < 2) return;
        // Douyin often relayouts after first frame; recompute instead of reusing stale geometry.
        if (texW != state.texW || texH != state.texH) {
            applyCenterCrop(texture, "geom-change", true);
            return;
        }
        if (state.coverApplied && state.coverScale > 1.02f) {
            if (Math.abs(texture.getScaleX() - state.coverScale) > 0.02f ||
                    Math.abs(texture.getScaleY() - state.coverScale) > 0.02f) {
                texture.setPivotX(texW / 2f);
                texture.setPivotY(texH / 2f);
                texture.setScaleX(state.coverScale);
                texture.setScaleY(state.coverScale);
            }
        }
        if (state.transformApplied) {
            Matrix current = new Matrix();
            float[] values = new float[9];
            texture.getTransform(current);
            current.getValues(values);
            if (Math.abs(values[Matrix.MSCALE_X] - state.sx) > 0.03f ||
                    Math.abs(values[Matrix.MSCALE_Y] - state.sy) > 0.03f) {
                current.setScale(state.sx, state.sy, texW / 2f, texH / 2f);
                texture.setTransform(current);
            }
        } else if (bufferSize(texture.getSurfaceTexture()) != null) {
            applyCenterCrop(texture, "frame-buffer", true);
        }
    }

    private static void applyCenterCrop(TextureView texture, String why, boolean force) {
        if (!armed()) {
            clearTexture(texture);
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
        if (!isFourSideCase(texture, cover, coverScale)) {
            clearTexture(texture);
            diag("skip " + why + " not-four-side tex=" + texW + "x" + texH
                    + " cover=" + (cover == null ? "-" : coverW + "x" + coverH)
                    + " scale=" + coverScale);
            return;
        }

        CropState state = STATE.get(texture);
        if (state == null) {
            state = new CropState();
            STATE.put(texture, state);
        }

        state.texW = texW;
        state.texH = texH;
        state.coverW = coverW;
        state.coverH = coverH;
        state.coverScale = coverScale;

        // Case A: TextureView narrower than the window — scale the view to cover.
        if (coverScale > 1.02f) {
            if (!state.unclipped) {
                unclipParents(texture);
                state.unclipped = true;
            }
            texture.setPivotX(texW / 2f);
            texture.setPivotY(texH / 2f);
            DouyinImageCropHooks.PINNED_MEDIA_SCALE.put(texture, coverScale);
            if (Math.abs(texture.getScaleX() - coverScale) > 0.01f) texture.setScaleX(coverScale);
            if (Math.abs(texture.getScaleY() - coverScale) > 0.01f) texture.setScaleY(coverScale);
            state.coverApplied = true;
        } else {
            DouyinImageCropHooks.PINNED_MEDIA_SCALE.remove(texture);
            if (texture.getScaleX() != 1f) texture.setScaleX(1f);
            if (texture.getScaleY() != 1f) texture.setScaleY(1f);
            state.coverApplied = false;
        }

        // Always cover inside the TextureView too. Scale alone leaves Douyin's fit matrix, so
        // transparent side bands show the blur backdrop (looks like uncropped grey/blur edges).
        Matrix matrix = coverTransform(texture);
        if (matrix == null) {
            if (!state.coverApplied)
                diag("skip " + why + " no-buffer tex=" + texW + "x" + texH);
            else {
                diagApply(why, texture, cover, coverScale, "scale-only-no-buffer");
                DouyinImageCropHooks.coverAroundMediaSlot(texture, why);
            }
            return;
        }
        texture.setTransform(matrix);
        float[] values = new float[9];
        matrix.getValues(values);
        int[] buffer = bufferSize(texture.getSurfaceTexture());
        state.bufW = buffer[0];
        state.bufH = buffer[1];
        state.sx = values[Matrix.MSCALE_X];
        state.sy = values[Matrix.MSCALE_Y];
        state.transformApplied = true;
        diagApply(why, texture, cover, coverScale, (state.coverApplied ? "scale+transform" : "transform")
                + " sx=" + state.sx + " sy=" + state.sy + " buf=" + buffer[0] + "x" + buffer[1]);
        DouyinImageCropHooks.coverAroundMediaSlot(texture, why);
    }

    private static void trackSurface(SurfaceView surface, String why) {
        SURFACES.add(surface);
        if (SURFACE_LISTENED.add(surface)) {
            surface.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View view) {
                    SURFACES.add((SurfaceView) view);
                    scheduleSurfaceCrop((SurfaceView) view, "attach");
                }
                public void onViewDetachedFromWindow(View view) {
                    SurfaceView surface = (SurfaceView) view;
                    SURFACES.remove(surface);
                    SURFACE_SCALE.remove(surface);
                    DouyinImageCropHooks.PINNED_MEDIA_SCALE.remove(surface);
                    if (surface.getScaleX() != 1f) surface.setScaleX(1f);
                    if (surface.getScaleY() != 1f) surface.setScaleY(1f);
                }
            });
            surface.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l == or - ol && b - t == ob - ot) return;
                scheduleSurfaceCrop((SurfaceView) v, "layout");
            });
            diag("track-surface " + why + " " + surface.getClass().getSimpleName()
                    + " " + surface.getWidth() + "x" + surface.getHeight()
                    + " tracked=" + SURFACES.size());
        }
        scheduleSurfaceCrop(surface, why);
    }

    private static void scheduleSurfaceCrop(SurfaceView surface, String why) {
        if (!SURFACES.contains(surface) || Boolean.TRUE.equals(CROPPING.get())) return;
        Runnable task = () -> {
            if (!SURFACES.contains(surface) || Boolean.TRUE.equals(CROPPING.get())) return;
            CROPPING.set(Boolean.TRUE);
            try {
                applySurfaceCover(surface, why);
            } finally {
                CROPPING.set(Boolean.FALSE);
            }
        };
        if (surface.isAttachedToWindow()) surface.post(task);
        else task.run();
    }

    private static void applySurfaceCover(SurfaceView surface, String why) {
        if (!armed()) {
            Float prev = SURFACE_SCALE.remove(surface);
            DouyinImageCropHooks.PINNED_MEDIA_SCALE.remove(surface);
            if (prev != null || surface.getScaleX() != 1f || surface.getScaleY() != 1f) {
                surface.setScaleX(1f);
                surface.setScaleY(1f);
            }
            return;
        }
        if (!looksLikeFeed(surface)) return;
        int w = surface.getWidth();
        int h = surface.getHeight();
        if (w < 2 || h < 2) return;
        int[] cover = coverSize(surface);
        if (cover == null) return;
        if (!isFourSideCase(surface, cover)) {
            SURFACE_SCALE.remove(surface);
            DouyinImageCropHooks.PINNED_MEDIA_SCALE.remove(surface);
            if (surface.getScaleX() != 1f) surface.setScaleX(1f);
            if (surface.getScaleY() != 1f) surface.setScaleY(1f);
            diag("skip-surface " + why + " not-four-side sv=" + w + "x" + h
                    + " cover=" + cover[0] + "x" + cover[1]);
            return;
        }
        float coverScale = Math.max(cover[0] / (float) w, cover[1] / (float) h);
        if (coverScale <= 1.02f) {
            SURFACE_SCALE.remove(surface);
            if (surface.getScaleX() != 1f) surface.setScaleX(1f);
            if (surface.getScaleY() != 1f) surface.setScaleY(1f);
            return;
        }
        unclipParents(surface);
        surface.setPivotX(w / 2f);
        surface.setPivotY(h / 2f);
        DouyinImageCropHooks.PINNED_MEDIA_SCALE.put(surface, coverScale);
        if (Math.abs(surface.getScaleX() - coverScale) > 0.01f) surface.setScaleX(coverScale);
        if (Math.abs(surface.getScaleY() - coverScale) > 0.01f) surface.setScaleY(coverScale);
        SURFACE_SCALE.put(surface, coverScale);
        diag("apply-surface " + why + " sv=" + w + "x" + h
                + " cover=" + cover[0] + "x" + cover[1]
                + " scale=" + coverScale);
        DouyinImageCropHooks.coverAroundMediaSlot(surface, why);
    }

    /** Cover matrix for a TextureView that already matches the window size. */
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
        CropState state = STATE.get(texture);
        if (state == null) {
            state = new CropState();
            STATE.put(texture, state);
        }
        state.texW = texW;
        state.texH = texH;
        state.bufW = buffer[0];
        state.bufH = buffer[1];
        state.sx = sx;
        state.sy = sy;
        state.transformApplied = true;
        // Do not clear coverApplied — narrow-slot scale and in-view cover can both be active.
        return matrix;
    }

    private static boolean looksLikeFeed(View texture) {
        int w = texture.getWidth();
        int h = texture.getHeight();
        if (w < 2 || h < 2) return true; // wait for layout listener
        if (w < 64 || h < 64) return false;
        View root = texture.getRootView();
        if (root == null || root.getWidth() < 2 || root.getHeight() < 2) return true;
        return (long) w * h >= (long) root.getWidth() * root.getHeight() / 5L;
    }

    private static void resetCoverScale(TextureView texture) {
        if (texture.getScaleX() != 1f) texture.setScaleX(1f);
        if (texture.getScaleY() != 1f) texture.setScaleY(1f);
    }

    private static int[] coverSize(View texture) {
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

    /**
     * Only unclip the nearest video frame containers. Walking into ViewPager/RecyclerView and
     * disabling clip lets neighbouring pages' scaled TextureViews bleed during swipe (brief
     * misaligned double-frame).
     */
    private static void unclipParents(View texture) {
        Object parent = texture.getParent();
        View node = parent instanceof View ? (View) parent : null;
        for (int i = 0; node != null && i < 2; i++) {
            if (isFeedPager(node)) break;
            if (node instanceof ViewGroup && UNCLIPPED.add(node)) {
                ViewGroup group = (ViewGroup) node;
                if (group.getClipChildren()) group.setClipChildren(false);
                if (group.getClipToPadding()) group.setClipToPadding(false);
            }
            Object next = node.getParent();
            node = next instanceof View ? (View) next : null;
        }
    }

    private static boolean isFeedPager(View node) {
        String name = node.getClass().getName();
        return name.contains("ViewPager") || name.contains("RecyclerView") ||
                name.contains("ViewPager2") || name.contains("DmtViewPager");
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
                + " enabled=" + armed()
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
