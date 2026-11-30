package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.domain.repository.AccountRepository;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.ServerConfig;

import java.util.ArrayList;
import java.util.List;

/**
 * Holo「账号管理」页。
 *
 * 用户列表为客户端本地存储（SharedPreferences fntv_accounts），每项为完整 ServerConfig JSON。
 * 当前账号使用 selected 状态，遥控焦点使用 focused 状态，由 Holo selector 统一呈现。
 */
public final class OfficialAccountActivity extends HoloActivity {

    /** 网格：卡片 320×440，间距 32，起点 x=96，每行 5 张。 */
    private static final int CARD_W = 320;
    private static final int CARD_H = 440;
    private static final int CARD_GAP = 32;
    private static final int GRID_LEFT = 96;
    private static final int GRID_TOP = 24;
    private static final int COL_COUNT = 5;

    private ConfigRepository store;
    private AccountRepository accountStore;
    private ConfigCodec.ConfigBundle bundle;
    private ServerConfig cfg;
    private List<ServerConfig> accounts;
    private int nextViewId = 0x30000;
    private View initialFocus;

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = App.from(this).config();
        accountStore = App.from(this).accounts();
        bundle = store.load();
        cfg = bundle.server;
        accounts = accountStore.load();
        ensureCurrentInAccounts();
        setContentView(build());
        enableActionBar(true);
        installActionBarInset();
        if (getActionBar() != null) getActionBar().setTitle(R.string.title_account);
        final View pf = initialFocus;
        if (pf != null) {
            pf.post(new Runnable() {
                public void run() { pf.requestFocus(); }
            });
        }
    }

    private int s(int v) { return v; }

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

    // ---------------- UI 构建 ----------------

    private View build() {
        DesignCanvasLayout root = new DesignCanvasLayout(this);
        root.setBackgroundColor(HoloWidgets.color(this, R.attr.holoBackground));

        String srv = (cfg != null && cfg.serverName.length() > 0) ? cfg.serverName
                : (cfg != null ? cfg.displayLabel() : "");
        String user = cfg != null ? cfg.username : "";
        String header = user.length() > 0 ? srv + " · " + user : srv;
        TextView serverName = label(header, 36,
                HoloWidgets.color(this, R.attr.holoTextSecondary));
        put(root, serverName, 96, 32, 1300, 56);

        final TextView switchBtn = HoloWidgets.button(this, R.string.switch_server,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(OfficialAccountActivity.this,
                                OfficialScanDeviceActivity.class));
                    }
                });
        switchBtn.setId(nextViewId++);
        put(root, switchBtn, 1534, 16, 290, 112);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        FrameLayout.LayoutParams scrollLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, s(920));
        scrollLp.topMargin = s(160);
        root.addView(scroll, scrollLp);

        FrameLayout grid = new FrameLayout(this);
        grid.setClipChildren(false);
        int cardCount = accounts.size() + 1;
        int gridHeight = GridMetrics.height(cardCount, COL_COUNT, CARD_H, CARD_GAP,
                GRID_TOP, 920);
        scroll.addView(grid, new FrameLayout.LayoutParams(s(1920), s(gridHeight)));

        List<View> cards = new ArrayList<View>();
        cards.add(addAddUserCard(grid, 0));
        for (int i = 0; i < accounts.size(); i++) {
            cards.add(addAccountCard(grid, accounts.get(i), i + 1));
        }

        List<List<View>> rows = new ArrayList<List<View>>();
        for (int i = 0; i < cards.size(); i += COL_COUNT) {
            List<View> row = new ArrayList<View>();
            int end = Math.min(i + COL_COUNT, cards.size());
            for (int j = i; j < end; j++) row.add(cards.get(j));
            rows.add(row);
        }
        HoloFocus.linkGrid(rows, switchBtn, null, false);
        switchBtn.setNextFocusLeftId(switchBtn.getId());
        switchBtn.setNextFocusRightId(switchBtn.getId());
        switchBtn.setNextFocusDownId(cards.get(0).getId());

        View focusTarget = cards.get(0);
        for (int i = 0; i < accounts.size(); i++) {
            if (isCurrent(accounts.get(i))) {
                focusTarget = cards.get(i + 1);
                break;
            }
        }
        initialFocus = focusTarget;
        return root;
    }

    private int cardLeft(int position) {
        return GRID_LEFT + (position % COL_COUNT) * (CARD_W + CARD_GAP);
    }

    private int cardTop(int position) {
        return GRID_TOP + (position / COL_COUNT) * (CARD_H + CARD_GAP);
    }

    private void put(FrameLayout root, View v, int left, int top, int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s(w), s(h));
        lp.leftMargin = s(left);
        lp.topMargin = s(top);
        root.addView(v, lp);
    }

    private View addAddUserCard(FrameLayout grid, int position) {
        View card = LayoutInflater.from(this).inflate(R.layout.item_account_card, grid, false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s(CARD_W), s(CARD_H));
        lp.leftMargin = s(cardLeft(position));
        lp.topMargin = s(cardTop(position));
        grid.addView(card, lp);

        ImageView icon = (ImageView) ((ViewGroup) card).getChildAt(0);
        icon.setImageResource(android.R.drawable.ic_input_add);
        TextView name = (TextView) card.findViewById(R.id.account_name);
        TextView state = (TextView) card.findViewById(R.id.account_state);
        name.setText(R.string.add_user);
        state.setVisibility(View.GONE);
        card.setSelected(false);
        HoloWidgets.makeFocusable(card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(OfficialAccountActivity.this,
                        OfficialLoginActivity.class));
            }
        });
        return card;
    }

    /** 账号卡：用户名 + 「当前账号」/「切换到该账号」。 */
    private View addAccountCard(FrameLayout grid, final ServerConfig account, int position) {
        final boolean current = isCurrent(account);
        View card = LayoutInflater.from(this).inflate(R.layout.item_account_card, grid, false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s(CARD_W), s(CARD_H));
        lp.leftMargin = s(cardLeft(position));
        lp.topMargin = s(cardTop(position));
        grid.addView(card, lp);

        TextView name = (TextView) card.findViewById(R.id.account_name);
        TextView state = (TextView) card.findViewById(R.id.account_state);
        name.setText(account.username);
        state.setText(current ? R.string.current_account : R.string.switch_to_account);
        card.setSelected(isCurrent(account));
        HoloWidgets.makeFocusable(card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (current) showRemoveDialog();
                else switchTo(account);
            }
        });
        return card;
    }

    // ---------------- 移除账号确认框 ----------------

    private void showRemoveDialog() {
        String user = cfg != null ? cfg.username : "";
        HoloWidgets.dialog(this, R.string.remove_account,
                "确定移除 " + user + " 账号？",
                R.string.remove_account, new Runnable() {
                    @Override
                    public void run() { logout(); }
                },
                R.string.cancel, null);
    }

    // ---------------- 视图工厂 ----------------

    private TextView label(String text, int size, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size);
        v.setTextColor(color);
        v.setGravity(android.view.Gravity.CENTER_VERTICAL);
        return v;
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
