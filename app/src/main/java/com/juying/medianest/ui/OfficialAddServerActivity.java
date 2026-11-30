package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.domain.repository.ConfigRepository;

/**
 * Holo「添加影视服务器」页。
 *
 * 连接后把服务器返回给「选择影视服务器」页，并立即进入账号登录。
 */
public final class OfficialAddServerActivity extends HoloActivity {

    private ConfigRepository store;
    private ConfigCodec.ConfigBundle bundle;
    private EditText etHost;
    private EditText etPort;
    private Switch swHttps;
    private TextView btnConnect;
    private String selectedMode = "FNOS";

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = App.from(this).config();
        bundle = store.load();
        setContentView(build());
        enableActionBar(true);
        installActionBarInset();
        getActionBar().setTitle("添加影视服务器");
    }

    private View build() {
        View root = LayoutInflater.from(this).inflate(R.layout.activity_add_server_holo, null, false);
        etHost = (EditText) root.findViewById(R.id.add_server_host);
        etPort = (EditText) root.findViewById(R.id.add_server_port);
        swHttps = (Switch) root.findViewById(R.id.add_server_https);
        btnConnect = (TextView) root.findViewById(R.id.add_server_connect);
        RadioGroup types = (RadioGroup) root.findViewById(R.id.add_server_type);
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
        return root;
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
        final int finalPort = port;
        btnConnect.setEnabled(false);
        btnConnect.setText("正在连接服务器…");
        new Thread(new Runnable() {
            public void run() {
                final ConfigCodec.ServerInfo detected = "JELLYFIN".equals(mode)
                        ? App.from(OfficialAddServerActivity.this).probeJellyfin(baseUrl) : null;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (isFinishing()) {
                            return;
                        }
                        btnConnect.setEnabled(true);
                        btnConnect.setText("连接");
                        ConfigCodec.ServerInfo info = new ConfigCodec.ServerInfo();
                        info.baseUrl = baseUrl;
                        info.name = fallbackName;
                        info.port = finalPort;
                        info.verified = false;
                        if (detected != null) {
                            info.name = detected.name;
                            info.verified = detected.verified;
                            info.latencyMs = detected.latencyMs;
                        } else {
                            for (ConfigCodec.ServerInfo s : bundle.discovered) {
                                if (baseUrl.equals(s.baseUrl)) {
                                    info.name = s.name;
                                    info.verified = s.verified;
                                    break;
                                }
                            }
                        }
                        info.method = "MANUAL";
                        info.signature = "JELLYFIN".equals(mode) ? "jellyfin" : "fnos-api";
                        upsertServer(info);
                        store.save(bundle);
                        Intent data = new Intent();
                        data.putExtra("pendingBaseUrl", info.baseUrl);
                        data.putExtra("pendingName", info.name);
                        data.putExtra("pendingMode", mode);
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

    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
