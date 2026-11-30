package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;
import com.juying.medianest.core.util.L;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.Json;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.usecase.MediaUseCases;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Holo「设置」页。
 *
 * 选项先写 SharedPreferences("official_settings") 作为本地缓存，再回写服务端：
 * 首选语言走 GET/POST /user/info 的 lan、audio_lan，卡片显示项走 /user/getData|setData 的
 * list:card:setting。进入页面时以服务端为准回读；服务端不可达则沿用本地值。
 * 界面主题只保存在 ThemePrefs，不参与服务端同步。
 */
public final class OfficialSettingsActivity extends HoloActivity {

    private static final String PREFS = "official_settings";
    /** 设置变更后置位，首页 onResume 据此重建卡片（如「已观看」标记）。 */
    static boolean settingsChanged = false;
    private static final String KEY_SUBTITLE_LANG = "subtitle_lang";
    private static final String KEY_AUDIO_LANG = "audio_lang";
    private static final String KEY_SCORE = "score";
    private static final String KEY_WATCHED = "watched";
    private static final String KEY_RESOLUTION = "resolution";

    /** 账号级配置键：列表卡片上的评分/分辨率/已观看显示项，网页端设置页共用同一份数据。 */
    private static final String USER_DATA_LIST_CARD = "list:card:setting";
    /** 语言选项索引 0/1/2 对应的服务端取值；空串即「任意语言」。 */
    private static final String[] LANG_CODES = {"", "zh-CN", "en"};

    private SharedPreferences prefs;
    private ConfigRepository store;
    private int nextViewId = 0x30000;
    private View initialFocus;
    private boolean updatingFromServer;

