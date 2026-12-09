package com.aritxonly.myhypermodifier;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Still / animated-photo crop-fill. Douyin often uses {@link ImageView} (or PhotoView) with
 * fit-center, leaving grey bars on a fold panel; force center-crop and, when the view itself is
 * smaller than the window, scale it to cover.
 */
final class DouyinImageCropHooks {
    private static final String TAG = "MiDuo-Crop";
    private static final Set<ImageView> IMAGES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<ImageView> LISTENED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<View> UNCLIPPED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final ThreadLocal<Boolean> APPLYING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final AtomicLong LAST_DIAG_MS = new AtomicLong();

    private DouyinImageCropHooks() {}

    static void install(XposedModule module) throws ReflectiveOperationException {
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

    private static boolean armed() {
        return ModuleSettings.douyinVideoCropFillEnabled && DouyinTargetPolicy.enabled();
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
                IMAGES.remove((ImageView) v);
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

            // View smaller than the window (inset photo slot) → scale like video TextureView.
            int[] cover = coverSize(view);
            if (cover == null) return;
            float coverScale = Math.max(cover[0] / (float) viewW, cover[1] / (float) viewH);
            if (coverScale <= 1.02f) {
                if (view.getScaleX() != 1f) view.setScaleX(1f);
                if (view.getScaleY() != 1f) view.setScaleY(1f);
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

    private static void diag(String message) {
        long now = android.os.SystemClock.uptimeMillis();
        long prev = LAST_DIAG_MS.get();
        if (now - prev < 1000L) return;
        if (!LAST_DIAG_MS.compareAndSet(prev, now)) return;
        Log.w(TAG, message);
    }
}
