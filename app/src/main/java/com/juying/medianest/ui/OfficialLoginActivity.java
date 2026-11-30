package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.model.AuthConfig;
import com.juying.medianest.domain.repository.AccountRepository;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.domain.usecase.MediaUseCases;

/**
 * Holo「登录」页。
 *
 * 登录走 MediaUseCases.verify(cfg)（即 FnNasApi.login + server/info），成功写回 ConfigRepository
 * 并跳回首页；失败按 FnException.userMessage() 提示（密码错误 / 签名错误等）。
 */
public final class OfficialLoginActivity extends HoloActivity {

    private ConfigRepository store;
    private ConfigCodec.ConfigBundle bundle;
    private ServerConfig cfg;

    private EditText etUser;
    private EditText etPass;
    private TextView eye;
    private TextView btnLogin;
    private TextView btnAdvanced;
    private EditText etSecret;
    private EditText etApiKey;
    private LinearLayout advancedPanel;
    private boolean passVisible = false;
    private boolean authLoading = false;
    /** 动态创建的控件没有 XML id，用独立号段分配 id 以建立显式方向键焦点链。 */
    private int nextViewId = 0x40000;
    /** 从「选择影视服务器」带来的待登录服务器；为空表示登录当前服务器。 */
    private String pendingBaseUrl;
    private String pendingName;
    private String pendingMode;
    private String pendingMethod;

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = App.from(this).config();
        bundle = store.load();
        cfg = bundle.server;
        pendingBaseUrl = getIntent().getStringExtra("pendingBaseUrl");
        pendingName = getIntent().getStringExtra("pendingName");
        pendingMode = getIntent().getStringExtra("pendingMode");
        pendingMethod = getIntent().getStringExtra("pendingMethod");
        if (pendingBaseUrl != null && pendingBaseUrl.length() > 0) {
            // 只改内存中的目标地址，登录成功后才落盘，避免把用户困在未登录服务器上
            cfg.baseUrl = pendingBaseUrl;
            cfg.serverName = pendingName == null ? "" : pendingName;
            cfg.username = "";
            cfg.password = "";
            cfg.token = "";
            cfg.userId = "";
            if (pendingMode != null && pendingMode.length() > 0) {
                cfg.apiMode = pendingMode;
            }
            if (pendingMethod != null && pendingMethod.length() > 0) {
                cfg.sourceMethod = pendingMethod;
            }
        }
        setContentView(build());
        enableActionBar(true);
        installActionBarInset();
        if (getActionBar() != null) getActionBar().setTitle(loginTitle());
        if ("JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
            btnAdvanced.setText("Jellyfin · 官方 API");
            btnAdvanced.setFocusable(false);
            btnAdvanced.setClickable(false);
            btnLogin.setNextFocusDownId(btnLogin.getId());
            advancedPanel.setVisibility(View.GONE);
        }
        // 默认焦点放在用户名，避免首次方向键跳到顶部「切换服务器」。
        etUser.post(new Runnable() {
            public void run() { etUser.requestFocus(); }
        });
        loadWebAuthConfig();
    }

    private String loginTitle() {
        if (cfg != null && cfg.serverName != null && cfg.serverName.length() > 0) {
            return cfg.serverName;
        }
        return getString(R.string.login);
    }

    private int s(int v) { return v; }
    private float sf(int v) { return v; }

    private View build() {
        DesignCanvasLayout root = new DesignCanvasLayout(this);
        root.setBackgroundColor(HoloWidgets.color(this, R.attr.holoBackground));

        TextView serverName = label(loginTitle(), 36,
                HoloWidgets.color(this, R.attr.holoTextSecondary));
        put(root, serverName, 96, 32, 1200, 56);

        TextView switchBtn = HoloWidgets.button(this, R.string.switch_server,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(OfficialLoginActivity.this,
                                OfficialScanDeviceActivity.class));
                    }
                });
        switchBtn.setId(nextViewId++);
        put(root, switchBtn, 1534, 16, 290, 112);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setGravity(Gravity.CENTER_HORIZONTAL);
        form.setPadding(s(96), s(160), s(96), s(96));
        scroll.addView(form, new ScrollView.LayoutParams(s(1920),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        addLabel(form, R.string.username);
        etUser = input(InputType.TYPE_CLASS_TEXT, R.string.enter_username);
        etUser.setId(nextViewId++);
        addField(form, etUser, 0);

        addLabel(form, R.string.password);
        etPass = input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                R.string.enter_password);
        etPass.setTransformationMethod(PasswordTransformationMethod.getInstance());
        etPass.setId(nextViewId++);
        addField(form, etPass, 0);

        eye = HoloWidgets.button(this,
                passVisible ? R.string.hide_password : R.string.show_password,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        togglePassVisible();
                    }
                });
        eye.setId(nextViewId++);
        addField(form, eye, 16);

        btnLogin = HoloWidgets.button(this, R.string.login, new View.OnClickListener() {
            @Override
            public void onClick(View v) { doLogin(); }
        });
        btnLogin.setId(nextViewId++);
        addField(form, btnLogin, 32);

        btnAdvanced = HoloWidgets.button(this, R.string.signature_prepare,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (authLoading) return;
                        if (etSecret.getText().length() == 0 || etApiKey.getText().length() == 0) {
                            loadWebAuthConfig();
                            return;
                        }
                        boolean show = advancedPanel.getVisibility() != View.VISIBLE;
                        advancedPanel.setVisibility(show ? View.VISIBLE : View.GONE);
                    }
                });
        btnAdvanced.setId(nextViewId++);
        addField(form, btnAdvanced, 16);

        advancedPanel = new LinearLayout(this);
        advancedPanel.setOrientation(LinearLayout.VERTICAL);
        advancedPanel.setVisibility(View.GONE);
        LinearLayout.LayoutParams advancedLp = new LinearLayout.LayoutParams(
                s(900), ViewGroup.LayoutParams.WRAP_CONTENT);
        advancedLp.topMargin = s(16);
        form.addView(advancedPanel, advancedLp);

        TextView signatureNotice = new TextView(this);
        signatureNotice.setText(R.string.signature_privacy_notice);
        signatureNotice.setTextAppearance(this, R.style.Holo_Secondary);
        signatureNotice.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        advancedPanel.addView(signatureNotice, new LinearLayout.LayoutParams(
                s(900), ViewGroup.LayoutParams.WRAP_CONTENT));

        // 签名值只保存在内存字段中供认证使用，不加入视图树，避免在界面显示。
        etSecret = input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                R.string.signature_loading);
        etSecret.setId(nextViewId++);
        etSecret.setEnabled(false);
        etSecret.setFocusable(false);
        etApiKey = input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                R.string.signature_loading);
        etApiKey.setId(nextViewId++);
        etApiKey.setEnabled(false);
        etApiKey.setFocusable(false);
        etSecret.setText(cfg == null ? "" : cfg.signSecret);
        etApiKey.setText(cfg == null ? "" : cfg.signApiKey);

        if (cfg != null && cfg.username.length() > 0) etUser.setText(cfg.username);

        // 登录表单焦点顺序：用户名 -> 密码 -> 显示密码 -> 登录 -> 高级参数。
        switchBtn.setNextFocusLeftId(switchBtn.getId());
        switchBtn.setNextFocusRightId(switchBtn.getId());
        switchBtn.setNextFocusDownId(etUser.getId());
        etUser.setNextFocusUpId(switchBtn.getId());
        etUser.setNextFocusDownId(etPass.getId());
        etPass.setNextFocusUpId(etUser.getId());
        etPass.setNextFocusDownId(eye.getId());
        eye.setNextFocusUpId(etPass.getId());
        eye.setNextFocusDownId(btnLogin.getId());
        btnLogin.setNextFocusUpId(eye.getId());
        btnLogin.setNextFocusDownId(btnAdvanced.getId());
        btnAdvanced.setNextFocusUpId(btnLogin.getId());
        btnAdvanced.setNextFocusDownId(btnAdvanced.getId());
        return root;
    }

    private void addLabel(LinearLayout parent, int textRes) {
        TextView label = new TextView(this);
        label.setText(textRes);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(30));
        label.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s(900), s(44));
        lp.topMargin = s(24);
        parent.addView(label, lp);
    }

    private void addField(LinearLayout parent, View field, int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s(900), s(112));
        lp.topMargin = s(topMargin);
        parent.addView(field, lp);
    }

    private void loadWebAuthConfig() {
        if (cfg == null || "JELLYFIN".equalsIgnoreCase(cfg.apiMode) || authLoading
                || cfg.baseUrl.length() == 0) return;
        authLoading = true;
        btnAdvanced.setText(R.string.signature_loading);
        final String baseUrl = cfg.baseUrl;
        new Thread(new Runnable() {
            public void run() {
                try {
                    final AuthConfig result = App.from(OfficialLoginActivity.this).fetchAuthConfig(baseUrl);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            authLoading = false;
                            if (isFinishing()) return;
                            cfg.signSecret = result.secret;
                            cfg.signApiKey = result.apiKey;
                            etSecret.setText(result.secret);
                            etApiKey.setText(result.apiKey);
                            btnAdvanced.setText(R.string.signature_ready);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            authLoading = false;
                            if (isFinishing()) return;
                            btnAdvanced.setText(R.string.signature_failed);
                            Ui.toast(OfficialLoginActivity.this,
                                    e.getMessage() == null ? "签名参数获取失败" : e.getMessage());
                        }
                    });
                }
            }
        }, "fntv-web-auth").start();
    }

    private void togglePassVisible() {
        passVisible = !passVisible;
        etPass.setInputType(passVisible
                ? InputType.TYPE_CLASS_TEXT
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etPass.setTransformationMethod(passVisible
                ? null : PasswordTransformationMethod.getInstance());
        eye.setText(passVisible ? R.string.hide_password : R.string.show_password);
        // 保持光标在末尾
        etPass.setSelection(etPass.getText().length());
    }

    private void doLogin() {
        final String u = etUser.getText().toString().trim();
        final String p = etPass.getText().toString();
        if (u.length() == 0) { Ui.toast(this, "请输入用户名"); return; }
        if (p.length() == 0) { Ui.toast(this, "请输入密码"); return; }
        String secret = etSecret.getText().toString().trim();
        String apiKey = etApiKey.getText().toString().trim();
        if (!"JELLYFIN".equalsIgnoreCase(cfg.apiMode)
                && (secret.length() == 0 || apiKey.length() == 0)) {
            loadWebAuthConfig();
            Ui.toast(this, "正在从网页端获取签名参数，请稍后重试");
            return;
        }
        cfg.signSecret = secret;
        cfg.signApiKey = apiKey;
        btnLogin.setEnabled(false);
        btnLogin.setText("登录中...");
        new Thread(new Runnable() {
            public void run() {
                try {
                    cfg.username = u;
                    cfg.password = p;
                    MediaUseCases useCases = App.from(OfficialLoginActivity.this).useCases(cfg);
                    useCases.verify(cfg);
                    bundle.server = cfg;
                    store.save(bundle);
                    AccountRepository accountStore = App.from(OfficialLoginActivity.this).accounts();
                    accountStore.addOrReplace(accountStore.load(), cfg);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            Ui.toast(OfficialLoginActivity.this, "登录成功");
                            Intent i = new Intent(OfficialLoginActivity.this, MainActivity.class);
                            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                            startActivity(i);
                            finish();
                        }
                    });
                } catch (final FnException e) {
                    runOnUiThread(new Runnable() {
                        public void run() { showLoginError(e.userMessage()); }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        public void run() { showLoginError(e.getMessage() == null ? "登录失败" : e.getMessage()); }
                    });
                }
            }
        }).start();
    }

    private void showLoginError(String msg) {
        btnLogin.setEnabled(true);
        btnLogin.setText("登录");
        Ui.toast(this, msg);
    }

    // ---------------- 视图工厂 ----------------

    private void put(FrameLayout root, View v, int left, int top, int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s(w), s(h));
        lp.leftMargin = s(left);
        lp.topMargin = s(top);
        root.addView(v, lp);
    }

    private TextView label(String text, int size, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(size));
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private EditText input(int inputType, int hintRes) {
        EditText v = new EditText(this);
        v.setInputType(inputType);
        v.setHint(hintRes);
        v.setTextAppearance(this, R.style.Holo_Input);
        HoloWidgets.setBackground(v, R.attr.holoInputBackground);
        v.setTextColor(HoloWidgets.color(this, R.attr.holoText));
        v.setHintTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(40));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(s(24), 0, s(24), 0);
        v.setSingleLine(true);
        return v;
    }

    /** 单行 EditText 会把 UP 当成光标移动吞掉，这里在 Activity 层把密码的 UP 交回用户名。 */
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP
                && etPass != null && etPass.hasFocus()) {
            etUser.requestFocus();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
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
