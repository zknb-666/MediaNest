package com.juying.medianest.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import com.juying.medianest.app.R;

public final class HoloTheme {
    public static final int PLAYER_STYLE = R.style.PlayerTheme;
    public static final int BOOTSTRAP_STYLE = R.style.Native_Bootstrap;

    private HoloTheme() {
    }

    public static int contentStyle(ThemeChoice choice) {
        return choice == ThemeChoice.LIGHT
                ? R.style.AppTheme_HoloLight : R.style.AppTheme_HoloDark;
    }

    public static int platformStyle(ThemeChoice choice) {
        return choice == ThemeChoice.LIGHT
                ? R.style.AppTheme_NativeLight : R.style.AppTheme_NativeDark;
    }

    public static void restart(Context context) {
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (launch == null) {
            launch = new Intent(context, BootstrapActivity.class);
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        context.startActivity(launch);
        if (context instanceof Activity) {
            ((Activity) context).finish();
        }
    }
}
