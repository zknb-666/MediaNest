package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.domain.repository.AccountRepository;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.ServerConfig;

import java.util.List;

/**
 * 「账号管理」页：本地账号列表（SharedPreferences fntv_accounts），每项为完整 ServerConfig JSON。
 * 点击当前账号询问是否移除，点击其他账号切换；表单与列表均为平台控件。
 */
public final class OfficialAccountActivity extends PlatformActivity {

    private ConfigRepository store;
    private AccountRepository accountStore;
    private ConfigCodec.ConfigBundle bundle;
    private ServerConfig cfg;
    private List<ServerConfig> accounts;
    private ListView accountList;
    private AlertDialog removeDialog;
    private ImageLoader imageLoader;

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = App.from(this).config();
        accountStore = App.from(this).accounts();
        bundle = store.load();
        cfg = bundle.server;
        accounts = accountStore.load();
        ensureCurrentInAccounts();

        setContentView(R.layout.activity_account_native);
        accountList = (ListView) findViewById(R.id.account_list);
        imageLoader = new ImageLoader(this);
        enableActionBar(true);
        if (getActionBar() != null) getActionBar().setTitle(R.string.title_account);

        String srv = (cfg != null && cfg.serverName.length() > 0) ? cfg.serverName
                : (cfg != null ? cfg.displayLabel() : "");
        String user = cfg != null ? cfg.username : "";
        String header = user.length() > 0 ? srv + " · " + user : srv;
        ((TextView) findViewById(R.id.account_header)).setText(header);
        findViewById(R.id.account_switch_server).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(OfficialAccountActivity.this,
                        OfficialScanDeviceActivity.class));
            }
        });
        findViewById(R.id.account_add).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(OfficialAccountActivity.this,
                        OfficialLoginActivity.class));
            }
        });
        bindList();
    }

    private void bindList() {
        accountList.setAdapter(new AccountAdapter(accounts));
        accountList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                ServerConfig account = accounts.get(position);
                if (isCurrent(account)) showRemoveDialog();
                else switchTo(account);
            }
        });
    }

    private final class AccountAdapter extends ArrayAdapter<ServerConfig> {
        private final LayoutInflater inflater;

        AccountAdapter(List<ServerConfig> values) {
            super(OfficialAccountActivity.this, R.layout.item_account, values);
            inflater = LayoutInflater.from(OfficialAccountActivity.this);
        }

        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView == null
                    ? inflater.inflate(R.layout.item_account, parent, false) : convertView;
            ServerConfig account = getItem(position);
            ((TextView) row.findViewById(R.id.account_name)).setText(account.username);
            ((TextView) row.findViewById(R.id.account_server)).setText(account.displayLabel());
            ((TextView) row.findViewById(R.id.account_state)).setText(
                    isCurrent(account) ? R.string.current_account : R.string.switch_to_account);

            // 右侧：服务器类型图标
            ImageView serverIcon = (ImageView) row.findViewById(R.id.account_server_icon);
            if ("JELLYFIN".equals(account.apiMode)) {
                serverIcon.setImageResource(R.drawable.ic_server_jellyfin);
            } else {
                serverIcon.setImageResource(R.drawable.ic_server_fnos);
            }

            // 左侧：用户头像
            ImageView avatar = (ImageView) row.findViewById(R.id.account_avatar);
            avatar.setImageResource(R.drawable.ic_action_account);
            String avatarUrl = buildAvatarUrl(account);
            if (avatarUrl != null) {
                imageLoader.load(avatarUrl, avatar, account.token, R.drawable.ic_action_account);
            }
            return row;
        }
    }

    /** 根据服务器类型构造用户头像 URL；返回 null 表示无可用头像接口。 */
    private String buildAvatarUrl(ServerConfig account) {
        if (account == null || account.baseUrl.length() == 0) return null;
        if ("JELLYFIN".equals(account.apiMode)) {
            if (account.userId.length() == 0) return null;
            // Jellyfin: GET /Users/{userId}/Images/Primary
            return account.baseUrl.replaceAll("/$", "")
                    + "/Users/" + account.userId + "/Images/Primary";
        }
        // fnOS 及其他：暂未提供用户头像 API
        return null;
    }

    private void ensureCurrentInAccounts() {
        if (cfg == null || cfg.username.length() == 0) return;
        if (!accountStore.contains(accounts, cfg)) {
            accounts.add(0, ServerConfig.fromJson(cfg.toJson()));
            accountStore.save(accounts);
        }
    }

    private boolean isCurrent(ServerConfig c) {
        return accountStore.same(c, cfg);
    }

    private void logout() {
        if (cfg != null) {
            // 先按退出前的用户名/地址移除账号，再清空字段，
            // 否则清空后再比对会把条目留在本地列表里
            for (int i = accounts.size() - 1; i >= 0; i--) {
                if (accountStore.same(accounts.get(i), cfg)) accounts.remove(i);
            }
            cfg.username = "";
            cfg.password = "";
            cfg.token = "";
            cfg.userId = "";
        }
        bundle.server = cfg;
        store.save(bundle);
        accountStore.save(accounts);
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }

    private void switchTo(ServerConfig target) {
        bundle.server = target;
        cfg = target;
        store.save(bundle);
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }

    private void showRemoveDialog() {
        if (removeDialog != null && removeDialog.isShowing()) return;
        String user = cfg != null ? cfg.username : "";
        removeDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.remove_account)
                .setMessage("确定移除 " + user + " 账号？")
                .setPositiveButton(R.string.remove_account, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        logout();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .create();
        removeDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface dialog) {
                removeDialog = null;
            }
        });
        removeDialog.show();
    }

    protected void onDestroy() {
        if (removeDialog != null) {
            removeDialog.setOnDismissListener(null);
            removeDialog.dismiss();
            removeDialog = null;
        }
        super.onDestroy();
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