    /** 开关与它联动显示的行内标记，回读服务端后原地刷新。 */
    private final Map<String, Switch> switchViews = new HashMap<String, Switch>();
    private final Map<String, View[]> switchLinked = new HashMap<String, View[]>();
    private final Map<String, RadioGroup> languageGroups =
            new HashMap<String, RadioGroup>();
    /** 本次进入页面后被用户改过的键：回包晚到时不能覆盖这些刚改的值。 */
    private final Set<String> userTouched = new HashSet<String>();

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        store = App.from(this).config();
        setContentView(build());
        enableActionBar(true);
        installActionBarInset();
        if (getActionBar() != null) {
            getActionBar().setTitle(R.string.title_settings);
        }
        if (initialFocus != null) {
            initialFocus.post(new Runnable() {
                public void run() {
                    initialFocus.requestFocus();
                }
            });
        }
        syncFromServer();
    }

    private int newId() {
        return nextViewId++;
    }

    private View build() {
        DesignCanvasLayout root = new DesignCanvasLayout(this);
        root.setBackgroundColor(HoloWidgets.color(this, R.attr.holoBackground));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(100, 64, 100, 100);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content.addView(buildPlaybackPanel());
        LinearLayout.LayoutParams appearanceLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        appearanceLp.topMargin = 72;
        content.addView(buildAppearancePanel(), appearanceLp);
        return root;
    }

    // ---------------- 播放偏好 ----------------

    private View buildPlaybackPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        panel.addView(heading("播放偏好"));
        panel.addView(description("优先下载及使用首选语言的字幕，播放时可切换至其他语言。"),
                verticalMargins(16, 32));
        panel.addView(subheading("首选字幕语言"));
        panel.addView(buildLanguageGroup(KEY_SUBTITLE_LANG,
                prefs.getInt(KEY_SUBTITLE_LANG, 1)), verticalMargins(16, 40));
        panel.addView(subheading("首选音频语言"));
        panel.addView(buildLanguageGroup(KEY_AUDIO_LANG,
                prefs.getInt(KEY_AUDIO_LANG, 1)), verticalMargins(16, 0));
        return panel;
    }

    private RadioGroup buildLanguageGroup(final String key, int selected) {
        final RadioGroup group = new RadioGroup(this);
        group.setOrientation(RadioGroup.VERTICAL);
        String[] values = {"任意语言", "简体中文", "English"};
        int checkedId = View.NO_ID;
        for (int i = 0; i < values.length; i++) {
            final int value = i;
            RadioButton button = new RadioButton(this);
            button.setId(newId());
            button.setText(values[i]);
            button.setTextSize(TypedValue.COMPLEX_UNIT_PX, 36);
            button.setTextColor(HoloWidgets.color(this, R.attr.holoText));
            button.setPadding(32, 16, 32, 16);
            HoloWidgets.setBackground(button, R.attr.holoRowBackground);
            button.setTag(new OptionTag(key, value));
            if (initialFocus == null && KEY_SUBTITLE_LANG.equals(key) && i == 0) {
                initialFocus = button;
            }
            group.addView(button, new RadioGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 112));
            if (selected == i) {
                checkedId = button.getId();
            }
        }
        languageGroups.put(key, group);
        group.check(checkedId);
        group.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup buttons, int checkedId) {
                if (updatingFromServer || checkedId == View.NO_ID) {
                    return;
                }
                RadioButton selectedButton = (RadioButton) buttons.findViewById(checkedId);
                OptionTag option = (OptionTag) selectedButton.getTag();
                prefs.edit().putInt(key, option.value).commit();
                userTouched.add(key);
                syncLanguageToServer();
            }
        });
        return group;
    }

    private void refreshCheckRows(String key) {
        final RadioGroup group = languageGroups.get(key);
        if (group == null) {
            return;
        }
        int selected = prefs.getInt(key, 1);
        updatingFromServer = true;
        for (int i = 0; i < group.getChildCount(); i++) {
            OptionTag option = (OptionTag) group.getChildAt(i).getTag();
            if (option.value == selected) {
                group.check(group.getChildAt(i).getId());
                break;
            }
        }
        updatingFromServer = false;
    }

    // ---------------- 服务端同步 ----------------

    /** 进入页面时回读服务端为准；任一接口不可达时该部分保留本地值。 */
    private void syncFromServer() {
        final ServerConfig cfg = currentConfig();
        if (cfg == null || "JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
            return;
        }
        final MediaUseCases nas = App.from(this).useCases(cfg);
        new Thread(new Runnable() {
            public void run() {
                String lan = null;
                String audioLan = null;
                String card = null;
                boolean reachable = false;
                try {
                    Map<String, String> info = nas.fetchUserPrefs(cfg);
                    lan = info.get("lan");
                    audioLan = info.get("audio_lan");
                    reachable = true;
                } catch (FnException ex) {
                    L.w("OfficialSettings", "读取首选语言失败，沿用本地：" + ex.getMessage());
                }
                try {
                    card = nas.fetchUserData(cfg, USER_DATA_LIST_CARD);
                    reachable = true;
                } catch (FnException ex) {
                    L.w("OfficialSettings", "读取卡片显示配置失败，沿用本地：" + ex.getMessage());
                }
                final String fLan = lan;
                final String fAudioLan = audioLan;
                final String fCard = card;
                final boolean showOffline = !reachable;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (isFinishing()) {
                            return;
                        }
                        applyServerPrefs(fLan, fAudioLan, fCard);
                        if (showOffline) {
                            Toast.makeText(OfficialSettingsActivity.this,
                                    "无法连接服务器，已使用本地设置", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    /** 服务端值覆盖本地缓存并原地刷新控件；用户本次刚改过的键不覆盖（防止回包晚到冲掉操作）。 */
    private void applyServerPrefs(String lan, String audioLan, String cardJson) {
        boolean changed = false;
        boolean languageChanged = false;
        if (lan != null && !userTouched.contains(KEY_SUBTITLE_LANG)) {
            int index = langIndex(lan);
            if (prefs.getInt(KEY_SUBTITLE_LANG, 1) != index) {
                prefs.edit().putInt(KEY_SUBTITLE_LANG, index).commit();
                changed = true;
            }
            languageChanged = true;
        }
        if (audioLan != null && !userTouched.contains(KEY_AUDIO_LANG)) {
            int index = langIndex(audioLan);
            if (prefs.getInt(KEY_AUDIO_LANG, 1) != index) {
                prefs.edit().putInt(KEY_AUDIO_LANG, index).commit();
                changed = true;
            }
            languageChanged = true;
        }
        if (languageChanged) {
            refreshCheckRows(KEY_SUBTITLE_LANG);
            refreshCheckRows(KEY_AUDIO_LANG);
        }
        if (cardJson != null && cardJson.length() > 0) {
            Map<String, Object> card;
            try {
                card = Json.parseObject(cardJson);
            } catch (RuntimeException ex) {
                L.w("OfficialSettings", "服务端卡片配置不是合法 JSON：" + cardJson);
                card = null;
            }
            if (card != null) {
                changed |= applyToggle(KEY_SCORE,
                        Json.bool(card, "score", prefs.getBoolean(KEY_SCORE, true)));
                changed |= applyToggle(KEY_RESOLUTION,
                        Json.bool(card, "resolution", prefs.getBoolean(KEY_RESOLUTION, true)));
                changed |= applyToggle(KEY_WATCHED,
                        Json.bool(card, "watched", prefs.getBoolean(KEY_WATCHED, false)));
            }
        }
        if (changed) {
            settingsChanged = true;
        }
    }

    /** 把服务端开关值落到本地并刷新联动标记；返回本地值是否变化。 */
    private boolean applyToggle(String key, boolean value) {
        Switch toggle = switchViews.get(key);
        if (toggle == null || userTouched.contains(key)) {
            return false;
        }
        if (prefs.getBoolean(key, !value) == value && toggle.isChecked() == value) {
            return false;
        }
        prefs.edit().putBoolean(key, value).commit();
        toggle.setChecked(value);
        View[] linked = switchLinked.get(key);
        if (linked != null) {
            for (View view : linked) {
                view.setVisibility(value ? View.VISIBLE : View.INVISIBLE);
            }
        }
        return true;
    }

    /** 首选字幕/音频语言：两个字段一起提交（与网页端一致），失败只保留本地。 */
    private void syncLanguageToServer() {
        final ServerConfig cfg = currentConfig();
        if (cfg == null || "JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
            return;
        }
        final String lan = langCode(prefs.getInt(KEY_SUBTITLE_LANG, 1));
        final String audioLan = langCode(prefs.getInt(KEY_AUDIO_LANG, 1));
        final MediaUseCases nas = App.from(this).useCases(cfg);
        new Thread(new Runnable() {
            public void run() {
                try {
                    nas.updateUserPrefs(cfg, lan, audioLan);
                    L.i("OfficialSettings", "首选语言已同步 lan=" + lan + " audio_lan=" + audioLan);
                } catch (FnException ex) {
                    L.w("OfficialSettings", "首选语言写入失败，保留本地：" + ex.getMessage());
                }
            }
        }).start();
    }

    /** 评分/分辨率/已观看显示项：整份 list:card:setting JSON 回写服务端。 */
    private void syncListSettingToServer() {
        final ServerConfig cfg = currentConfig();
        if (cfg == null || "JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
            return;
        }
        Map<String, Object> card = new LinkedHashMap<String, Object>();
        card.put("score", Boolean.valueOf(prefs.getBoolean(KEY_SCORE, true)));
        card.put("resolution", Boolean.valueOf(prefs.getBoolean(KEY_RESOLUTION, true)));
        card.put("watched", Boolean.valueOf(prefs.getBoolean(KEY_WATCHED, false)));
        final String json = Json.stringify(card);
        final MediaUseCases nas = App.from(this).useCases(cfg);
        new Thread(new Runnable() {
            public void run() {
                try {
                    nas.saveUserData(cfg, USER_DATA_LIST_CARD, json);
                    L.i("OfficialSettings", "卡片显示配置已同步 " + json);
                } catch (FnException ex) {
                    L.w("OfficialSettings", "卡片显示配置写入失败，保留本地：" + ex.getMessage());
                }
            }
        }).start();
    }

    /** 已配置服务器时返回账号配置副本；纯本地运行（无地址/无凭据）返回 null。 */
    private ServerConfig currentConfig() {
        if (store == null) {
            return null;
        }
        ConfigCodec.ConfigBundle bundle = store.load();
        if (bundle == null || bundle.server == null) {
            return null;
        }
        ServerConfig cfg = bundle.server.copy();
        if (cfg.baseUrl == null || cfg.baseUrl.length() == 0) {
            return null;
        }
        if ((cfg.token == null || cfg.token.length() == 0) && !cfg.hasCredentials()) {
            return null;
        }
        return cfg;
    }

    private static String langCode(int index) {
        return (index >= 0 && index < LANG_CODES.length) ? LANG_CODES[index] : "";
    }

    /** 服务端语言码 → 本地索引：zh* → 简体中文，en* → English，空/any/未知 → 任意语言。 */
    private static int langIndex(String code) {
        if (code == null || code.length() == 0 || "any".equalsIgnoreCase(code)) {
            return 0;
        }
        String lower = code.toLowerCase();
        if (lower.startsWith("zh")) {
            return 1;
        }
        if (lower.startsWith("en")) {
            return 2;
        }
        return 0;
    }

    // ---------------- 外观 ----------------

    private View buildAppearancePanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.addView(heading(getString(R.string.theme_title)), verticalMargins(0, 16));

        final RadioGroup themes = new RadioGroup(this);
        themes.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton dark = new RadioButton(this);
        dark.setId(R.id.theme_dark);
        dark.setText(R.string.theme_dark);
        RadioButton light = new RadioButton(this);
        light.setId(R.id.theme_light);
        light.setText(R.string.theme_light);
        themes.addView(dark);
        themes.addView(light);
        themes.check(ThemePrefs.get(this) == ThemeChoice.DARK ? R.id.theme_dark : R.id.theme_light);
        themes.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                ThemeChoice choice = checkedId == R.id.theme_light ? ThemeChoice.LIGHT : ThemeChoice.DARK;
                ThemePrefs.set(OfficialSettingsActivity.this, choice);
                Toast.makeText(OfficialSettingsActivity.this,
                        R.string.theme_restart_required, Toast.LENGTH_LONG).show();
                HoloTheme.restart(OfficialSettingsActivity.this);
            }
        });
        panel.addView(themes);

        panel.addView(heading("卡片样式"), verticalMargins(64, 24));

        FrameLayout preview = new FrameLayout(this);
        preview.setBackground(roundRect(HoloWidgets.color(this, R.attr.holoSurfaceRaised), 8));
        preview.setClipChildren(true);
        ImageView poster = new ImageView(this);
        poster.setImageResource(R.drawable.big_video_placeholder);
        poster.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.addView(poster, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final TextView score = text("8.8", 26);
        score.setTypeface(Typeface.DEFAULT_BOLD);
        score.setGravity(Gravity.CENTER);
        score.setBackground(roundRect(HoloWidgets.color(this, R.attr.holoAccent), 4));
        score.setVisibility(prefs.getBoolean(KEY_SCORE, true)
                ? View.VISIBLE : View.INVISIBLE);
        FrameLayout.LayoutParams scoreLp = new FrameLayout.LayoutParams(56, 40);
        scoreLp.leftMargin = 12;
        scoreLp.topMargin = 12;
        preview.addView(score, scoreLp);

        final TextView fourK = qualityBadge("4K");
        FrameLayout.LayoutParams kLp = new FrameLayout.LayoutParams(64, 36);
        kLp.leftMargin = 132;
        kLp.topMargin = 348;
        preview.addView(fourK, kLp);
        final TextView hd = qualityBadge("1080");
        FrameLayout.LayoutParams hdLp = new FrameLayout.LayoutParams(80, 36);
        hdLp.leftMargin = 204;
        hdLp.topMargin = 348;
        preview.addView(hd, hdLp);
        if (!prefs.getBoolean(KEY_RESOLUTION, true)) {
            fourK.setVisibility(View.INVISIBLE);
            hd.setVisibility(View.INVISIBLE);
        }

        final View watched = watchedMark();
        watched.setVisibility(prefs.getBoolean(KEY_WATCHED, false)
                ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams wLp = new FrameLayout.LayoutParams(36, 36);
        wLp.leftMargin = 16;
        wLp.topMargin = 345;
        preview.addView(watched, wLp);

        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(260, 390);
        panel.addView(preview, previewLp);

        addSwitchRow(panel, "评分", KEY_SCORE, true, score);
        addSwitchRow(panel, "“已观看”标记", KEY_WATCHED, false, watched);
        addSwitchRow(panel, "分辨率", KEY_RESOLUTION, true, fourK, hd);
        return panel;
    }

    private ImageView watchedMark() {
        ImageView mark = new ImageView(this);
        mark.setImageResource(android.R.drawable.checkbox_on_background);
        mark.setColorFilter(HoloWidgets.color(this, R.attr.holoText));
        mark.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(HoloWidgets.color(this, R.attr.holoSurface));
        mark.setBackground(circle);
        return mark;
    }

    private TextView qualityBadge(String value) {
        TextView badge = text(value, 22);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(8, 0, 8, 0);
        HoloWidgets.setBackground(badge, R.attr.holoButtonBackground);
        return badge;
    }

    private void addSwitchRow(LinearLayout panel, String label,
                              final String key, boolean def, final View... linked) {
        final Switch toggle = new Switch(this);
        toggle.setChecked(prefs.getBoolean(key, def));
        toggle.setFocusable(false);
        toggle.setClickable(false);
        switchViews.put(key, toggle);
        switchLinked.put(key, linked);

        final View row = switchRow(label, toggle);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean next = !toggle.isChecked();
                toggle.setChecked(next);
                prefs.edit().putBoolean(key, next).commit();
                settingsChanged = true;
                userTouched.add(key);
                for (View view : linked) {
                    view.setVisibility(next ? View.VISIBLE : View.INVISIBLE);
                }
                syncListSettingToServer();
            }
        });
        panel.addView(row, verticalMargins(24, 0));
    }

    // ---------------- 公共控件 ----------------

    private View switchRow(String value, Switch toggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(40, 0, 40, 0);
        row.setFocusable(true);
        row.setClickable(true);
        HoloWidgets.setBackground(row, R.attr.holoRowBackground);

        TextView label = text(value, 40);
        row.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(toggle, new LinearLayout.LayoutParams(112, 56));
        return row;
    }

    private LinearLayout.LayoutParams verticalMargins(int top, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = top;
        lp.bottomMargin = bottom;
        return lp;
    }

    private TextView heading(String value) {
        TextView view = text(value, 48);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private TextView subheading(String value) {
        return text(value, 40);
    }

    private TextView description(String value) {
        TextView view = text(value, 30);
        view.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        view.setLineSpacing(4, 1f);
        return view;
    }

    private GradientDrawable roundRect(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(radius);
        return bg;
    }

    private TextView text(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        view.setTextColor(HoloWidgets.color(this, R.attr.holoText));
        return view;
    }

    private static final class OptionTag {
        final String key;
        final int value;

        OptionTag(String key, int value) {
            this.key = key;
            this.value = value;
        }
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
