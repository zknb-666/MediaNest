package com.juying.medianest.ui;

import android.app.ActionBar;
import android.os.Bundle;
import android.view.Window;

public class HoloActivity extends ScaledActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(contentStyle());
        if (!usesActionBar()) {
            requestWindowFeature(Window.FEATURE_NO_TITLE);
        }
        super.onCreate(savedInstanceState);
    }

    protected int contentStyle() {
        return HoloTheme.contentStyle(ThemePrefs.get(this));
    }

    protected boolean usesActionBar() {
        return true;
    }

    protected void installActionBarInset() {
        android.view.View content = findViewById(android.R.id.content);
        if (content instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) content;
            if (group.getChildCount() > 0) {
                installActionBarInset(group.getChildAt(0));
            }
        }
    }

    protected void installActionBarInset(android.view.View root) {
        if (!(root instanceof DesignCanvasLayout)) {
            return;
        }
        final DesignCanvasLayout canvas = (DesignCanvasLayout) root;
        final ActionBar bar = getActionBar();
        final android.view.ViewTreeObserver.OnGlobalLayoutListener listener =
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        canvas.setTopInset(bar == null ? 0 : bar.getHeight());
                    }
                };
        root.getViewTreeObserver().addOnGlobalLayoutListener(listener);
    }

    protected void enableActionBar(boolean up) {
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setDisplayHomeAsUpEnabled(up);
            bar.setHomeButtonEnabled(up);
        }
    }
}
