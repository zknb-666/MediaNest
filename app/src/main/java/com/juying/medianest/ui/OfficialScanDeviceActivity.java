package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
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
 * Holo「选择影视服务器」页（账号页 / 登录页的「切换服务器」入口）。
 *
 * 数据来源：本地已登录账号（Manual）+ 配置里的探测记录 + 当前服务器；
 * 点击服务器卡切换（有账号直接切换，无账号进登录页），长按手动添加的服务器可移除。
 */
public final class OfficialScanDeviceActivity extends HoloActivity {

    private static final int COLOR_TEXT = 0xFFFFFFFF;

    private static final int CARD_W = 320;
    private static final int CARD_H = 440;
    private static final int CARD_GAP = 32;
    private static final int GRID_LEFT = 96;
    /** 网格相对滚动内容区（内容区从 y=104 开始），绝对 134。 */
    private static final int GRID_TOP_INNER = 30;
    private static final int COL_COUNT = 5;

    private ConfigRepository store;
    private AccountRepository accountStore;
    private ConfigCodec.ConfigBundle bundle;
    private ServerConfig cfg;
    private List<ServerConfig> accounts;
    private int nextViewId = 0x60000;
    private FrameLayout rootView;
    private View dialogOverlay;
    private View pendingFocus;
    private ProgressBar scanSpinner;
    private TextView scanStatus;
    private ScrollView contentScroll;
    private FrameLayout grid;
    private View addCard;
    private final List<View> serverCards = new ArrayList<View>();
    private final Set<String> removedDiscoveryUrls = new HashSet<String>();
    private RemovedServerStore removedServers;
    private int discoveryGeneration;
    private DiscoveryService discovery;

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
        if (cfg != null && cfg.username.length() > 0 && !accountStore.contains(accounts, cfg)) {
            accounts.add(0, cfg);
        }
        setContentView(build());
        enableActionBar(true);
        installActionBarInset();
        getActionBar().setTitle("选择影视服务器");
        final View pf = pendingFocus;
        if (pf != null) {
            rootView.post(new Runnable() {
                public void run() { pf.requestFocus(); }
            });
        }
        startDiscovery();
    }

    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && pendingFocus != null) pendingFocus.requestFocus();
    }

    private int s(int v) { return v; }
    private float sf(int v) { return v; }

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

    // ---------------- UI ----------------

    private View build() {
        serverCards.clear();
        addCard = null;
        grid = null;
        pendingFocus = null;

        DesignCanvasLayout root = new DesignCanvasLayout(this);
        rootView = root;
        root.setBackgroundColor(HoloWidgets.color(this, R.attr.holoBackground));

        scanSpinner = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        scanSpinner.setIndeterminate(true);
        put(root, scanSpinner, 48, 24, 48, 48);

        scanStatus = text("正在搜索局域网服务器…", 30,
                HoloWidgets.color(this, R.attr.holoTextSecondary), Gravity.CENTER_VERTICAL);
        put(root, scanStatus, 112, 24, 1200, 48);

        contentScroll = new ScrollView(this);
        contentScroll.setClipChildren(false);
        FrameLayout.LayoutParams svLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, s(1080 - 104));
        svLp.topMargin = s(104);
        root.addView(contentScroll, svLp);

        List<Entry> entries = collect();
        grid = new FrameLayout(this);
        grid.setClipChildren(false);
        contentScroll.addView(grid, new ViewGroup.LayoutParams(s(1920), s(1080 - 104)));
        updateGridHeight(entries.size() + 1);

        addCard = addServerCard(grid, null, 0, 0);
        for (int i = 0; i < entries.size(); i++) {
            int position = i + 1;
            serverCards.add(addServerCard(grid, entries.get(i),
                    position % COL_COUNT, position / COL_COUNT));
        }
        configureCardFocus();
        // 官方默认焦点在「添加服务器」卡，不在已有服务器上。
        pendingFocus = addCard;
        return root;
    }

    private void updateGridHeight(int cardCount) {
        int height = GridMetrics.height(cardCount, COL_COUNT, CARD_H, CARD_GAP,
                GRID_TOP_INNER, 1080 - 104);
        ViewGroup.LayoutParams lp = grid.getLayoutParams();
        if (lp.height != s(height)) {
            lp.height = s(height);
            grid.setLayoutParams(lp);
        }
    }

    private void put(FrameLayout root, View v, int left, int top, int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s(w), s(h));
        lp.leftMargin = s(left);
        lp.topMargin = s(top);
        root.addView(v, lp);
    }

    /** 添加卡（entry=null）或服务器卡，统一使用 Holo 卡片布局。 */
    private View addServerCard(FrameLayout grid, final Entry entry, int col, int row) {
        final boolean add = entry == null;
        final int left = GRID_LEFT + col * (CARD_W + CARD_GAP);
        final int top = GRID_TOP_INNER + row * (CARD_H + CARD_GAP);

        View card = LayoutInflater.from(this).inflate(R.layout.item_server_card, grid, false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s(CARD_W), s(CARD_H));
        lp.leftMargin = s(left);
        lp.topMargin = s(top);
        card.setId(nextViewId++);
        card.setTag(entry);
        HoloWidgets.makeFocusable(card);
        grid.addView(card, lp);
        bindServerCard(card, entry);

        if (add) {
            card.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    startActivityForResult(new Intent(OfficialScanDeviceActivity.this,
                            OfficialAddServerActivity.class), 1);
                }
            });
        }
        return card;
    }

    private void bindServerCard(View card, final Entry entry) {
        TextView kind = (TextView) card.findViewById(R.id.server_kind);
        ImageView icon = (ImageView) card.findViewById(R.id.server_icon);
        TextView name = (TextView) card.findViewById(R.id.server_name);
        TextView meta = (TextView) card.findViewById(R.id.server_meta);
        if (entry == null) {
            kind.setText("");
            icon.setImageResource(android.R.drawable.ic_input_add);
            name.setText("添加服务器");
            meta.setText("");
            meta.setVisibility(View.GONE);
            return;
        }
        card.setTag(entry);
        kind.setText((entry.manual ? "手动 · " : "") + typeLabel(entry.mode));
        icon.setImageResource("JELLYFIN".equalsIgnoreCase(entry.mode)
                ? android.R.drawable.ic_media_play : android.R.drawable.ic_menu_myplaces);
        name.setText(entry.name);
        meta.setText(entry.sub);
        meta.setVisibility(entry.sub.length() == 0 ? View.GONE : View.VISIBLE);
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openEntry(entry); }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                if (entry.manual) {
                    showRemoveDialog(entry);
                } else {
                    Ui.toast(OfficialScanDeviceActivity.this, "仅支持移除手动添加的服务器");
                }
                return true;
            }
        });
    }

    private boolean focusCard(int position) {
        if (position == 0) {
            return addCard != null && addCard.requestFocus();
        }
        int index = position - 1;
        return index >= 0 && index < serverCards.size() && serverCards.get(index).requestFocus();
    }

    private void configureCardFocus() {
        int count = serverCards.size() + 1;
        for (int position = 0; position < count; position++) {
            final int cardPosition = position;
            View card = position == 0 ? addCard : serverCards.get(position - 1);
            int row = position / COL_COUNT;
            int col = position % COL_COUNT;
            int left = col == 0 ? position : position - 1;
            int right = col == COL_COUNT - 1 || position == count - 1 ? position : position + 1;
            int up = row == 0 ? position : position - COL_COUNT;
            int down = position + COL_COUNT < count ? position + COL_COUNT : position;
            card.setNextFocusLeftId(focusId(position, left));
            card.setNextFocusRightId(focusId(position, right));
            card.setNextFocusUpId(row == 0 ? android.R.id.home : focusId(position, up));
            card.setNextFocusDownId(focusId(position, down));
            card.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (event.getAction() != KeyEvent.ACTION_DOWN) {
                        return false;
                    }
                    int direction = HoloFocus.direction(keyCode);
                    if (direction < 0) {
                        return false;
                    }
                    int next = GridNavigation.moveWithoutRowWrap(cardPosition,
                            serverCards.size() + 1, COL_COUNT, direction);
                    if (next >= 0) {
                        return focusCard(next);
                    }
                    if (direction == GridNavigation.UP && cardPosition < COL_COUNT) {
                        View actionBarTarget = v.focusSearch(View.FOCUS_UP);
                        return actionBarTarget == null || actionBarTarget.requestFocus();
                    }
                    return true;
                }
            });
        }
    }

    private int focusId(int position, int target) {
        if (target == position) {
            return position == 0 ? addCard.getId() : serverCards.get(position - 1).getId();
        }
        return target == 0 ? addCard.getId() : serverCards.get(target - 1).getId();
    }

    private static String typeLabel(String mode) {
        return "JELLYFIN".equalsIgnoreCase(mode) ? "Jellyfin" : "飞牛影视";
    }

    private TextView text(String value, int size, int color, int gravity) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(size));
        v.setTextColor(color);
        v.setGravity(gravity);
        return v;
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

    private void refreshCards(String focusBaseUrl) {
        View focused = getCurrentFocus();
        String keep = focused == null ? focusBaseUrl : null;
        if (focused != null && focused.getTag() instanceof Entry) {
            keep = ((Entry) focused.getTag()).baseUrl;
        }
        final View keepFocus = focused;
        final String target = keep;
        int scrollY = contentScroll == null ? 0 : contentScroll.getScrollY();

        List<Entry> entries = collect();
        List<View> previous = new ArrayList<View>(serverCards);
        serverCards.clear();
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            View card = null;
            for (int j = 0; j < previous.size(); j++) {
                Entry old = (Entry) previous.get(j).getTag();
                if (norm(old.baseUrl).equals(norm(entry.baseUrl))) {
                    card = previous.remove(j);
                    break;
                }
            }
            if (card == null) {
                int position = i + 1;
                card = addServerCard(grid, entry,
                        position % COL_COUNT, position / COL_COUNT);
            }
            serverCards.add(card);
        }
        for (View removed : previous) {
            grid.removeView(removed);
        }
        for (int i = 0; i < entries.size(); i++) {
            View card = serverCards.get(i);
            bindServerCard(card, entries.get(i));
            int position = i + 1;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) card.getLayoutParams();
            lp.leftMargin = s(GRID_LEFT + (position % COL_COUNT) * (CARD_W + CARD_GAP));
            lp.topMargin = s(GRID_TOP_INNER + (position / COL_COUNT) * (CARD_H + CARD_GAP));
            card.setLayoutParams(lp);
        }
        updateGridHeight(entries.size() + 1);
        configureCardFocus();
        rootView.post(new Runnable() {
            public void run() {
                if (keepFocus != null && keepFocus.getParent() != null) {
                    keepFocus.requestFocus();
                } else {
                    View focus = target == null ? pendingFocus : findCard(target);
                    if (focus != null) focus.requestFocus();
                }
                if (contentScroll != null) contentScroll.scrollTo(0, scrollY);
            }
        });
    }

    private View findCard(String baseUrl) {
        if (rootView == null) return null;
        return findCard(rootView, baseUrl);
    }

    private View findCard(View view, String baseUrl) {
        if (view.getTag() instanceof Entry
                && norm(((Entry) view.getTag()).baseUrl).equals(norm(baseUrl))) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findCard(group.getChildAt(i), baseUrl);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void openLogin(String baseUrl, String name, String mode, String method) {
        Intent i = new Intent(this, OfficialLoginActivity.class);
        i.putExtra("pendingBaseUrl", baseUrl);
        i.putExtra("pendingName", name);
        i.putExtra("pendingMode", mode);
        i.putExtra("pendingMethod", method);
        startActivity(i);
    }

    // ---------------- 交互 ----------------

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
        if (dialogOverlay != null || rootView == null) return;

        final FrameLayout overlay = new FrameLayout(this);
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { /* 拦截点击 */ }
        });
        rootView.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dialogOverlay = overlay;

        FrameLayout box = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF2A2C31);
        bg.setCornerRadius(sf(16));
        box.setBackground(bg);
        put(overlay, box, 693, 338, 534, 403);

        put(box, text("移除服务器", 26, 0xFF8E8F92, Gravity.CENTER_VERTICAL), 32, 32, 470, 42);
        TextView hint = text("确定移除 " + entry.name + " 服务器？", 34, COLOR_TEXT, Gravity.CENTER_VERTICAL);
        hint.setTypeface(Typeface.DEFAULT_BOLD);
        put(box, hint, 32, 128, 470, 49);

        TextView remove = new TextView(this);
        remove.setText("移除");
        remove.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(32));
        remove.setTextColor(0xFF000000);
        remove.setGravity(Gravity.CENTER);
        remove.setFocusable(true);
        remove.setClickable(true);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(0xFFFFFFFF);
        pillBg.setCornerRadius(sf(35));
        remove.setBackground(pillBg);
        remove.setId(nextViewId++);
        put(box, remove, 23, 228, 488, 70);

        TextView cancel = text("取消", 32, 0xFFD7D8DB, Gravity.CENTER);
        cancel.setFocusable(true);
        cancel.setClickable(true);
        cancel.setId(nextViewId++);
        put(box, cancel, 32, 303, 470, 68);

        remove.setNextFocusDownId(cancel.getId());
        cancel.setNextFocusUpId(remove.getId());
        remove.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dismissDialog();
                removeEntry(entry);
            }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dismissDialog(); }
        });
        remove.requestFocus();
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

    private void dismissDialog() {
        if (dialogOverlay == null) return;
        rootView.removeView(dialogOverlay);
        dialogOverlay = null;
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
        discoveryGeneration++;
        if (discovery != null) discovery.cancel();
        super.onDestroy();
    }

    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (dialogOverlay != null) {
                dismissDialog();
                return true;
            }
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
