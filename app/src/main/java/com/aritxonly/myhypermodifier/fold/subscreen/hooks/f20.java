package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

/* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
/* loaded from: classes.dex */
public final class f20 {
    public final ViewGroup a;
    public final za b;
    public final int c;
    public final jn0 d;
    public ml0 e;
    public int f;
    public int g;

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public class b implements ViewTreeObserver.OnGlobalLayoutListener {
        public b() {
        }

        @Override // android.view.ViewTreeObserver.OnGlobalLayoutListener
        public void onGlobalLayout() {
            f20.this.h();
        }
    }

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public final class c implements ml0.a {
        public c() {
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.ml0.a
        public void a(boolean z) {
            zh0.f(z, "外屏按钮");
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.ml0.a
        public void b(int i, int i2) {
            f20.this.l(i, i2);
        }
    }

    public f20(ViewGroup viewGroup, za zaVar, int i) {
        this.a = viewGroup;
        this.b = zaVar;
        this.c = i;
        this.d = new jn0(viewGroup.getContext(), zaVar);
        n();
    }

    public void c(boolean z) {
        this.d.setVideoEnabled(z);
    }

    public final km0 d(km0 km0Var, int i, int i2) {
        km0 km0Var2 = new km0();
        km0Var2.a = i;
        km0Var2.b = i2;
        km0Var2.c = km0Var == null ? -1 : km0Var.c;
        km0Var2.d = km0Var != null ? km0Var.d : -1;
        return km0Var2;
    }

    public void e() {
        k();
        o();
        g();
        f();
        j();
    }

    public final void f() {
        this.a.getViewTreeObserver().addOnGlobalLayoutListener(new b());
    }

    public final void g() {
        za zaVar = this.b;
        if (!zaVar.h || "inner".equals(zaVar.i)) {
            return;
        }
        final ml0 ml0Var = new ml0(this.a.getContext(), zh0.i(), new c(), false);
        ml0Var.setTag("subscreen_video_toggle");
        this.a.addView(ml0Var, ml0Var.p(this.f, this.g));
        this.e = ml0Var;
        zh0.e(ml0Var);
        ml0Var.post(new Runnable() { // from class: com.aritxonly.myhypermodifier.fold.subscreen.hooks.e20
            @Override // java.lang.Runnable
            public final void run() {
                f20.this.i(ml0Var);
            }
        });
    }

    public void h() {
        if (this.d.getParent() == this.a && !p(this.a.getChildCount() - 1)) {
            this.d.bringToFront();
            ml0 ml0Var = this.e;
            if (ml0Var != null) {
                ml0Var.bringToFront();
            }
        }
    }

    public final void j() {
        StringBuilder sb = new StringBuilder("外屏视图已就位：displayId=");
        sb.append(this.c);
        sb.append(" videoOn=");
        sb.append(zh0.i());
        sb.append(" 外屏按钮=");
        sb.append(this.e != null);
        sb.append(" placement=");
        sb.append(this.b.i);
        fq.f(sb.toString());
    }

    public final void k() {
        this.d.setTag("subscreen_video_overlay");
        this.a.addView(this.d, new ViewGroup.LayoutParams(-1, -1));
        zh0.b(this);
    }

    public final void l(int i, int i2) {
        this.f = i;
        this.g = i2;
        if (km0.c(d(km0.a(), i, i2)) == null) {
            fq.g("外屏按钮位置保存失败：" + km0.e);
        } else {
            fq.f("外屏按钮位置已保存：(" + i + "," + i2 + ")");
        }
    }

    /* renamed from: m, reason: merged with bridge method [inline-methods] */
    public final void i(ml0 ml0Var) {
        ml0Var.h();
        int[] iArr = new int[2];
        ml0Var.getLocationOnScreen(iArr);
        fq.f("外屏按钮位置=[" + iArr[0] + "," + iArr[1] + "][" + (iArr[0] + ml0Var.getWidth()) + "," + (iArr[1] + ml0Var.getHeight()) + "] index=" + this.a.indexOfChild(ml0Var) + "/" + this.a.getChildCount());
    }

    public final void n() {
        km0 a2 = km0.a();
        this.f = a2 == null ? -1 : a2.a;
        this.g = a2 != null ? a2.b : -1;
    }

    public final void o() {
        this.d.addOnAttachStateChangeListener(new a());
    }

    public final boolean p(int i) {
        ml0 ml0Var = this.e;
        ViewGroup viewGroup = this.a;
        return ml0Var == null ? viewGroup.indexOfChild(this.d) == i : viewGroup.indexOfChild(ml0Var) == i && this.a.indexOfChild(this.d) == i - 1;
    }

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public class a implements View.OnAttachStateChangeListener {
        public a() {
        }

        @Override // android.view.View.OnAttachStateChangeListener
        public void onViewDetachedFromWindow(View view) {
            zh0.c(f20.this);
        }

        @Override // android.view.View.OnAttachStateChangeListener
        public void onViewAttachedToWindow(View view) {
        }
    }
}
