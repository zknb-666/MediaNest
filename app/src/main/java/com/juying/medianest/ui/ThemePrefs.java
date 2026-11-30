package com.juying.medianest.ui;

import android.content.Context;
import android.content.SharedPreferences;

public final class ThemePrefs {
    private static final String FILE = "medianest_holo_theme";
    private static final String KEY = "theme";

    private ThemePrefs() {
    }

    public static ThemeChoice get(Context context) {
        return ThemeChoice.decode(context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .getString(KEY, ThemeChoice.DARK.key()));
    }

    public static void set(Context context, ThemeChoice choice) {
        ThemeChoice safe = choice == null ? ThemeChoice.DARK : choice;
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putString(KEY, safe.key()).apply();
    }
}
