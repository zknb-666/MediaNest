package com.juying.medianest.ui;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/** Activity base class that renders all content on the shared 1920x1080 design canvas. */
public class ScaledActivity extends Activity {

    @Override
    public void setContentView(int layoutResID) {
        FrameLayout tempParent = new FrameLayout(this);
        View content = LayoutInflater.from(this).inflate(layoutResID, tempParent, false);
        setContentView(content);
    }

    @Override
    public void setContentView(View view) {
        if (view == null) {
            super.setContentView((View) null);
            return;
        }
        if (view instanceof DesignCanvasLayout) {
            super.setContentView(view);
            return;
        }
        super.setContentView(UiScale.wrap(this, view));
    }

    @Override
    public void setContentView(View view, ViewGroup.LayoutParams params) {
        if (view == null) {
            super.setContentView((View) null, params);
            return;
        }
        View content = view instanceof DesignCanvasLayout ? view : UiScale.wrap(this, view);
        super.setContentView(content, UiScale.convertLayoutParams(params));
    }
}
