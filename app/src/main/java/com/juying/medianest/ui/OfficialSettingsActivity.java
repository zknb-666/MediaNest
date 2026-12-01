package com.juying.medianest.ui;

import com.juying.medianest.app.BuildConfig;
import com.juying.medianest.app.R;

import com.juying.medianest.app.App;
import com.juying.medianest.core.util.L;

import android.app.ActionBar;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.preference.CheckBoxPreference;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.widget.Toast;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.data.api.TlsCompat;
import com.juying.medianest.data.update.UpdateChecker;
import com.juying.medianest.data.update.UpdateFiles;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.Json;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.usecase.MediaUseCases;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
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

    public static final String EXTRA_PENDING_UPDATE = "pending_update";
    public static final String EXTRA_AUTO_UPDATE = "auto_update";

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
    private boolean checkingUpdate;
    private volatile boolean downloadCancelled;
    private AlertDialog updateDialog;
    private ProgressDialog downloadDialog;
    private UpdateChecker.Release pendingUpdate;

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
        update.setSummary("当前版本 V" + BuildConfig.VERSION_NAME);
        update.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            public boolean onPreferenceClick(Preference preference) {
                checkForUpdate();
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
        if (savedInstanceState == null) {
            handlePendingUpdate(getIntent());
        }
    }

    private void handlePendingUpdate(Intent intent) {
        Object extra = intent.getSerializableExtra(EXTRA_PENDING_UPDATE);
        final boolean autoStart = intent.getBooleanExtra(EXTRA_AUTO_UPDATE, false);
        intent.removeExtra(EXTRA_PENDING_UPDATE);
        intent.removeExtra(EXTRA_AUTO_UPDATE);
        if (!(extra instanceof UpdateChecker.Release)) {
            return;
        }
        final UpdateChecker.Release release = (UpdateChecker.Release) extra;
        if (!release.isNewerThan(BuildConfig.VERSION_NAME)) {
            return;
        }
        getWindow().getDecorView().post(new Runnable() {
            public void run() {
                if (isFinishing()) {
                    return;
                }
                if (autoStart) {
                    beginUpdate(release);
                } else {
                    showUpdateDialog(release);
                }
            }
        });
    }

    protected void onResume() {
        super.onResume();
        // 从「安装未知应用」授权页返回后，继续之前暂存的更新。
        if (pendingUpdate != null && !UpdateInstaller.needsInstallPermission(this)) {
            UpdateChecker.Release release = pendingUpdate;
            pendingUpdate = null;
            startDownload(release);
        }
    }

    protected void onDestroy() {
        downloadCancelled = true;
        if (updateDialog != null) {
            updateDialog.setOnDismissListener(null);
            updateDialog.dismiss();
            updateDialog = null;
        }
        if (downloadDialog != null) {
            downloadDialog.dismiss();
            downloadDialog = null;
        }
        super.onDestroy();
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

    // ---------------- 版本更新 ----------------

    private void checkForUpdate() {
        if (checkingUpdate) {
            return;
        }
        checkingUpdate = true;
        Ui.toast(this, getString(R.string.update_checking));
        new Thread(new Runnable() {
            public void run() {
                try {
                    final UpdateChecker.Release release =
                            UpdateChecker.latest(BuildConfig.GITHUB_REPO);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            checkingUpdate = false;
                            if (isFinishing()) {
                                return;
                            }
                            if (release.isNewerThan(BuildConfig.VERSION_NAME)) {
                                showUpdateDialog(release);
                            } else {
                                Ui.toast(OfficialSettingsActivity.this,
                                        getString(R.string.update_latest,
                                                BuildConfig.VERSION_NAME));
                            }
                        }
                    });
                } catch (final FnException ex) {
                    L.w("OfficialSettings", "检查更新失败：" + ex.detail);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            checkingUpdate = false;
                            if (isFinishing()) {
                                return;
                            }
                            Ui.toast(OfficialSettingsActivity.this,
                                    getString(R.string.update_failed, ex.userMessage()));
                        }
                    });
                } catch (final Throwable t) {
                    L.e("OfficialSettings", "检查更新异常", t);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            checkingUpdate = false;
                            if (isFinishing()) {
                                return;
                            }
                            Ui.toast(OfficialSettingsActivity.this,
                                    getString(R.string.update_failed,
                                            String.valueOf(t.getMessage())));
                        }
                    });
                }
            }
        }).start();
    }

    private void showUpdateDialog(final UpdateChecker.Release release) {
        if (updateDialog != null && updateDialog.isShowing()) {
            return;
        }
        String notes = release.notes == null ? "" : release.notes.trim();
        if (notes.length() > 1200) {
            notes = notes.substring(0, 1200) + "…";
        }
        if (notes.length() == 0) {
            notes = getString(R.string.update_default_notes);
        }
        updateDialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.update_found_title, release.version))
                .setMessage(notes)
                .setPositiveButton(R.string.update_now, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        beginUpdate(release);
                    }
                })
                .setNegativeButton(R.string.update_later, null)
                .create();
        updateDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface dialog) {
                updateDialog = null;
            }
        });
        updateDialog.show();
    }

    private void beginUpdate(UpdateChecker.Release release) {
        if (UpdateInstaller.needsInstallPermission(this)) {
            pendingUpdate = release;
            Ui.toast(this, getString(R.string.update_unknown_source));
            UpdateInstaller.openInstallPermissionSettings(this);
            return;
        }
        startDownload(release);
    }

    private void startDownload(final UpdateChecker.Release release) {
        if (downloadDialog != null && downloadDialog.isShowing()) {
            return;
        }
        final File target = UpdateFiles.apk(this, release.version);
        if (target.isFile() && target.length() > 0) {
            installApk(target);
            return;
        }
        downloadCancelled = false;
        final ProgressDialog dialog = new ProgressDialog(this);
        dialog.setMessage(getString(R.string.update_downloading));
        dialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        dialog.setMax(100);
        dialog.setCancelable(false);
        dialog.show();
        downloadDialog = dialog;

        new Thread(new Runnable() {
            public void run() {
                HttpURLConnection conn = null;
                File part = new File(target.getParentFile(), target.getName() + ".part");
                try {
                    boolean useApi = release.apkApiUrl != null && release.apkApiUrl.length() > 0;
                    try {
                        conn = openDownload(new URL(useApi ? release.apkApiUrl : release.apkUrl),
                                useApi ? "application/octet-stream" : null);
                    } catch (IOException apiFailure) {
                        if (!useApi) {
                            throw apiFailure;
                        }
                        L.w("OfficialSettings", "API 资产下载失败，改用 Release 直链：" + apiFailure);
                        conn = openDownload(new URL(release.apkUrl), null);
                    }
                    int status = conn.getResponseCode();
                    if (status < 200 || status >= 300) {
                        throw new IllegalStateException("下载失败 HTTP " + status);
                    }
                    long total = release.apkSize > 0 ? release.apkSize : conn.getContentLength();
                    InputStream in = conn.getInputStream();
                    FileOutputStream out = new FileOutputStream(part);
                    byte[] buffer = new byte[64 * 1024];
                    long done = 0;
                    int lastPercent = -1;
                    int read;
                    try {
                        while ((read = in.read(buffer)) > 0) {
                            if (downloadCancelled) {
                                throw new IllegalStateException("已取消");
                            }
                            out.write(buffer, 0, read);
                            done += read;
                            if (total > 0) {
                                int percent = (int) (done * 100 / total);
                                if (percent != lastPercent) {
                                    lastPercent = percent;
                                    publishDownloadProgress(dialog, percent);
                                }
                            }
                        }
                        out.flush();
                    } finally {
                        try {
                            out.close();
                        } catch (Throwable ignored) {
                        }
                        try {
                            in.close();
                        } catch (Throwable ignored) {
                        }
                    }
                    if (downloadCancelled) {
                        part.delete();
                        return;
                    }
                    if (release.apkSize > 0 && part.length() != release.apkSize) {
                        throw new IllegalStateException("安装包大小校验失败");
                    }
                    if (target.exists()) {
                        target.delete();
                    }
                    if (!part.renameTo(target)) {
                        throw new IllegalStateException("保存安装包失败");
                    }
                    PackageInfo info = getPackageManager()
                            .getPackageArchiveInfo(target.getAbsolutePath(), 0);
                    if (info == null || !getPackageName().equals(info.packageName)) {
                        target.delete();
                        throw new IllegalStateException("安装包校验失败：包名不匹配");
                    }
                    if (!signatureMatches(target)) {
                        target.delete();
                        runOnUiThread(new Runnable() {
                            public void run() {
                                dismissDownloadDialog(dialog);
                                if (!isFinishing()) {
                                    showSignatureMismatchDialog();
                                }
                            }
                        });
                        return;
                    }
                    runOnUiThread(new Runnable() {
                        public void run() {
                            dismissDownloadDialog(dialog);
                            if (!isFinishing()) {
                                installApk(target);
                            }
                        }
                    });
                } catch (final Throwable t) {
                    part.delete();
                    L.e("OfficialSettings", "下载更新失败", t);
                    final String reason = (t.getMessage() == null || t.getMessage().length() == 0)
                            ? t.getClass().getSimpleName() : t.getMessage();
                    runOnUiThread(new Runnable() {
                        public void run() {
                            dismissDownloadDialog(dialog);
                            if (!isFinishing()) {
                                Ui.toast(OfficialSettingsActivity.this,
                                        getString(R.string.update_download_failed, reason));
                            }
                        }
                    });
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
            }
        }).start();
    }

    /**
     * 手动跟随重定向：Android 4.x 的 HttpURLConnection 在 302 跳到另一个主机后
     * 会丢掉自定义 SSLSocketFactory，退回归系统 TLS（老设备直接读取超时）。
     * 这里每一跳都重新套用 TlsCompat，GitHub Release 的 github.com → release-assets 才能走通。
     */
    private static HttpURLConnection openDownload(URL url, String accept) throws IOException {
        URL current = url;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) current.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "MediaNest-Updater");
            if (accept != null && accept.length() > 0) {
                c.setRequestProperty("Accept", accept);
            }
            TlsCompat.apply(c);
            L.i("OfficialSettings", "安装包连接 " + current);
            int status = c.getResponseCode();
            if (status != 301 && status != 302 && status != 303
                    && status != 307 && status != 308) {
                return c;
            }
            String location = c.getHeaderField("Location");
            c.disconnect();
            if (location == null || location.length() == 0) {
                throw new IOException("重定向缺少 Location 地址");
            }
            L.i("OfficialSettings", "安装包重定向 HTTP " + status + " → " + location);
            current = new URL(current, location);
        }
        throw new IOException("安装包重定向次数过多");
    }

    private void publishDownloadProgress(final ProgressDialog dialog, final int percent) {
        runOnUiThread(new Runnable() {
            public void run() {
                if (!isFinishing() && dialog.isShowing()) {
                    dialog.setProgress(percent);
                }
            }
        });
    }

    private void dismissDownloadDialog(ProgressDialog dialog) {
        if (dialog.isShowing()) {
            dialog.dismiss();
        }
        if (downloadDialog == dialog) {
            downloadDialog = null;
        }
    }

    /**
     * 下载的 APK 必须与已安装应用签名一致，否则系统会报
     * INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES。
     * 无法判定时返回 true，交给系统安装器兜底。
     */
    private boolean signatureMatches(File apk) {
        try {
            PackageManager pm = getPackageManager();
            PackageInfo installed = pm.getPackageInfo(getPackageName(),
                    PackageManager.GET_SIGNATURES);
            PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    PackageManager.GET_SIGNATURES);
            if (installed == null || archive == null
                    || installed.signatures == null || archive.signatures == null) {
                return true;
            }
            if (installed.signatures.length != archive.signatures.length) {
                return false;
            }
            for (int i = 0; i < installed.signatures.length; i++) {
                if (!installed.signatures[i].equals(archive.signatures[i])) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            L.w("OfficialSettings", "安装包签名比对失败：" + t);
            return true;
        }
    }

    /** 签名不一致时无法覆盖安装，提前给出可读提示，而不是系统解析错误。 */
    private void showSignatureMismatchDialog() {
        new AlertDialog.Builder(this)
                .setTitle("无法覆盖安装")
                .setMessage("下载的版本与当前安装版本的签名不一致（通常是发布签名变更）。"
                        + "\n\n请先卸载本应用，再从 GitHub Releases 页面下载安装。"
                        + "卸载会清除本地保存的服务器地址与登录状态。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private void installApk(File apk) {
        try {
            UpdateInstaller.install(this, apk);
        } catch (Throwable t) {
            L.e("OfficialSettings", "启动 APK 安装失败", t);
            Ui.toast(this, getString(R.string.update_install_failed,
                    String.valueOf(t.getMessage())));
        }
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
