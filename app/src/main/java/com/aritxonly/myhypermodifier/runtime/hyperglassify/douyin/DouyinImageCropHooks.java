package com.aritxonly.myhypermodifier;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Still / animated-photo / Live Photo crop-fill.
 *
 * <p>Douyin letterboxes with FIT_CENTER, or (Live Photo lightbox) paints a full-bleed ImageView
 * whose drawable already includes blurred side panels around a narrower sharp slot. Force
 * center-crop, and when a narrower TextureView/SurfaceView slot exists, zoom the ImageView so
 * that sharp region covers the window (blur sides push off-screen).
 */
final class DouyinImageCropHooks {
    private static final String TAG = "MiDuo-Crop";
    private static final Set<ImageView> IMAGES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<ImageView> LISTENED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<View> UNCLIPPED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final WeakHashMap<ImageView, Float> PINNED_ZOOM = new WeakHashMap<>();
    /** TextureView / SurfaceView cover scales pinned against Douyin resets. */
    static final WeakHashMap<View, Float> PINNED_MEDIA_SCALE = new WeakHashMap<>();
    private static final WeakHashMap<ImageView, Float> HIDDEN_ALPHA = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> APPLYING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final AtomicLong LAST_DIAG_MS = new AtomicLong();

    private DouyinImageCropHooks() {}

    static void install(XposedModule module) throws ReflectiveOperationException {
        // Douyin resets scale every frame on Live Photo stills — pin our cover zoom.
        module.hook(View.class.getDeclaredMethod("setScaleX", float.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object self = chain.getThisObject();
                    if (self instanceof View && mediaPinArmed() && !Boolean.TRUE.equals(APPLYING.get())) {
                        Float pinned = pinnedScale((View) self);
                        float want = (Float) chain.getArg(0);
                        if (pinned != null && pinned > 1.02f && want < pinned - 0.02f)
                            return chain.proceed(new Object[] {pinned});
                    }
                    return chain.proceed();
                });
        module.hook(View.class.getDeclaredMethod("setScaleY", float.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object self = chain.getThisObject();
                    if (self instanceof View && mediaPinArmed() && !Boolean.TRUE.equals(APPLYING.get())) {
                        Float pinned = pinnedScale((View) self);
                        float want = (Float) chain.getArg(0);
                        if (pinned != null && pinned > 1.02f && want < pinned - 0.02f)
                            return chain.proceed(new Object[] {pinned});
                    }
                    return chain.proceed();
                });
        module.hook(View.class.getDeclaredMethod("setAlpha", float.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object self = chain.getThisObject();
                    if (self instanceof ImageView && mediaPinArmed() && !Boolean.TRUE.equals(APPLYING.get()) &&
                            HIDDEN_ALPHA.containsKey(self)) {
                        float want = (Float) chain.getArg(0);
                        if (want > 0.05f) return chain.proceed(new Object[] {0f});
                    }
                    return chain.proceed();
                });
        module.hook(ImageView.class.getDeclaredMethod("setScaleType", ImageView.ScaleType.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    ImageView view = (ImageView) chain.getThisObject();
                    if (!armed() || Boolean.TRUE.equals(APPLYING.get()) || !looksLikeMedia(view))
                        return chain.proceed();
                    ImageView.ScaleType requested = (ImageView.ScaleType) chain.getArg(0);
                    if (requested == ImageView.ScaleType.CENTER_CROP)
                        return chain.proceed();
                    // FIT_* / CENTER_INSIDE letterbox; MATRIX is owned by zoomable PhotoView.
                    if (requested == ImageView.ScaleType.MATRIX) {
                        Object result = chain.proceed();
                        track(view);
                        applyCover(view, "matrix");
                        return result;
                    }
                    Object result = chain.proceed(new Object[] {ImageView.ScaleType.CENTER_CROP});
                    track(view);
                    applyCover(view, "scaleType");
                    return result;
                });
        module.hook(ImageView.class.getDeclaredMethod("setImageDrawable", Drawable.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    ImageView view = (ImageView) chain.getThisObject();
                    if (armed() && !Boolean.TRUE.equals(APPLYING.get())) {
                        track(view);
                        applyCover(view, "drawable");
                    }
                    return result;
                });
        module.hook(ImageView.class.getMethod("setImageBitmap", android.graphics.Bitmap.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    ImageView view = (ImageView) chain.getThisObject();
                    if (armed() && !Boolean.TRUE.equals(APPLYING.get())) {
                        track(view);
                        applyCover(view, "bitmap");
                    }
                    return result;
                });
        Log.w(TAG, "image crop hooks installed");
    }

