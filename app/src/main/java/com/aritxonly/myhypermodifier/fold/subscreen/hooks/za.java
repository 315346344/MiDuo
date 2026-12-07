package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import org.json.JSONObject;

/* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
/* loaded from: classes.dex */
public final class za {
    public boolean a = true;
    public String b = "";
    public boolean c = true;
    public String d = "crop";
    public boolean e = true;
    public int f = 1;
    public boolean g = false;
    public boolean h = true;
    public String i = "inner";
    public boolean j = false;
    public String k = "default";

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public static final class a implements d {
        public final JSONObject a;

        public a(JSONObject jSONObject) {
            this.a = jSONObject;
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.za.d
        public int a(String str, int i) {
            return this.a.optInt(str, i);
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.za.d
        public boolean b(String str, boolean z) {
            return this.a.optBoolean(str, z);
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.za.d
        public String c(String str, String str2) {
            return this.a.optString(str, str2);
        }
    }

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public static final class b implements d {
        public final SharedPreferences a;

        public b(SharedPreferences sharedPreferences) {
            this.a = sharedPreferences;
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.za.d
        public int a(String str, int i) {
            return this.a.getInt(str, i);
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.za.d
        public boolean b(String str, boolean z) {
            return this.a.getBoolean(str, z);
        }

        @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.za.d
        public String c(String str, String str2) {
            return this.a.getString(str, str2);
        }
    }

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public interface c {
        za a();
    }

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public interface d {
        int a(String str, int i);

        boolean b(String str, boolean z);

        String c(String str, String str2);
    }

    public static za c() {
        za zaVar = new za();
        File e = u20.e();
        zaVar.b = e == null ? "" : e.getAbsolutePath();
        return zaVar;
    }

    public static byte[] d(InputStream inputStream) throws Exception {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        byte[] bArr = new byte[8192];
        while (true) {
            int read = inputStream.read(bArr);
            if (read <= 0) {
                return byteArrayOutputStream.toByteArray();
            }
            byteArrayOutputStream.write(bArr, 0, read);
        }
    }

    public static za f() {
        File c2 = u20.c();
        if (c2 == null) {
            return null;
        }
        try {
            za i = i(new a(new JSONObject(j(c2))));
            i.k = "json:" + c2.getAbsolutePath();
            return i;
        } catch (Throwable unused) {
            return null;
        }
    }

    public static za g(SharedPreferences sharedPreferences) {
        if (sharedPreferences == null) {
            return null;
        }
        try {
            if (!sharedPreferences.contains("enabled") && !sharedPreferences.contains("video")) {
                return null;
            }
            za i = i(new b(sharedPreferences));
            i.k = "prefs";
            return i;
        } catch (Throwable unused) {
            return null;
        }
    }

    public static za h(final SharedPreferences sharedPreferences) {
        c[] cVarArr = {new c() { // from class: com.aritxonly.myhypermodifier.fold.subscreen.hooks.wa
            @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.za.c
            public final za a() {
                za f;
                f = za.f();
                return f;
            }
        }, new c() { // from class: com.aritxonly.myhypermodifier.fold.subscreen.hooks.xa
            @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.za.c
            public final za a() {
                za g;
                g = za.g(sharedPreferences);
                return g;
            }
        }, new c() { // from class: com.aritxonly.myhypermodifier.fold.subscreen.hooks.ya
            @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.za.c
            public final za a() {
                return za.c();
            }
        }};
        for (int i = 0; i < 3; i++) {
            za a2 = cVarArr[i].a();
            if (a2 != null) {
                return a2;
            }
        }
        return c();
    }

    public static za i(d dVar) {
        za zaVar = new za();
        zaVar.a = dVar.b("enabled", true);
        zaVar.b = l(dVar.c("video", ""));
        zaVar.c = dVar.b("mute", true);
        zaVar.d = dVar.c("fit", "crop");
        zaVar.e = dVar.b("fallback", true);
        zaVar.f = dVar.a("displayId", 1);
        zaVar.g = dVar.b("hidePreview", false);
        zaVar.h = dVar.b("toggleButton", true);
        zaVar.i = dVar.c("buttonPlacement", "inner");
        zaVar.j = dVar.b("startVideoOn", false);
        return zaVar;
    }

    public static String j(File file) throws Exception {
        FileInputStream fileInputStream = new FileInputStream(file);
        try {
            String str = new String(d(fileInputStream), "UTF-8");
            fileInputStream.close();
            return str;
        } catch (Throwable th) {
            try {
                fileInputStream.close();
            } catch (Throwable th2) {
                th.addSuppressed(th2);
            }
            if (th instanceof Exception) {
                throw (Exception) th;
            }
            throw new Exception(th);
        }
    }

    public static boolean k(String str) {
        if (str != null && !str.trim().isEmpty()) {
            File file = new File(str);
            if (file.isFile() && file.canRead()) {
                return true;
            }
        }
        return false;
    }

    public static String l(String str) {
        if (k(str)) {
            return str;
        }
        File e = u20.e();
        return e == null ? "" : e.getAbsolutePath();
    }

    public boolean e() {
        return !"fit".equals(this.d);
    }
}
