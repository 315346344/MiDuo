package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
/* loaded from: classes.dex */
public abstract class u20 {
    public static final String[] a = {"/storage/emulated/0/Download/SubScreenVideo", "/sdcard/Download/SubScreenVideo", "/storage/emulated/0/Movies/SubScreenVideo", "/sdcard/Movies/SubScreenVideo"};

    /* compiled from: r8-map-id-50e7d2802314477317e1247be1777ed50b4afc644ded061733bbb1f404c5b2e0 */
    public interface a {
        boolean a(File file);
    }

    public static List a(String str) {
        ArrayList arrayList = new ArrayList(a.length);
        int i = 0;
        while (true) {
            String[] strArr = a;
            if (i >= strArr.length) {
                return arrayList;
            }
            arrayList.add(new File(strArr[i], str));
            i++;
        }
    }

    public static List b() {
        ArrayList arrayList = new ArrayList();
        for (String str : a) {
            File[] listFiles = new File(str).listFiles();
            if (listFiles != null) {
                for (File file : listFiles) {
                    if (g(file)) {
                        arrayList.add(file);
                    }
                }
            }
        }
        return arrayList;
    }

    public static File c() {
        File file = null;
        for (String str : a) {
            File[] listFiles = new File(str).listFiles();
            if (listFiles != null) {
                for (File file2 : listFiles) {
                    if (h(file2)) {
                        file = i(file, file2);
                    }
                }
            }
        }
        return file;
    }

    public static File d() {
        return f(l(), new a() { // from class: com.aritxonly.myhypermodifier.fold.subscreen.hooks.t20
            @Override // com.aritxonly.myhypermodifier.fold.subscreen.hooks.u20.a
            public final boolean a(File file) {
                return file.isFile();
            }
        });
    }

    public static File e() {
        Iterator it = b().iterator();
        File file = null;
        while (it.hasNext()) {
            file = j(file, (File) it.next());
        }
        return file;
    }

    public static File f(List list, a aVar) {
        Iterator it = list.iterator();
        while (it.hasNext()) {
            File file = (File) it.next();
            if (aVar.a(file)) {
                return file;
            }
        }
        return null;
    }

    public static boolean g(File file) {
        return file.isFile() && file.canRead() && file.getName().toLowerCase(Locale.ROOT).endsWith(".mp4");
    }

    public static boolean h(File file) {
        if (file.isFile() && file.canRead()) {
            String lowerCase = file.getName().toLowerCase(Locale.ROOT);
            if (lowerCase.startsWith("config") && lowerCase.endsWith(".json")) {
                return true;
            }
        }
        return false;
    }

    public static File i(File file, File file2) {
        if (file == null) {
            return file2;
        }
        long lastModified = file2.lastModified() - file.lastModified();
        return (lastModified <= 0 && !(lastModified == 0 && "config.json".equals(file2.getName()))) ? file : file2;
    }

    public static File j(File file, File file2) {
        if (file == null) {
            return file2;
        }
        long lastModified = file2.lastModified() - file.lastModified();
        return (lastModified > 0 || (lastModified == 0 && "clip.mp4".equals(file2.getName()))) ? file2 : file;
    }

    public static String k() {
        return a[0];
    }

    public static List l() {
        return a("ui.json");
    }
}
