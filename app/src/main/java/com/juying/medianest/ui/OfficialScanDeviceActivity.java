package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.repository.AccountRepository;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.domain.usecase.DiscoveryService;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 「选择影视服务器」页（账号页 / 登录页的「切换服务器」入口）。
 *
 * 数据来源：本地已登录账号（Manual）+ 配置里的探测记录 + 当前服务器；
 * 点击列表项切换（有账号直接切换，无账号进登录页），长按手动添加的服务器可移除。
 */
public final class OfficialScanDeviceActivity extends PlatformActivity {

    private ConfigRepository store;
    private AccountRepository accountStore;
    private ConfigCodec.ConfigBundle bundle;
    private ServerConfig cfg;
    private List<ServerConfig> accounts;
    private List<Entry> entries = new ArrayList<Entry>();
    private ListView serverList;
    private Button addServer;
    private ProgressBar scanSpinner;
    private TextView scanStatus;
    private final Set<String> removedDiscoveryUrls = new HashSet<String>();
    private RemovedServerStore removedServers;
    private int discoveryGeneration;
    private DiscoveryService discovery;
    private AlertDialog removeDialog;

    private static final class Entry {
        String name;
        String sub;
        String baseUrl;
        String mode;
        String method;
        ServerConfig account;
        boolean manual;
    }

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = App.from(this).config();
        accountStore = App.from(this).accounts();
        removedServers = new RemovedServerStore(this);
        removedDiscoveryUrls.addAll(removedServers.load());
        bundle = store.load();
        cfg = bundle.server;
        accounts = accountStore.load();
        // NAS 管理后台（5666/5667）不是影视入口，剔除历史扫描残留
        if (purgeNasAdminPorts(bundle.discovered)) {
            store.save(bundle);
        }
        if (cfg != null && cfg.username.length() > 0 && !accountStore.contains(accounts, cfg)) {
            accounts.add(0, cfg);
        }
        setContentView(R.layout.activity_server_native);
        serverList = (ListView) findViewById(R.id.server_list);
        addServer = (Button) findViewById(R.id.server_add);
        scanSpinner = (ProgressBar) findViewById(R.id.server_scan_spinner);
        scanStatus = (TextView) findViewById(R.id.server_scan_status);
        enableActionBar(true);
        getActionBar().setTitle("选择影视服务器");
        refreshCards(null);
        addServer.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivityForResult(new Intent(OfficialScanDeviceActivity.this,
                        OfficialAddServerActivity.class), 1);
            }
        });
        serverList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                openEntry(entries.get(position));
            }
        });
        serverList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                showRemoveDialog(entries.get(position));
                return true;
            }
        });
        startDiscovery();
    }

    private List<Entry> collect() {
        List<Entry> list = new ArrayList<Entry>();
        List<String> seen = new ArrayList<String>();
        for (ServerConfig a : accounts) {
            if (ServerRemovalPolicy.isDiscoveryUrlSuppressed(removedDiscoveryUrls, a.baseUrl)) {
                continue;
            }
            Entry e = new Entry();
            e.account = a;
            e.manual = "MANUAL".equalsIgnoreCase(a.sourceMethod);
            e.baseUrl = a.baseUrl;
            e.mode = a.apiMode;
            e.method = a.sourceMethod;
            e.name = a.serverName.length() > 0 ? a.serverName : hostOf(a.baseUrl);
            e.sub = a.username;
            if (!seen.contains(norm(a.baseUrl))) {
                seen.add(norm(a.baseUrl));
                list.add(e);
            }
        }
        if (ServerRemovalPolicy.hasCollectableCurrentServer(cfg)
                && !ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                    removedDiscoveryUrls, cfg.baseUrl)
                && !seen.contains(norm(cfg.baseUrl))) {
            Entry e = new Entry();
            e.manual = "MANUAL".equalsIgnoreCase(cfg.sourceMethod);
            e.baseUrl = cfg.baseUrl;
            e.mode = cfg.apiMode;
            e.method = cfg.sourceMethod;
            e.name = cfg.serverName.length() > 0 ? cfg.serverName : hostOf(cfg.baseUrl);
            e.sub = cfg.username;
            seen.add(norm(cfg.baseUrl));
            list.add(e);
        }
        for (ConfigCodec.ServerInfo info : bundle.discovered) {
            if (info.baseUrl.length() == 0 || seen.contains(norm(info.baseUrl))
                    || ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                        removedDiscoveryUrls, info.baseUrl)) continue;
            Entry e = new Entry();
            e.manual = "MANUAL".equalsIgnoreCase(info.method);
            e.baseUrl = info.baseUrl;
            e.mode = info.apiMode();
            e.method = info.method;
            e.name = info.name.length() > 0 ? info.name : hostOf(info.baseUrl);
            e.sub = hostOf(info.baseUrl);
            seen.add(norm(info.baseUrl));
            list.add(e);
        }
        return list;
    }

    /** NAS 管理后台默认端口（HTTP 5666 / HTTPS 5667），不应作为影视服务器展示。 */
    private static boolean purgeNasAdminPorts(List<ConfigCodec.ServerInfo> servers) {
        boolean changed = false;
        for (int i = servers.size() - 1; i >= 0; i--) {
            int port = servers.get(i).port;
            if (port == 5666 || port == 5667) {
                servers.remove(i);
                changed = true;
            }
        }
        return changed;
    }

    private static String norm(String url) {
        if (url == null) return "";
        String v = url.trim().toLowerCase();
        while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
        return v;
    }

    private static String hostOf(String baseUrl) {
        if (baseUrl == null) return "";
        String v = baseUrl.replaceFirst("^[a-zA-Z]+://", "");
        int slash = v.indexOf('/');
        return slash > 0 ? v.substring(0, slash) : v;
    }

    private static String typeLabel(String mode) {
        return "JELLYFIN".equalsIgnoreCase(mode) ? "Jellyfin" : "飞牛影视";
    }

    private void refreshCards(String focusBaseUrl) {
        entries = collect();
        List<Adapters.ServerRow> rows = new ArrayList<Adapters.ServerRow>();
        for (Entry entry : entries) {
            String badge = (entry.manual ? "手动 · " : "") + typeLabel(entry.mode);
            int icon = "JELLYFIN".equalsIgnoreCase(entry.mode)
                    ? R.drawable.ic_server_jellyfin : R.drawable.ic_server_fnos;
            rows.add(new Adapters.ServerRow(entry.name, entry.sub, badge, entry.baseUrl, icon));
        }
        serverList.setAdapter(new Adapters.ServerAdapter(this, rows));
        if (focusBaseUrl != null) {
            for (int i = 0; i < entries.size(); i++) {
                if (norm(focusBaseUrl).equals(norm(entries.get(i).baseUrl))) {
                    final int position = i;
                    serverList.post(new Runnable() {
                        public void run() {
                            serverList.setSelection(position);
                            View row = serverList.getChildAt(
                                    position - serverList.getFirstVisiblePosition());
                            if (row != null) row.requestFocus();
                        }
                    });
                    break;
                }
            }
        }
    }

    private void startDiscovery() {
        if (discovery != null) discovery.cancel();
        final int generation = ++discoveryGeneration;
        scanSpinner.setVisibility(View.VISIBLE);
        scanStatus.setText("正在搜索局域网服务器…");
        ServerConfig discoveryConfig = cfg == null ? new ServerConfig() : cfg.copy();
        if (ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                removedDiscoveryUrls, discoveryConfig.baseUrl)) {
            discoveryConfig.baseUrl = "";
        }
        List<ConfigCodec.ServerInfo> known = ServerRemovalPolicy.filterSuppressed(
                bundle.discovered, removedDiscoveryUrls);
        discovery = App.from(this).discovery(this);
        discovery.discover(discoveryConfig, known, new DiscoveryService.Callback() {
            public void onProgress(final String text) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (generation != discoveryGeneration) return;
                        scanStatus.setText(text);
                    }
                });
            }

            public void onFound(final ConfigCodec.ServerInfo server) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (generation != discoveryGeneration
                                || ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                                    removedDiscoveryUrls, server.baseUrl)) {
                            return;
                        }
                        int index = serverIndex(server.baseUrl);
                        if (index < 0) {
                            bundle.discovered.add(server);
                        } else {
                            bundle.discovered.get(index).mergeDiscovery(server);
                        }
                        refreshCards(server.baseUrl);
                    }
                });
            }

            public void onDone(final List<ConfigCodec.ServerInfo> result) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (generation != discoveryGeneration) return;
                        List<ConfigCodec.ServerInfo> visible = ServerRemovalPolicy.filterSuppressed(
                                result, removedDiscoveryUrls);
                        bundle.discovered = ServerRemovalPolicy.filterSuppressed(
                                bundle.discovered, removedDiscoveryUrls);
                        scanSpinner.setVisibility(View.GONE);
                        scanStatus.setText("扫描完成，找到 " + visible.size() + " 台服务器");
                        store.save(bundle);
                        refreshCards(null);
                    }
                });
            }
        });
    }

    private int serverIndex(String baseUrl) {
        for (int i = 0; i < bundle.discovered.size(); i++) {
            if (norm(bundle.discovered.get(i).baseUrl).equals(norm(baseUrl))) return i;
        }
        return -1;
    }

    private void openLogin(String baseUrl, String name, String mode, String method) {
        Intent i = new Intent(this, OfficialLoginActivity.class);
        i.putExtra("pendingBaseUrl", baseUrl);
        i.putExtra("pendingName", name);
        i.putExtra("pendingMode", mode);
        i.putExtra("pendingMethod", method);
        startActivity(i);
    }

    private void openEntry(Entry entry) {
        if (entry.account != null) {
            bundle.server = entry.account;
            cfg = entry.account;
            store.save(bundle);
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
            finish();
        } else {
            openLogin(entry.baseUrl, entry.name, entry.mode, entry.method);
        }
    }

    private void showRemoveDialog(final Entry entry) {
        if (!entry.manual) {
            Ui.toast(this, "仅支持移除手动添加的服务器");
            return;
        }
        if (removeDialog != null && removeDialog.isShowing()) return;
        removeDialog = new AlertDialog.Builder(this)
                .setTitle("移除服务器")
                .setMessage("确定移除 " + entry.name + " 服务器？")
                .setPositiveButton("移除", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        removeEntry(entry);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .create();
        removeDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface dialog) {
                removeDialog = null;
            }
        });
        removeDialog.show();
    }

    private void removeEntry(Entry entry) {
        ServerRemovalPolicy.suppressDiscoveryUrl(removedDiscoveryUrls, entry.baseUrl);
        removedServers.save(removedDiscoveryUrls);
        ServerRemovalPolicy.removeAccountsForUrl(accounts, entry.baseUrl);
        accountStore.save(accounts);
        for (int i = bundle.discovered.size() - 1; i >= 0; i--) {
            if (norm(bundle.discovered.get(i).baseUrl).equals(norm(entry.baseUrl))) {
                bundle.discovered.remove(i);
            }
        }
        ServerRemovalPolicy.clearCurrentConnection(cfg, entry.baseUrl);
        store.save(bundle);
        refreshCards(null);
    }

    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 1) {
            bundle = store.load();
            cfg = bundle.server;
            accounts = accountStore.load();
            if (resultCode == RESULT_OK && data != null) {
                String baseUrl = data.getStringExtra("pendingBaseUrl");
                String name = data.getStringExtra("pendingName");
                String mode = data.getStringExtra("pendingMode");
                String method = data.getStringExtra("pendingMethod");
                if (baseUrl != null && baseUrl.length() > 0) {
                    ServerRemovalPolicy.allowDiscoveryUrl(removedDiscoveryUrls, baseUrl);
                    removedServers.save(removedDiscoveryUrls);
                    refreshCards(null);
                    openLogin(baseUrl, name, mode, method);
                    return;
                }
            }
            refreshCards(null);
        }
    }

    protected void onDestroy() {
        if (removeDialog != null) {
            removeDialog.setOnDismissListener(null);
            removeDialog.dismiss();
            removeDialog = null;
        }
        discoveryGeneration++;
        if (discovery != null) discovery.cancel();
        super.onDestroy();
    }
}
