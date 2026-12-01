package com.juying.medianest.ui;

import android.app.ActionBar;
import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.widget.EditText;

public class PlatformActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        applyContentTheme();
        if (!usesActionBar()) requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        LaunchUpdateChecker.onActivityResumed(this);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && moveFocusOutOfEditText(event.getKeyCode())) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    // EditText 会吞掉方向键做光标移动，电视遥控器需要上下键离开输入框
    private boolean moveFocusOutOfEditText(int keyCode) {
        int direction;
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            direction = View.FOCUS_DOWN;
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            direction = View.FOCUS_UP;
        } else {
            return false;
        }
        View focused = getCurrentFocus();
        if (!(focused instanceof EditText)) {
            return false;
        }
        View next = focused.focusSearch(direction);
        if (next == null || next == focused) {
            return false;
        }
        return next.requestFocus(direction);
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
