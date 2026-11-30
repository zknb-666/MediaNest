package com.juying.medianest.ui;

import com.juying.medianest.app.BuildConfig;
import com.juying.medianest.app.R;

import com.juying.medianest.app.App;
import com.juying.medianest.core.util.L;

import android.app.ActionBar;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.preference.CheckBoxPreference;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.widget.Toast;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.Json;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.usecase.MediaUseCases;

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
public final class OfficialSettingsActivity extends PreferenceActivity {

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
    private boolean updatingFromServer;

    /** 本次进入页面后被用户改过的键：回包晚到时不能覆盖这些刚改的值。 */
    private final Set<String> userTouched = new HashSet<String>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(HoloTheme.platformStyle(ThemePrefs.get(this)));
        super.onCreate(savedInstanceState);
        ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
            actionBar.setHomeButtonEnabled(true);
        }
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        store = App.from(this).config();
        getPreferenceManager().setSharedPreferencesName(PREFS);
        addPreferencesFromResource(R.xml.preferences);

        Preference update = findPreference("check_update");
        update.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            public boolean onPreferenceClick(Preference preference) {
                Ui.toast(OfficialSettingsActivity.this,
                        "已是最新版本 V" + BuildConfig.VERSION_NAME);
                return true;
            }
        });
        Preference about = findPreference("about");
        about.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            public boolean onPreferenceClick(Preference preference) {
                startActivity(new Intent(OfficialSettingsActivity.this, AboutActivity.class));
                return true;
            }
        });

        bindLanguagePreference(KEY_SUBTITLE_LANG, prefs.getInt(KEY_SUBTITLE_LANG, 1));
        bindLanguagePreference(KEY_AUDIO_LANG, prefs.getInt(KEY_AUDIO_LANG, 1));
        bindToggle(KEY_SCORE, true);
        bindToggle(KEY_RESOLUTION, true);
        bindToggle(KEY_WATCHED, false);

        ListPreference theme = (ListPreference) findPreference("theme");
        theme.setPersistent(false);
        theme.setValue(ThemePrefs.get(this).key());
        theme.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
            public boolean onPreferenceChange(Preference preference, Object newValue) {
                ThemePrefs.set(OfficialSettingsActivity.this, ThemeChoice.decode(String.valueOf(newValue)));
                HoloTheme.restart(OfficialSettingsActivity.this);
                return true;
            }
        });
        syncFromServer();
    }

    private void bindLanguagePreference(final String key, int current) {
        ListPreference preference = (ListPreference) findPreference(key);
        preference.setPersistent(false);
        preference.setValue(String.valueOf(current));
        preference.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
            public boolean onPreferenceChange(Preference ignored, Object newValue) {
                int value = Integer.parseInt(String.valueOf(newValue));
                prefs.edit().putInt(key, value).commit();
                userTouched.add(key);
                syncLanguageToServer();
                return true;
            }
        });
    }

    private void bindToggle(final String key, boolean defaultValue) {
        CheckBoxPreference preference = (CheckBoxPreference) findPreference(key);
        preference.setPersistent(false);
        preference.setChecked(prefs.getBoolean(key, defaultValue));
        preference.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
            public boolean onPreferenceChange(Preference ignored, Object newValue) {
                if (updatingFromServer) return true;
                boolean value = Boolean.TRUE.equals(newValue);
                prefs.edit().putBoolean(key, value).commit();
                userTouched.add(key);
                settingsChanged = true;
                syncListSettingToServer();
                return true;
            }
        });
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
            ListPreference subtitle = (ListPreference) findPreference(KEY_SUBTITLE_LANG);
            subtitle.setValue(String.valueOf(prefs.getInt(KEY_SUBTITLE_LANG, 1)));
            ListPreference audio = (ListPreference) findPreference(KEY_AUDIO_LANG);
            audio.setValue(String.valueOf(prefs.getInt(KEY_AUDIO_LANG, 1)));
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

    /** 把服务端开关值落到本地并刷新控件；返回本地值是否变化。 */
    private boolean applyToggle(String key, boolean value) {
        CheckBoxPreference toggle = (CheckBoxPreference) findPreference(key);
        if (toggle == null || userTouched.contains(key)) return false;
        if (prefs.getBoolean(key, !value) == value && toggle.isChecked() == value) return false;
        updatingFromServer = true;
        prefs.edit().putBoolean(key, value).commit();
        toggle.setChecked(value);
        updatingFromServer = false;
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
