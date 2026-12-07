package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import org.json.JSONObject;

/** Button position persistence via ui.json (ported from 18duo km0). */
public final class km0 {
    public static volatile String e = "";
    public int a = -1;
    public int b = -1;
    public int c = -1;
    public int d = -1;

    public static final class Snapshot {
        public static final String[] KEYS = {"btnX", "btnY", "innerX", "innerY"};
        public final int[] values = new int[KEYS.length];

        public static Snapshot from(km0 pos) {
            Snapshot snap = new Snapshot();
            snap.values[0] = pos.a;
            snap.values[1] = pos.b;
            snap.values[2] = pos.c;
            snap.values[3] = pos.d;
            return snap;
        }

        public void applyTo(km0 pos) {
            pos.a = values[0];
            pos.b = values[1];
            pos.c = values[2];
            pos.d = values[3];
        }

        public void read(JSONObject json) {
            for (int i = 0; i < KEYS.length; i++) {
                values[i] = json.optInt(KEYS[i], -1);
            }
        }

        public void write(JSONObject json) throws Exception {
            for (int i = 0; i < KEYS.length; i++) {
                json.put(KEYS[i], values[i]);
            }
        }
    }

    public static km0 a() {
        File file = u20.d();
        if (file == null) {
            return null;
        }
        try {
            JSONObject json = new JSONObject(b(file));
            Snapshot snap = new Snapshot();
            snap.read(json);
            km0 pos = new km0();
            snap.applyTo(pos);
            return pos;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String b(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file)) {
            return new String(e(in), "UTF-8");
        }
    }

    public static File c(km0 pos) {
        String json = d(pos);
        if (json == null) {
            return null;
        }
        StringBuilder errors = new StringBuilder();
        for (Object item : u20.l()) {
            File file = (File) item;
            try {
                return f(file, json);
            } catch (Throwable th) {
                errors.append(file.getAbsolutePath())
                        .append(" → ")
                        .append(th.getClass().getSimpleName())
                        .append("; ");
            }
        }
        e = errors.toString();
        return null;
    }

    public static String d(km0 pos) {
        try {
            JSONObject json = new JSONObject();
            Snapshot.from(pos).write(json);
            json.put("updatedAt", System.currentTimeMillis());
            return json.toString(2);
        } catch (Throwable th) {
            e = "序列化失败: " + th;
            return null;
        }
    }

    public static byte[] e(InputStream inputStream) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        while (true) {
            int read = inputStream.read(buf);
            if (read <= 0) {
                return out.toByteArray();
            }
            out.write(buf, 0, read);
        }
    }

    public static File f(File file, String content) throws Exception {
        File parent = file.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes("UTF-8"));
        }
        return file;
    }
}
