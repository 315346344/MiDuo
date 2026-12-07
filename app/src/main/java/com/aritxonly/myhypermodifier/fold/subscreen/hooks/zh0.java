package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Video on/off state shared by overlay + toggle buttons (ported from 18duo zh0). */
public abstract class zh0 {
    private static volatile boolean initialized;
    private static volatile boolean videoOn;
    private static volatile f20 activeOverlay;
    private static final List<ml0> toggles = new ArrayList<>();

    public enum Mode {
        VIDEO("视频"),
        PREVIEW("真实预览");

        public final String label;

        Mode(String label) {
            this.label = label;
        }

        public static Mode fromVideoOn(boolean on) {
            return on ? VIDEO : PREVIEW;
        }
    }

    public static void a(boolean enabled) {
        f20 overlay = activeOverlay;
        if (overlay != null) {
            overlay.c(enabled);
        }
    }

    public static void b(f20 overlay) {
        activeOverlay = overlay;
        overlay.c(videoOn);
    }

    public static void c(f20 overlay) {
        if (activeOverlay == overlay) {
            activeOverlay = null;
        }
    }

    public static void d(za config) {
        if (initialized) {
            return;
        }
        videoOn = config.j;
        initialized = true;
    }

    public static void e(ml0 toggle) {
        synchronized (toggles) {
            if (!toggles.contains(toggle)) {
                toggles.add(toggle);
            }
        }
        toggle.setVideoOn(videoOn);
    }

    public static void f(boolean enabled, String reason) {
        if (videoOn == enabled) {
            return;
        }
        videoOn = enabled;
        fq.f(reason + " → " + Mode.fromVideoOn(enabled).label);
        a(enabled);
        for (ml0 toggle : g()) {
            toggle.setVideoOn(enabled);
        }
    }

    public static List<ml0> g() {
        synchronized (toggles) {
            return new ArrayList<>(toggles);
        }
    }

    public static void h(ml0 toggle) {
        synchronized (toggles) {
            toggles.remove(toggle);
        }
    }

    public static boolean i() {
        return videoOn;
    }
}
