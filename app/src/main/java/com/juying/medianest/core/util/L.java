package com.juying.medianest.core.util;

import android.util.Log;

public final class L {
    private static final String TAG = "FnTV";

    public static void d(String where, String msg) {
        Log.d(TAG, line(where, msg));
    }

    public static void i(String where, String msg) {
        Log.i(TAG, line(where, msg));
    }

    public static void w(String where, String msg) {
        Log.w(TAG, line(where, msg));
    }

    public static void e(String where, String msg, Throwable t) {
        String error = t == null ? "" : " " + t.getClass().getName() + ": " + Sensitive.sanitize(t.getMessage());
        Log.e(TAG, line(where, msg) + error);
    }

    public static void e(String where, String msg) {
        Log.e(TAG, line(where, msg));
    }

    private static String line(String where, String msg) {
        return "[" + Sensitive.sanitize(where) + "] " + Sensitive.sanitize(msg);
    }

    private L() {
    }
}
