package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.TextView;

/* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
/* loaded from: classes.dex */
public final class ml0 extends TextView {
    public final float a;
    public final int b;
    public final a c;
    public final boolean d;
    public boolean e;
    public float f;
    public float g;
    public float h;
    public float i;
    public float j;
    public float k;
    public boolean l;

    public ml0(Context context, boolean z, a aVar, boolean z2) {
        super(context);
        this.c = aVar;
        this.d = z2;
        this.e = z;
        this.a = getResources().getDisplayMetrics().density;
        this.b = ViewConfiguration.get(context).getScaledTouchSlop();
        j();
        e(z);
    }

    public static String a(int i) {
        return (i < 0 || i >= 4) ? String.valueOf(i) : new String[]{"DOWN", "UP", "MOVE", "CANCEL"}[i];
    }

    public final boolean b(int i, int i2) {
        return getLeft() >= 0 && getLeft() <= i && getTop() >= 0 && getTop() <= i2;
    }

    public final void c(FrameLayout.LayoutParams layoutParams) {
        layoutParams.gravity = 8388693;
        layoutParams.rightMargin = l(16);
        layoutParams.bottomMargin = l(16);
    }

    public final void d(FrameLayout.LayoutParams layoutParams, int i, int i2) {
        layoutParams.gravity = 8388659;
        layoutParams.leftMargin = i;
        layoutParams.topMargin = i2;
    }

    @Override // android.view.View
    public boolean dispatchTouchEvent(MotionEvent motionEvent) {
        fq.f("按钮收到触摸 " + a(motionEvent.getActionMasked()) + " at (" + ((int) motionEvent.getX()) + "," + ((int) motionEvent.getY()) + ")");
        return super.dispatchTouchEvent(motionEvent);
    }

    public void e(boolean z) {
        setText(q(z));
        setBackground(r(z));
    }

    public final void f(MotionEvent motionEvent) {
        this.f = motionEvent.getRawX();
        this.g = motionEvent.getRawY();
        this.h = motionEvent.getRawX();
        this.i = motionEvent.getRawY();
        this.j = getTranslationX();
        this.k = getTranslationY();
        this.l = false;
        animate().scaleX(0.94f).scaleY(0.94f).setDuration(80L).start();
    }

    public final void g() {
        animate().scaleX(1.0f).scaleY(1.0f).setDuration(80L).start();
    }

    public void h() {
        if (getParent() instanceof View) {
            View view = (View) getParent();
            if (getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) getLayoutParams();
                if (o(layoutParams)) {
                    int max = Math.max(view.getWidth() - getWidth(), 0);
                    int max2 = Math.max(view.getHeight() - getHeight(), 0);
                    if (b(max, max2)) {
                        return;
                    }
                    d(layoutParams, Math.min(Math.max(getLeft(), 0), max), Math.min(Math.max(getTop(), 0), max2));
                    setLayoutParams(layoutParams);
                }
            }
        }
    }

    public final void i() {
        if (getParent() instanceof View) {
            View view = (View) getParent();
            int max = Math.max(view.getWidth() - getWidth(), 0);
            int max2 = Math.max(view.getHeight() - getHeight(), 0);
            int min = Math.min(Math.max((int) (getLeft() + getTranslationX()), 0), max);
            int min2 = Math.min(Math.max((int) (getTop() + getTranslationY()), 0), max2);
            setTranslationX(0.0f);
            setTranslationY(0.0f);
            if (getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) getLayoutParams();
                d(layoutParams, min, min2);
                setLayoutParams(layoutParams);
            }
            this.c.b(min, min2);
        }
    }

    public final void j() {
        setTextSize(13.0f);
        setTextColor(-1);
        setTypeface(getTypeface(), 1);
        setGravity(17);
        setIncludeFontPadding(false);
        setMinWidth(l(56));
        setMinHeight(l(34));
        setPadding(l(14), l(7), l(14), l(7));
        setClickable(true);
        setFocusable(false);
        setElevation(l(6));
        setContentDescription("切换外屏显示：视频或真实预览");
    }

    public final void k(MotionEvent motionEvent) {
        if (!this.l && Math.hypot(motionEvent.getRawX() - this.f, motionEvent.getRawY() - this.g) > this.b) {
            this.l = true;
            animate().cancel();
            setScaleX(1.0f);
            setScaleY(1.0f);
        }
        if (this.l) {
            if (this.d) {
                m(motionEvent);
            } else {
                setTranslationX(this.j + (motionEvent.getRawX() - this.f));
                setTranslationY(this.k + (motionEvent.getRawY() - this.g));
            }
        }
    }

    public final int l(int i) {
        return (int) (i * this.a);
    }

    public final void m(MotionEvent motionEvent) {
        int rawX = (int) (motionEvent.getRawX() - this.h);
        int rawY = (int) (motionEvent.getRawY() - this.i);
        if (rawX != 0 || rawY != 0) {
            this.c.c(rawX, rawY);
        }
        this.h = motionEvent.getRawX();
        this.i = motionEvent.getRawY();
    }

    public final void n() {
        animate().scaleX(1.0f).scaleY(1.0f).setDuration(80L).start();
        if (!this.l) {
            performClick();
        } else if (this.d) {
            this.c.d();
        } else {
            i();
        }
    }

    public final boolean o(FrameLayout.LayoutParams layoutParams) {
        int i = layoutParams.gravity;
        return ((8388611 & i) == 0 && (i & 8388613) == 0) ? false : true;
    }

    @Override // android.widget.TextView, android.view.View
    public boolean onTouchEvent(MotionEvent motionEvent) {
        int actionMasked = motionEvent.getActionMasked();
        if (actionMasked == 0) {
            f(motionEvent);
            return true;
        }
        if (actionMasked == 1) {
            n();
            return true;
        }
        if (actionMasked == 2) {
            k(motionEvent);
            return true;
        }
        if (actionMasked != 3) {
            return super.onTouchEvent(motionEvent);
        }
        g();
        return true;
    }

    public FrameLayout.LayoutParams p(int i, int i2) {
        FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(-2, -2);
        if (i < 0 || i2 < 0) {
            c(layoutParams);
            return layoutParams;
        }
        d(layoutParams, i, i2);
        return layoutParams;
    }

    @Override // android.view.View
    public boolean performClick() {
        super.performClick();
        boolean z = !this.e;
        this.e = z;
        e(z);
        this.c.a(this.e);
        return true;
    }

    public final String q(boolean z) {
        return z ? "视频" : "预览";
    }

    public final GradientDrawable r(boolean z) {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setCornerRadius(l(17));
        gradientDrawable.setColor((int) (z ? 3872994878L : 3862575674L));
        gradientDrawable.setStroke(l(1), 1509949439);
        return gradientDrawable;
    }

    public void setVideoOn(boolean z) {
        if (this.e == z) {
            return;
        }
        this.e = z;
        e(z);
    }

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public interface a {
        void a(boolean z);

        default void d() {
        }

        default void b(int i, int i2) {
        }

        default void c(int i, int i2) {
        }
    }
}
