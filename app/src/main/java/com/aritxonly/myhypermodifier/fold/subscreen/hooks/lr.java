package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.io.File;

/* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
/* loaded from: classes.dex */
public final class lr {
    public static volatile lr f;
    public final Activity a;
    public Dialog b;
    public ml0 c;
    public int d = -1;
    public int e = -1;

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public final class a implements ml0.a {
        public a() {
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.ml0.a
        public void a(boolean z) {
            zh0.f(z, "内屏按钮");
            if (lr.this.c != null) {
                ml0 ml0Var = lr.this.c;
                final lr lrVar = lr.this;
                ml0Var.post(new Runnable() { // from class: com.aritxonly.myhypermodifier.fold.subscreen.hooks.kr
                    @Override // java.lang.Runnable
                    public final void run() {
                        lr.this.u();
                    }
                });
            }
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.ml0.a
        public void c(int i, int i2) {
            lr.this.t(i, i2);
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.ml0.a
        public void d() {
            lr.this.x();
        }
    }

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public final class b {
        public final int a;
        public final int b;
        public final int c;
        public final int d;
        public final int e;
        public final int f;

        public b() {
            int[] i = lr.this.i();
            int i2 = i[0];
            this.c = i2;
            int i3 = i[1];
            this.d = i3;
            int i4 = lr.this.a.getResources().getDisplayMetrics().widthPixels;
            this.a = i4;
            int i5 = lr.this.a.getResources().getDisplayMetrics().heightPixels;
            this.b = i5;
            this.e = Math.max(i4 - i2, 0);
            this.f = Math.max(i5 - i3, 0);
        }
    }

    public lr(Activity activity) {
        this.a = activity;
    }

    public static void q() {
        lr lrVar = f;
        if (lrVar == null) {
            return;
        }
        f = null;
        lrVar.p();
        fq.f("内屏按钮已移除");
    }

    public static boolean z(Activity activity) {
        Dialog dialog;
        lr lrVar = f;
        if (lrVar != null && lrVar.a == activity && (dialog = lrVar.b) != null && dialog.isShowing()) {
            return true;
        }
        try {
            lr lrVar2 = new lr(activity);
            if (!lrVar2.y()) {
                lrVar2.p();
                return false;
            }
            if (lrVar != null && lrVar.a != activity) {
                lrVar.p();
            }
            f = lrVar2;
            return true;
        } catch (Throwable th) {
            fq.d("内屏按钮创建失败", th);
            return false;
        }
    }

    public final FrameLayout.LayoutParams A() {
        return new FrameLayout.LayoutParams(-2, -2);
    }

    public final void h(Dialog dialog, ml0 ml0Var) {
        dialog.show();
        this.b = dialog;
        this.c = ml0Var;
        zh0.e(ml0Var);
        ml0Var.post(new Runnable() { // from class: com.aritxonly.myhypermodifier.fold.subscreen.hooks.jr
            @Override // java.lang.Runnable
            public final void run() {
                lr.this.u();
            }
        });
        fq.f("内屏按钮已显示");
    }

    public final int[] i() {
        ml0 ml0Var = this.c;
        if (ml0Var == null) {
            return new int[]{r(56), r(34)};
        }
        int width = ml0Var.getWidth();
        ml0 ml0Var2 = this.c;
        int width2 = width > 0 ? ml0Var2.getWidth() : ml0Var2.getMeasuredWidth();
        int height = this.c.getHeight();
        ml0 ml0Var3 = this.c;
        int height2 = height > 0 ? ml0Var3.getHeight() : ml0Var3.getMeasuredHeight();
        if (width2 <= 0) {
            width2 = r(56);
        }
        if (height2 <= 0) {
            height2 = r(34);
        }
        return new int[]{width2, height2};
    }

    public final int j(int i, int i2) {
        return Math.min(Math.max(i, 0), i2);
    }

    public final km0 k(km0 km0Var) {
        km0 km0Var2 = new km0();
        km0Var2.a = km0Var == null ? -1 : km0Var.a;
        km0Var2.b = km0Var != null ? km0Var.b : -1;
        km0Var2.c = this.d;
        km0Var2.d = this.e;
        return km0Var2;
    }

    public final void l(Window window) {
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(0));
        window.addFlags(296);
        window.setDimAmount(0.0f);
        WindowManager.LayoutParams attributes = window.getAttributes();
        attributes.width = -2;
        attributes.height = -2;
        attributes.gravity = 8388659;
        attributes.x = 0;
        attributes.y = 0;
        attributes.windowAnimations = 0;
        window.setAttributes(attributes);
    }

    public final ml0 m() {
        return new ml0(this.a, zh0.i(), new a(), true);
    }

    public final FrameLayout n() {
        FrameLayout frameLayout = new FrameLayout(this.a);
        frameLayout.setBackgroundColor(0);
        return frameLayout;
    }

    public final Dialog o() {
        Dialog dialog = new Dialog(this.a, android.R.style.Theme_Dialog);
        dialog.requestWindowFeature(1);
        return dialog;
    }

    public final void p() {
        ml0 ml0Var = this.c;
        if (ml0Var != null) {
            zh0.h(ml0Var);
        }
        try {
            Dialog dialog = this.b;
            if (dialog != null) {
                dialog.dismiss();
            }
        } catch (Throwable unused) {
        }
        this.b = null;
        this.c = null;
    }

    public final int r(int i) {
        return (int) (i * this.a.getResources().getDisplayMetrics().density);
    }

    public final String s(int i, int i2, b bVar) {
        return "内屏按钮位置 (" + i + "," + i2 + ") 尺寸 " + bVar.c + "x" + bVar.d + "，屏幕 " + bVar.a + "x" + bVar.b;
    }

    public final void t(int i, int i2) {
        Window window;
        Dialog dialog = this.b;
        if (dialog == null || this.c == null || (window = dialog.getWindow()) == null) {
            return;
        }
        b bVar = new b();
        this.d = j(this.d + i, bVar.e);
        this.e = j(this.e + i2, bVar.f);
        WindowManager.LayoutParams attributes = window.getAttributes();
        attributes.x = this.d;
        attributes.y = this.e;
        window.setAttributes(attributes);
    }

    public final void u() {
        Window window;
        Dialog dialog = this.b;
        if (dialog == null || this.c == null || (window = dialog.getWindow()) == null) {
            return;
        }
        b bVar = new b();
        int i = this.d;
        int j = i >= 0 ? j(i, bVar.e) : Math.max((bVar.a - bVar.c) - r(16), 0);
        int i2 = this.e;
        int j2 = i2 >= 0 ? j(i2, bVar.f) : r(16);
        this.d = j;
        this.e = j2;
        window.setLayout(bVar.c, bVar.d);
        v(window, j, j2);
        fq.f(s(j, j2, bVar));
    }

    public final void v(Window window, int i, int i2) {
        WindowManager.LayoutParams attributes = window.getAttributes();
        attributes.gravity = 8388659;
        attributes.x = i;
        attributes.y = i2;
        window.setAttributes(attributes);
    }

    public final void w() {
        km0 a2 = km0.a();
        this.d = a2 == null ? -1 : a2.c;
        this.e = a2 != null ? a2.d : -1;
    }

    public final void x() {
        File c = km0.c(k(km0.a()));
        if (c == null) {
            fq.g("内屏按钮位置保存失败：" + km0.e);
            return;
        }
        fq.f("内屏按钮位置已保存：(" + this.d + "," + this.e + ") → " + c.getAbsolutePath());
    }

    public final boolean y() {
        Dialog dialog = this.b;
        if (dialog != null && dialog.isShowing()) {
            return true;
        }
        w();
        Dialog o = o();
        FrameLayout n = n();
        ml0 m = m();
        n.addView(m, A());
        o.setContentView(n);
        o.setCanceledOnTouchOutside(false);
        l(o.getWindow());
        h(o, m);
        return true;
    }
}
