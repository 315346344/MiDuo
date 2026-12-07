package com.aritxonly.myhypermodifier.fold.subscreen.hooks;

import android.util.Log;
import io.github.libxposed.api.XposedInterface;

/** Hook logging bridge (ported from 18duo fq). */
public abstract class fq {
    private static final String TAG = "MiDuo-Subscreen";

    public static volatile XposedInterface xposed;

    public static void a(XposedInterface xposedInterface) {
        xposed = xposedInterface;
    }

    public static void d(String str, Throwable th) {
        Log.e(TAG, str, th);
        logToXposed(6, "E: " + str + detail(th));
    }

    public static void f(String str) {
        Log.i(TAG, str);
        logToXposed(4, str);
    }

    public static void g(String str) {
        Log.w(TAG, str);
        logToXposed(5, "W: " + str);
    }

    private static String detail(Throwable th) {
        if (th == null) {
            return "";
        }
        return " | " + th.getClass().getSimpleName() + ": " + th.getMessage();
    }

    private static void logToXposed(int priority, String message) {
        XposedInterface iface = xposed;
        if (iface == null) {
            return;
        }
        try {
            iface.log(priority, TAG, message);
        } catch (Throwable ignored) {
        }
    }
}
