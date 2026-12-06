package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioGroup;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.L;
import com.juying.medianest.core.util.NetUtil;
import com.juying.medianest.data.provider.fnos.FnConnectResolver;
import com.juying.medianest.domain.repository.ConfigRepository;

/**
 * 「添加影视服务器」页。
 *
 * 连接后把服务器返回给「选择影视服务器」页，并立即进入账号登录。
 */
public final class OfficialAddServerActivity extends PlatformActivity {

    private ConfigRepository store;
    private ConfigCodec.ConfigBundle bundle;
    private EditText etHost;
    private EditText etPort;
    private CheckBox swHttps;
    private Button btnConnect;
    private String selectedMode = "FNOS";

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = App.from(this).config();
        bundle = store.load();
        setContentView(R.layout.activity_add_server_native);
        etHost = (EditText) findViewById(R.id.add_server_host);
        etPort = (EditText) findViewById(R.id.add_server_port);
        swHttps = (CheckBox) findViewById(R.id.add_server_https);
        btnConnect = (Button) findViewById(R.id.add_server_connect);
        RadioGroup types = (RadioGroup) findViewById(R.id.add_server_type);
        enableActionBar(true);
        getActionBar().setTitle("添加影视服务器");
        etHost.setText(defaultSubnet());
        etPort.setText("5667");
        swHttps.setChecked(true);
        types.check(R.id.add_server_type_fnos);
        types.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                selectMode(checkedId == R.id.add_server_type_jellyfin ? "JELLYFIN" : "FNOS");
            }
        });
        btnConnect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doConnect();
            }
        });
    }

    private void selectMode(String mode) {
        selectedMode = mode;
        if (etPort != null) {
            etPort.setText("JELLYFIN".equals(mode) ? "8096" : "5667");
        }
        if (swHttps != null) {
            swHttps.setChecked(!"JELLYFIN".equals(mode));
        }
    }

    /** 官方默认把当前网段前两段填入（如 181 实机显示 192.168.）。 */
    private String defaultSubnet() {
        try {
            String host = bundle.server.baseUrl.replaceFirst("^[a-zA-Z]+://", "");
            int colon = host.indexOf(':');
            if (colon > 0) host = host.substring(0, colon);
            String[] parts = host.split("\\.");
            if (parts.length >= 3) return parts[0] + "." + parts[1] + ".";
        } catch (Exception ignored) {
        }
        return "";
    }

    private void doConnect() {
        String host = etHost.getText().toString().trim();
        if (host.length() == 0) { Ui.toast(this, "请输入服务器地址"); return; }
        final String mode = selectedMode;
        int port;
        try {
            port = Integer.parseInt(etPort.getText().toString().trim());
        } catch (Exception e) {
            port = "JELLYFIN".equals(mode) ? 8096 : 5667;
        }
        boolean https = swHttps.isChecked();
        StringBuilder url = new StringBuilder(https ? "https://" : "http://").append(host);
        boolean defaultPort = (https && port == 443) || (!https && port == 80);
        if (!defaultPort) url.append(':').append(port);
        final String baseUrl = url.toString();
        final String fallbackName = host;

        btnConnect.setEnabled(false);
        btnConnect.setText("正在连接服务器…");
        new Thread(new Runnable() {
            public void run() {
                // FN ID（不含点的短标识）先经 FN Connect 云端解析成真实地址；
                // 表单里的端口/HTTPS 开关对 FN ID 无效，以解析结果为准。
                // 解析失败时回退按主机名直连：单标签内网主机名（如 mynas）
                // 与 FN ID 形态相同，靠回退保证两种用法都能工作。
                String effectiveBase = baseUrl;
                if (FnConnectResolver.looksLikeFnId(host)) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (!isFinishing()) {
                                btnConnect.setText("正在解析 FN ID " + host + "…");
                            }
                        }
                    });
                    try {
                        effectiveBase = FnConnectResolver.resolve(host);
                    } catch (FnException ex) {
                        L.w("AddServer", "FN ID 解析失败，按主机名直连：" + ex.detail);
                    }
                }
                final String base = effectiveBase;
                // 无论用户选的哪种模式，都按统一顺序探测：/v 跳转 → 飞牛，Info/Public → Jellyfin
                final ConfigCodec.ServerInfo detected =
                        App.from(OfficialAddServerActivity.this).probeServer(base);
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (isFinishing()) {
                            return;
                        }
                        btnConnect.setEnabled(true);
                        btnConnect.setText("连接");
                        ConfigCodec.ServerInfo info = new ConfigCodec.ServerInfo();
                        info.baseUrl = base;
                        info.name = fallbackName;
                        info.port = NetUtil.portOf(base);
                        info.verified = false;
                        if (detected != null) {
                            if (detected.name.length() > 0) info.name = detected.name;
                            info.verified = detected.verified;
                            info.latencyMs = detected.latencyMs;
                        } else {
                            for (ConfigCodec.ServerInfo s : bundle.discovered) {
                                if (base.equals(s.baseUrl)) {
                                    info.name = s.name;
                                    info.verified = s.verified;
                                    break;
                                }
                            }
                        }
                        info.method = "MANUAL";
                        // probe 会把 fnOS 内置的 Jellyfin 标记为 fnos，此处沿用探测结果，
                        // 让后续登录与播放都走自制的飞牛原生 API。
                        info.signature = detected != null && detected.signature.length() > 0
                                ? detected.signature
                                : ("JELLYFIN".equals(mode) ? "jellyfin" : "fnos-api");
                        upsertServer(info);
                        store.save(bundle);
                        Intent data = new Intent();
                        data.putExtra("pendingBaseUrl", info.baseUrl);
                        data.putExtra("pendingName", info.name);
                        data.putExtra("pendingMode", info.apiMode());
                        data.putExtra("pendingMethod", "MANUAL");
                        setResult(RESULT_OK, data);
                        Ui.toast(OfficialAddServerActivity.this, "正在进入账号登录");
                        finish();
                    }
                });
            }
        }, "medianest-connect-server").start();
    }

    private void upsertServer(ConfigCodec.ServerInfo info) {
        for (int i = 0; i < bundle.discovered.size(); i++) {
            ConfigCodec.ServerInfo existing = bundle.discovered.get(i);
            if (info.baseUrl.equals(existing.baseUrl)) {
                bundle.discovered.set(i, info);
                return;
            }
        }
        bundle.discovered.add(info);
    }
}