    private static Float pinnedScale(View view) {
        Float media = PINNED_MEDIA_SCALE.get(view);
        if (media != null) return media;
        if (view instanceof ImageView) return PINNED_ZOOM.get(view);
        return null;
    }

    /**
     * Live Photo pages keep a full-bleed ImageView (sharp + baked blur) above a narrower
     * TextureView/SurfaceView. Zoom using the <b>narrowest</b> media slot, and hide the
     * full-bleed blur layers once the media view itself is scaled to cover — otherwise the
     * opaque baked-blur ImageView sits on top and still shows side bands.
     */
    static void coverAroundMediaSlot(View media, String why) {
        if (!mediaPinArmed() || media == null || !media.isAttachedToWindow()) return;
        View root = media.getRootView();
        if (!(root instanceof ViewGroup)) return;
        int[] slot = narrowestMediaSlot(root);
        if (slot == null) {
            int w = media.getWidth();
            int h = media.getHeight();
            if (w < 64 || h < 64) return;
            slot = new int[] {w, h};
        }
        int slotW = slot[0];
        int slotH = slot[1];
        boolean mediaCovers = media.getScaleX() > 1.05f ||
                (media.getWidth() >= root.getWidth() - 4 && media.getHeight() >= root.getHeight() - 4);
        ArrayDeque<View> queue = new ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        int zoomed = 0;
        int hidden = 0;
        while (!queue.isEmpty() && visited < 500) {
            View node = queue.removeFirst();
            visited++;
            if (node instanceof ImageView) {
                ImageView image = (ImageView) node;
                int w = image.getWidth();
                int h = image.getHeight();
                if (w >= slotW + 8 && h >= slotH * 3 / 4 &&
                        (long) w * h >= (long) root.getWidth() * root.getHeight() / 6L) {
                    track(image);
                    zoomToSlot(image, slotW, slotH, why + "-around");
                    zoomed++;
                    // When TextureView/SurfaceView already covers the window, hide opaque blur
                    // backdrops that would otherwise paint over the cropped media.
                    if (mediaCovers && hideBlurBackdrop(image)) hidden++;
                }
            }
            if (node instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) node;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child != null) queue.add(child);
                }
            }
        }
        if (zoomed > 0 || hidden > 0)
            diag("image " + why + " slot=" + slotW + "x" + slotH
                    + " zoomed=" + zoomed + " hidden=" + hidden
                    + " mediaScale=" + media.getScaleX());
    }

    private static boolean hideBlurBackdrop(ImageView image) {
        if (HIDDEN_ALPHA.containsKey(image)) {
            if (image.getAlpha() > 0.05f) image.setAlpha(0f);
            return true;
        }
        // Keep small chrome / avatar ImageViews; only full-bleed photo layers.
        View root = image.getRootView();
        if (root == null || image.getWidth() < root.getWidth() - 8) return false;
        HIDDEN_ALPHA.put(image, image.getAlpha() <= 0f ? 1f : image.getAlpha());
        image.setAlpha(0f);
        return true;
    }

    static void restoreHiddenBackdrops() {
        for (ImageView image : new java.util.ArrayList<>(HIDDEN_ALPHA.keySet())) {
            Float alpha = HIDDEN_ALPHA.remove(image);
            if (image != null && alpha != null) image.setAlpha(alpha);
        }
    }

    /** Prefer the narrowest large TextureView/SurfaceView — that matches the sharp content width. */
    private static int[] narrowestMediaSlot(View root) {
        if (!(root instanceof ViewGroup)) return null;
        int[] best = null;
        ArrayDeque<View> queue = new ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        int rootW = root.getWidth();
        int rootH = root.getHeight();
        while (!queue.isEmpty() && visited < 500) {
            View node = queue.removeFirst();
            visited++;
            if (node instanceof TextureView || node instanceof SurfaceView) {
                int w = node.getWidth();
                int h = node.getHeight();
                if (w > 64 && h > 64 && rootW > 2 && w < rootW - 8 && h >= rootH / 3) {
                    if (best == null || w < best[0] || (w == best[0] && h < best[1]))
                        best = new int[] {w, h};
                }
            }
            if (node instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) node;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child != null) queue.add(child);
                }
            }
        }
        return best;
    }

    private static void zoomToSlot(ImageView view, int slotW, int slotH, String why) {
        boolean held = Boolean.TRUE.equals(APPLYING.get());
        if (!held) APPLYING.set(Boolean.TRUE);
        try {
            int viewW = view.getWidth();
            int viewH = view.getHeight();
            if (viewW < 64 || viewH < 64 || slotW < 64 || slotH < 64) return;
            float zoom = Math.max(viewW / (float) slotW, viewH / (float) slotH);
            if (zoom <= 1.02f) {
                PINNED_ZOOM.remove(view);
                return;
            }
            unclipParents(view);
            view.setPivotX(viewW / 2f);
            view.setPivotY(viewH / 2f);
            PINNED_ZOOM.put(view, zoom);
            if (Math.abs(view.getScaleX() - zoom) > 0.01f) view.setScaleX(zoom);
            if (Math.abs(view.getScaleY() - zoom) > 0.01f) view.setScaleY(zoom);
            diag("image " + why + " live-slot-zoom=" + zoom
                    + " view=" + viewW + "x" + viewH
                    + " slot=" + slotW + "x" + slotH
                    + " " + view.getClass().getSimpleName());
        } finally {
            if (!held) APPLYING.set(Boolean.FALSE);
        }
    }

    /** ImageView center-crop / Live zoom — full crop-fill only. */
    private static boolean armed() {
        return ModuleSettings.douyinVideoCropFillEnabled && DouyinTargetPolicy.enabled();
    }

    /** Scale / alpha pins + blur hide shared with「仅裁切四周全缺」. */
    private static boolean mediaPinArmed() {
        return DouyinTargetPolicy.enabled()
                && (ModuleSettings.douyinVideoCropFillEnabled
                || ModuleSettings.douyinVideoFourSideCropEnabled);
    }

    private static void track(ImageView view) {
        if (!looksLikeMedia(view)) return;
        IMAGES.add(view);
        if (!LISTENED.add(view)) return;
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) {
                IMAGES.add((ImageView) v);
                schedule((ImageView) v, "attach");
            }
            public void onViewDetachedFromWindow(View v) {
                ImageView image = (ImageView) v;
                IMAGES.remove(image);
                PINNED_ZOOM.remove(image);
                Float alpha = HIDDEN_ALPHA.remove(image);
                if (alpha != null) image.setAlpha(alpha);
            }
        });
        view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l == or - ol && b - t == ob - ot) return;
            schedule((ImageView) v, "layout");
        });
    }

    private static void schedule(ImageView view, String why) {
        Runnable task = () -> applyCover(view, why);
        if (view.isAttachedToWindow()) view.post(task);
        else task.run();
    }

    private static void applyCover(ImageView view, String why) {
        if (!armed() || !view.isAttachedToWindow()) return;
        if (!looksLikeMedia(view)) return;
        if (Boolean.TRUE.equals(APPLYING.get())) return;
        APPLYING.set(Boolean.TRUE);
        try {
            Drawable drawable = view.getDrawable();
            if (drawable == null || drawable instanceof ColorDrawable || drawable instanceof GradientDrawable)
                return;
            int viewW = view.getWidth();
            int viewH = view.getHeight();
            if (viewW < 64 || viewH < 64) return;

            ImageView.ScaleType type = view.getScaleType();
            if (type != ImageView.ScaleType.CENTER_CROP && type != ImageView.ScaleType.MATRIX) {
                view.setScaleType(ImageView.ScaleType.CENTER_CROP);
                diag("image " + why + " scaleType=CENTER_CROP "
                        + viewW + "x" + viewH + " " + view.getClass().getSimpleName());
            }

            // Live Photo lightbox: full-bleed ImageView with baked-in blur sides around a narrower
            // sharp slot — zoom with the narrowest TextureView/SurfaceView so blur is pushed off.
            int[] slot = narrowestMediaSlot(view.getRootView());
            if (slot != null && slot[0] < viewW - 8) {
                zoomToSlot(view, slot[0], slot[1], why);
                if (PINNED_ZOOM.containsKey(view)) return;
            } else {
                PINNED_ZOOM.remove(view);
            }

            // View smaller than the window (inset photo slot) → scale like video TextureView.
            int[] cover = coverSize(view);
            if (cover == null) return;
            float coverScale = Math.max(cover[0] / (float) viewW, cover[1] / (float) viewH);
            if (coverScale <= 1.02f) {
                if (view.getScaleX() != 1f) view.setScaleX(1f);
                if (view.getScaleY() != 1f) view.setScaleY(1f);
                return;
            }
            // Same landscape 18% cap as video crop-fill (four-side-only does not use ImageView path).
            if (!DouyinPlayerTextureHooks.landscapeCoverAllowed(cover[0], cover[1], viewW, viewH)) {
                if (view.getScaleX() != 1f) view.setScaleX(1f);
                if (view.getScaleY() != 1f) view.setScaleY(1f);
                diag("image " + why + " landscape-cap skip view=" + viewW + "x" + viewH
                        + " cover=" + cover[0] + "x" + cover[1]);
                return;
            }
            unclipParents(view);
            view.setPivotX(viewW / 2f);
            view.setPivotY(viewH / 2f);
            if (Math.abs(view.getScaleX() - coverScale) > 0.01f) view.setScaleX(coverScale);
            if (Math.abs(view.getScaleY() - coverScale) > 0.01f) view.setScaleY(coverScale);
            diag("image " + why + " view-scale=" + coverScale
                    + " view=" + viewW + "x" + viewH
                    + " cover=" + cover[0] + "x" + cover[1]
                    + " " + view.getClass().getSimpleName());
        } finally {
            APPLYING.set(Boolean.FALSE);
        }
    }

    private static boolean looksLikeMedia(ImageView view) {
        int w = view.getWidth();
        int h = view.getHeight();
        // Before first layout, accept and wait for layout listener.
        if (w < 2 || h < 2) return view.getDrawable() != null;
        View root = view.getRootView();
        if (root == null || root.getWidth() < 2 || root.getHeight() < 2) return w > 200 && h > 200;
        return (long) w * h >= (long) root.getWidth() * root.getHeight() / 6L;
    }

    private static int[] coverSize(View view) {
        View root = view.getRootView();
        if (root != null && root.getWidth() > view.getWidth() + 2 && root.getHeight() > 2)
            return new int[] {root.getWidth(), root.getHeight()};
        View node = view;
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
        if (bestW > view.getWidth() + 2 && bestH > 2) return new int[] {bestW, bestH};
        return null;
    }

    private static void unclipParents(View view) {
        Object parent = view.getParent();
        View node = parent instanceof View ? (View) parent : null;
        // Keep ViewPager/RecyclerView clipping so swipe transitions don't bleed scaled layers.
        for (int i = 0; node != null && i < 2; i++) {
            String name = node.getClass().getName();
            if (name.contains("ViewPager") || name.contains("RecyclerView") ||
                    name.contains("ViewPager2") || name.contains("DmtViewPager")) break;
            if (node instanceof ViewGroup && UNCLIPPED.add(node)) {
                ViewGroup group = (ViewGroup) node;
                if (group.getClipChildren()) group.setClipChildren(false);
                if (group.getClipToPadding()) group.setClipToPadding(false);
            }
            Object next = node.getParent();
            node = next instanceof View ? (View) next : null;
        }
    }

    private static void diag(String message) {
        long now = android.os.SystemClock.uptimeMillis();
        long prev = LAST_DIAG_MS.get();
        if (now - prev < 1000L) return;
        if (!LAST_DIAG_MS.compareAndSet(prev, now)) return;
        Log.w(TAG, message);
    }
}
