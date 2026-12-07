package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;
import java.io.File;
import java.util.Locale;

/* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
/* loaded from: classes.dex */
public final class jn0 extends FrameLayout {
    public final TextureView a;
    public final za b;
    public MediaPlayer c;
    public int d;
    public int e;
    public boolean f;
    public boolean g;
    public boolean h;
    public boolean i;

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public final class a {
        public float a;
        public float b;
        public float c;
        public float d;
        public int e;
        public int f;

        public a() {
        }

        public String a(String str) {
            return String.format(Locale.ROOT, "transform video=%dx%d view=%dx%d fit=%s scale=(%.3f,%.3f) offset=(%d,%d)", Integer.valueOf(jn0.this.d), Integer.valueOf(jn0.this.e), Integer.valueOf(this.e), Integer.valueOf(this.f), str, Float.valueOf(this.a), Float.valueOf(this.b), Integer.valueOf((int) this.c), Integer.valueOf((int) this.d));
        }
    }

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public final class b implements TextureView.SurfaceTextureListener {
        public b() {
        }

        @Override // android.view.TextureView.SurfaceTextureListener
        public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int i, int i2) {
            fq.f("surfaceTexture available " + i + "x" + i2 + ", video=" + jn0.this.b.b);
            jn0.this.v(surfaceTexture);
        }

