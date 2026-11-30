package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.model.AuthConfig;
import com.juying.medianest.domain.repository.AccountRepository;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.domain.usecase.MediaUseCases;

/**
 * 「登录」页。
 *
 * 登录走 MediaUseCases.verify(cfg)（即 FnNasApi.login + server/info），成功写回 ConfigRepository
 * 并跳回首页；失败按 FnException.userMessage() 提示（密码错误 / 签名错误等）。
 */
public final class OfficialLoginActivity extends PlatformActivity {

    private ConfigRepository store;
    private ConfigCodec.ConfigBundle bundle;
    private ServerConfig cfg;

    private EditText etUser;
    private EditText etPass;
    private Button eye;
    private Button btnLogin;
    private Button btnAdvanced;
    private EditText etSecret;
    private EditText etApiKey;
    private LinearLayout advancedPanel;
    private boolean passVisible = false;
    private boolean authLoading = false;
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

        setContentView(R.layout.activity_login_native);
        etUser = (EditText) findViewById(R.id.login_user);
        etPass = (EditText) findViewById(R.id.login_password);
        eye = (Button) findViewById(R.id.login_show_password);
        btnLogin = (Button) findViewById(R.id.login_submit);
        btnAdvanced = (Button) findViewById(R.id.login_advanced);
        advancedPanel = (LinearLayout) findViewById(R.id.login_advanced_panel);
        ((TextView) findViewById(R.id.login_server)).setText(loginTitle());
        enableActionBar(true);
        if (getActionBar() != null) getActionBar().setTitle(loginTitle());

        eye.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                togglePassVisible();
            }
        });
        btnLogin.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                doLogin();
            }
        });
        btnAdvanced.setOnClickListener(new View.OnClickListener() {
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

        // 签名值只保存在内存字段中供认证使用，不加入视图树，避免在界面显示。
        etSecret = input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                R.string.signature_loading);
        etSecret.setEnabled(false);
        etSecret.setFocusable(false);
        etApiKey = input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                R.string.signature_loading);
        etApiKey.setEnabled(false);
        etApiKey.setFocusable(false);
        etSecret.setText(cfg == null ? "" : cfg.signSecret);
        etApiKey.setText(cfg == null ? "" : cfg.signApiKey);

        if (cfg != null && cfg.username.length() > 0) etUser.setText(cfg.username);

        if ("JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
            btnAdvanced.setText("Jellyfin · 官方 API");
            btnAdvanced.setFocusable(false);
            btnAdvanced.setClickable(false);
            advancedPanel.setVisibility(View.GONE);
        }
        loadWebAuthConfig();
    }

    private String loginTitle() {
        if (cfg != null && cfg.serverName != null && cfg.serverName.length() > 0) {
            return cfg.serverName;
        }
        return getString(R.string.login);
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

    private EditText input(int inputType, int hintRes) {
        EditText view = new EditText(this);
        view.setInputType(inputType);
        view.setHint(hintRes);
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18);
        view.setSingleLine(true);
        return view;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
