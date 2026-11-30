package com.juying.medianest.ui;

import com.juying.medianest.app.BuildConfig;
import com.juying.medianest.app.R;

import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

/** Holo「更多」页。 */
public final class OfficialMoreActivity extends HoloActivity {

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_more_holo);
        enableActionBar(true);
        installActionBarInset();
        if (getActionBar() != null) {
            getActionBar().setTitle(R.string.title_more);
        }

        Button settings = (Button) findViewById(R.id.more_settings);
        settings.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(OfficialMoreActivity.this,
                        OfficialSettingsActivity.class));
            }
        });

        Button update = (Button) findViewById(R.id.more_update);
        update.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Ui.toast(OfficialMoreActivity.this,
                        "已是最新版本 V" + BuildConfig.VERSION_NAME);
            }
        });

        Button about = (Button) findViewById(R.id.more_about);
        about.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(OfficialMoreActivity.this, AboutActivity.class));
            }
        });

        TextView version = (TextView) findViewById(R.id.more_version);
        version.setText("聚映 MediaNest 版本号 " + BuildConfig.VERSION_NAME);
        settings.requestFocus();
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