        @Override // android.view.TextureView.SurfaceTextureListener
        public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
            jn0.this.x();
            return true;
        }

        @Override // android.view.TextureView.SurfaceTextureListener
        public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int i, int i2) {
            jn0.this.A();
        }

        @Override // android.view.TextureView.SurfaceTextureListener
        public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
            jn0.this.t();
        }
    }

    public jn0(Context context, za zaVar) {
        super(context);
        this.d = 0;
        this.e = 0;
        this.f = false;
        this.g = false;
        this.h = true;
        this.i = false;
        this.b = zaVar;
        TextureView textureView = new TextureView(context);
        this.a = textureView;
        p();
        textureView.setSurfaceTextureListener(new b());
    }

    public final void A() {
        if (this.d <= 0 || this.e <= 0) {
            return;
        }
        float width = this.a.getWidth();
        float height = this.a.getHeight();
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        a l = l(width, height);
        Matrix matrix = new Matrix();
        matrix.setScale(l.a, l.b);
        matrix.postTranslate(l.c, l.d);
        this.a.setTransform(matrix);
        fq.f(l.a(this.b.d));
    }

    public final boolean B(String str) {
        if (str == null || str.trim().isEmpty()) {
            fq.g("视频路径为空，退回真实预览");
            return false;
        }
        File file = new File(str);
        if (file.isFile() && file.canRead()) {
            return true;
        }
        fq.g("视频不可读：" + str + "（exists=" + file.exists() + " readable=" + file.canRead() + "）");
        return false;
    }

    public final void k(String str, SurfaceTexture surfaceTexture) {
        try {
            x();
            MediaPlayer m = m(str, surfaceTexture);
            m.prepareAsync();
            this.c = m;
        } catch (Throwable th) {
            fq.d("prepare 失败：" + str, th);
            n();
        }
    }

    public final a l(float f, float f2) {
        float f3 = f / this.d;
        float f4 = f2 / this.e;
        float max = this.b.e() ? Math.max(f3, f4) : Math.min(f3, f4);
        a aVar = new a();
        aVar.a = max / f3;
        aVar.b = max / f4;
        aVar.c = (f - (this.d * max)) / 2.0f;
        aVar.d = (f2 - (this.e * max)) / 2.0f;
        aVar.e = (int) f;
        aVar.f = (int) f2;
        return aVar;
    }

    public final MediaPlayer m(final String str, SurfaceTexture surfaceTexture) throws Exception {
        MediaPlayer mediaPlayer = new MediaPlayer();
        mediaPlayer.setDataSource(str);
        mediaPlayer.setLooping(true);
        float f = this.b.c ? 0.0f : 1.0f;
        mediaPlayer.setVolume(f, f);
        mediaPlayer.setSurface(new Surface(surfaceTexture));
        mediaPlayer.setOnVideoSizeChangedListener((mediaPlayer2, i, i2) -> jn0.this.q(mediaPlayer2, i, i2));
        mediaPlayer.setOnPreparedListener(mediaPlayer2 -> jn0.this.r(mediaPlayer2));
        mediaPlayer.setOnErrorListener((mediaPlayer2, i, i2) -> jn0.this.s(str, mediaPlayer2, i, i2));
        return mediaPlayer;
    }

    public final void n() {
        this.i = true;
        if (this.b.e) {
            setVisibility(8);
        }
    }

    public final void o() {
        u();
        setVisibility(4);
        fq.f("视频层隐藏，露出真实预览");
    }

    @Override // android.view.ViewGroup, android.view.View
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        fq.f("overlay attached, size=" + getWidth() + "x" + getHeight() + ", fit=" + this.b.d + ", mute=" + this.b.c);
    }

    @Override // android.view.ViewGroup, android.view.View
    public void onDetachedFromWindow() {
        w();
        super.onDetachedFromWindow();
    }

    @Override // android.view.View
    public void onSizeChanged(int i, int i2, int i3, int i4) {
        super.onSizeChanged(i, i2, i3, i4);
        A();
    }

    @Override // android.view.View
    public void onWindowVisibilityChanged(int i) {
        super.onWindowVisibilityChanged(i);
        if (i == 0 && this.h) {
            z();
        }
    }

    public final void p() {
        setBackgroundColor(-16777216);
        setClickable(false);
        setFocusable(false);
        this.a.setClickable(false);
        this.a.setAlpha(0.0f);
        addView(this.a, new FrameLayout.LayoutParams(-1, -1, 119));
    }

    public final /* synthetic */ void q(MediaPlayer mediaPlayer, int i, int i2) {
        this.d = i;
        this.e = i2;
        fq.f("video size " + i + "x" + i2);
        A();
    }

    public final /* synthetic */ void r(MediaPlayer mediaPlayer) {
        fq.f("prepared, userEnabled=" + this.h);
        if (this.h) {
            mediaPlayer.start();
        }
        A();
    }

    public final /* synthetic */ boolean s(String str, MediaPlayer mediaPlayer, int i, int i2) {
        fq.d("MediaPlayer error what=" + i + " extra=" + i2 + " path=" + str, null);
        n();
        return true;
    }

    public void setVideoEnabled(boolean z) {
        if (this.g) {
            return;
        }
        this.h = z;
        if (!z) {
            o();
        } else if (this.i && this.b.e) {
            fq.g("视频之前加载失败，无法切回视频");
        } else {
            y();
        }
    }

    public final void t() {
        if (this.f) {
            return;
        }
        this.f = true;
        this.a.setAlpha(1.0f);
        fq.f("first frame rendered");
    }

    public final void u() {
        try {
            MediaPlayer mediaPlayer = this.c;
            if (mediaPlayer == null || !mediaPlayer.isPlaying()) {
                return;
            }
            this.c.pause();
        } catch (Throwable unused) {
        }
    }

    public final void v(SurfaceTexture surfaceTexture) {
        String str = this.b.b;
        if (B(str)) {
            k(str, surfaceTexture);
        } else {
            n();
        }
    }

    public void w() {
        this.g = true;
        x();
    }

    public final void x() {
        try {
            MediaPlayer mediaPlayer = this.c;
            if (mediaPlayer != null) {
                if (mediaPlayer.isPlaying()) {
                    this.c.stop();
                }
                this.c.reset();
                this.c.release();
            }
        } catch (Throwable unused) {
        }
        this.c = null;
    }

    public final void y() {
        setVisibility(0);
        z();
        fq.f("视频层显示");
    }

    public final void z() {
        try {
            MediaPlayer mediaPlayer = this.c;
            if (mediaPlayer == null || mediaPlayer.isPlaying()) {
                return;
            }
            this.c.start();
        } catch (Throwable unused) {
        }
    }
}
