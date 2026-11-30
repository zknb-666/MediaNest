package com.juying.medianest.ui;

import android.app.ActionBar;
import android.app.Activity;
import android.os.Bundle;
import android.view.Window;

public class PlatformActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        applyContentTheme();
        if (!usesActionBar()) requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
    }

    protected void applyContentTheme() {
        setTheme(contentStyle());
    }

    protected int contentStyle() {
        return HoloTheme.platformStyle(ThemePrefs.get(this));
    }

    protected boolean usesActionBar() {
        return true;
    }

    protected void enableActionBar(boolean up) {
        ActionBar bar = getActionBar();
        if (bar == null) return;
        bar.setDisplayHomeAsUpEnabled(up);
        bar.setHomeButtonEnabled(up);
    }
}
