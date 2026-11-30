package com.juying.medianest.ui;

import com.juying.medianest.app.BuildConfig;
import com.juying.medianest.app.R;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

/** 聚映 MediaNest 关于页。 */
public final class AboutActivity extends HoloActivity {

    private static final String INTRO =
            "聚映 MediaNest 是一款面向电视大屏的第三方流媒体客户端，当前已适配飞牛影视与 Jellyfin，"
            + "支持媒体库浏览、剧集详情、收藏与已观看同步、直播、字幕及智能选流。"
            + "后续计划接入 Emby 等服务。";

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about_holo);
        ScrollView scroll = (ScrollView) findViewById(R.id.about_scroll);
        scroll.setNextFocusUpId(android.R.id.home);
        enableActionBar(true);
        installActionBarInset();
        if (getActionBar() != null) {
            getActionBar().setTitle(R.string.title_about);
        }

        TextView intro = (TextView) findViewById(R.id.about_intro);
        intro.setText(INTRO);
        TextView version = (TextView) findViewById(R.id.about_version);
        version.setText("聚映 MediaNest " + BuildConfig.VERSION_NAME);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) {
            View focused = getCurrentFocus();
            if (focused != null && focused.getId() == R.id.about_scroll) {
                View home = findViewById(android.R.id.home);
                if (home != null && home.requestFocus()) {
                    return true;
                }
                finish();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
