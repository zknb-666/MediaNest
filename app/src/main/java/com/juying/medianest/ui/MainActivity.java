package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;
import com.juying.medianest.core.util.L;

import android.app.ActionBar;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.juying.medianest.core.model.Capability;
import com.juying.medianest.ui.ImageLoader;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.policy.FilterEngine;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.model.Library;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.policy.QualityBadges;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.core.policy.ViewRules;
import com.juying.medianest.domain.usecase.MediaUseCases;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 首页：原生 ActionBar 顶部 Tabs + 媒体库卡片、继续观看横卡、影片海报网格。
 *
 * 遥控器：方向键在系统 LinearLayout 焦点链上移动，OK 由 setOnClickListener + onKeyDown 兜底，
 *        返回键弹确认框，菜单键打开 ActionBar 菜单。焦点态由 Holo 选择器高亮。
 *
 * minSdk=16：内容绘制在共享设计画布上，图片加载走自研 ImageLoader（线程池 + LRU），
 *          无 RecyclerView/Glide 依赖。
 */
public final class MainActivity extends HoloActivity {

    private static final String[] CAT_KEYS = {"all", "movie", "tv", "live", "other"};
    private static final int[] CAT_LABELS = {
            R.string.cat_all, R.string.cat_movie, R.string.cat_tv, R.string.cat_live, R.string.cat_other
    };

    private ConfigRepository store;
    private ConfigCodec.ConfigBundle bundle;
    private ServerConfig cfg;
    private MediaUseCases api;
    private ImageLoader imageLoader;

    private LinearLayout contentList;
    private ScrollView contentScroll;

    private String currentCategory = "home"; // home/favorite/lib:<guid>/all/movie/tv/live/other
    private List<MediaItem> allItems = new ArrayList<MediaItem>();
    /** 网页端「媒体库」分组是动态的：mdb/list 每次返回当下所有库，新增/删除即时同步。 */
    private List<Library> libraries = new ArrayList<Library>();
    /** 服务端 mediadb/sum 的真实计数（total=352 / live=334 / 各库 guid）。 */
    private Map<String, Integer> serverCounts = new LinkedHashMap<String, Integer>();
    private final HomeLoadState loadState = new HomeLoadState();
    private boolean redirected = false;
    private boolean selectingTabProgrammatically;
    private long lastOpenAt = 0L;

    // ---- 筛选 / 排序 / 布局：按页面类型区分，布局偏好按分类持久化 ----
    private static final String VIEW_PREFS = "fntv_view_prefs";
    /** 当前范围可用的筛选维度，来自 tag/list（不同库返回的维度不同）。 */
    private FilterEngine.TagSet filterTags = new FilterEngine.TagSet();
    /** 用户在筛选面板里选中的值；key 为维度 id，值为「全部」时等同于未选。 */
    private Map<String, String> filterSelection = new LinkedHashMap<String, String>();
    /** 筛选以独立弹窗呈现：方向键只在弹窗内循环，BACK / 「关闭」退出。 */
    private AlertDialog filterDialog = null;
    private View filterDialogRoot = null;
    /** 动态创建的筛选控件没有 XML id，用独立号段分配 id 以建立显式方向键焦点链。 */
    private int focusIdCounter = 0x10000;
    private final List<View> filterBarViews = new ArrayList<View>();
    private final List<View> filterRowFirstViews = new ArrayList<View>();
    /** 网格/列表页按行收集的卡片，用于建立显式方向键焦点链。 */
    private final List<List<View>> gridRows = new ArrayList<List<View>>();
    /** null 表示使用该类型的默认排序字段。 */
    private String sortField = null;
    private boolean sortAscending = false;
    /** onResume 会多次调用（从详情/播放/设置返回），只在首次初始化分类，避免被重置回首页。 */
    private static final String STATE_CATEGORY = "fntv.category";
    private boolean categoryInitialized = false;
    private String restoredCategory = null;

    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        restoredCategory = savedInstanceState == null ? null
                : savedInstanceState.getString(STATE_CATEGORY);
        setContentView(R.layout.activity_main_holo);
        installActionBarInset();
        store = App.from(this).config();
        contentList = (LinearLayout) findViewById(R.id.content_list);
        contentScroll = (ScrollView) findViewById(R.id.content_scroll);
        imageLoader = new ImageLoader(this);
        setupActionBar();
        if (restoredCategory != null) {
            selectTab(restoredCategory);
        }
    }

    protected void onResume() {
        super.onResume();
        bundle = store.load();
        if (bundle.needsDetection()) {
            Intent i = new Intent(this, BootstrapActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
            finish();
            return;
        }
        cfg = bundle.server;
        Capability cap = bundle.capability;
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setSubtitle(cfg.serverName.length() > 0 ? cfg.serverName : cfg.displayLabel());
        }
        if (!redirected && !cfg.hasCredentials()) {
            redirected = true;
            // 未登录时先选择服务器，再由服务器选择页进入账号登录。
            startActivity(new Intent(this, OfficialScanDeviceActivity.class));
            return;
        }
        api = App.from(this).useCases(cfg);
        if (!categoryInitialized) {
            categoryInitialized = true;
            // 进程内从详情页/播放页返回保留原分类；Activity 被重建时用保存的分类恢复
            selectCategory(restoredCategory != null ? restoredCategory : "home");
        } else if (DetailActivity.favoriteChanged || DetailActivity.watchedChanged) {
            boolean watchedChanged = DetailActivity.watchedChanged;
            DetailActivity.favoriteChanged = false;
            DetailActivity.watchedChanged = false;
            if (watchedChanged) {
                // 已看状态影响所有卡片的「已观看」图标，重建当前页并重拉服务端状态
                selectCategory(currentCategory);
            } else if ("favorite".equals(currentCategory)) {
                loadData("favorite");
            }
        } else if (OfficialSettingsActivity.settingsChanged) {
            OfficialSettingsActivity.settingsChanged = false;
            // 设置里切换「已观看」标记后返回，需要重建卡片才会重新读取开关
            selectCategory(currentCategory);
        }
    }

    protected void onPause() {
        super.onPause();
    }

    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_CATEGORY, currentCategory);
        ActionBar bar = getActionBar();
        if (bar != null && bar.getSelectedTab() != null) {
            outState.putString(STATE_CATEGORY, String.valueOf(bar.getSelectedTab().getTag()));
        }
    }

    /** 屏幕尺寸/密度变化后按新可用宽度重算自动列数（用户指定的固定列数不受影响）。 */
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (!loadState.isLoading() && !allItems.isEmpty() && currentCategory != null
                && !"home".equals(currentCategory)) {
            refreshContent();
        }
    }

    // ---------------- ActionBar Tabs ----------------

    private void setupActionBar() {
        ActionBar bar = getActionBar();
        if (bar == null) {
            return;
        }
        bar.setNavigationMode(ActionBar.NAVIGATION_MODE_TABS);
        bar.setDisplayShowTitleEnabled(true);
        bar.setDisplayHomeAsUpEnabled(false);
        String[] tags = {"home", "movie", "tv", "live", "favorite"};
        int[] labels = {R.string.tab_home, R.string.tab_movie, R.string.tab_tv,
                R.string.tab_live, R.string.tab_favorite};
        selectingTabProgrammatically = true;
        try {
            for (int i = 0; i < tags.length; i++) {
                final String tag = tags[i];
                ActionBar.Tab tab = bar.newTab().setText(labels[i]).setTag(tag);
                tab.setTabListener(new ActionBar.TabListener() {
                    @Override
                    public void onTabSelected(ActionBar.Tab tab, android.app.FragmentTransaction ft) {
                        if (!selectingTabProgrammatically) {
                            selectCategory(tag);
                        }
                    }

                    @Override
                    public void onTabUnselected(ActionBar.Tab tab, android.app.FragmentTransaction ft) {
                    }

                    @Override
                    public void onTabReselected(ActionBar.Tab tab, android.app.FragmentTransaction ft) {
                        if (!selectingTabProgrammatically) {
                            selectCategory(tag);
                        }
                    }
                });
                bar.addTab(tab, i == 0);
            }
        } finally {
            selectingTabProgrammatically = false;
        }
    }

    private void selectTab(String key) {
        ActionBar bar = getActionBar();
        if (bar == null || bar.getNavigationMode() != ActionBar.NAVIGATION_MODE_TABS) {
            return;
        }
        for (int i = 0; i < bar.getTabCount(); i++) {
            if (key.equals(bar.getTabAt(i).getTag())) {
                selectingTabProgrammatically = true;
                try {
                    bar.selectTab(bar.getTabAt(i));
                } finally {
                    selectingTabProgrammatically = false;
                }
                return;
            }
        }
    }

    void selectCategory(String key) {
        closeFilterDialogQuietly();
        if (!key.equals(currentCategory)) {
            // 切页重置筛选与排序；布局偏好按分类独立保留（readView 从 SharedPreferences 读取）
            filterSelection.clear();
            sortField = null;
            sortAscending = false;
        }
        currentCategory = key;
        contentList.removeAllViews();
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setTitle(titleOf(key));
        }
        selectTab(key);
        if ("favorite".equals(key)) {
            renderFavorite();
        } else {
            renderHomeOrList(key);
        }
    }

    private String titleOf(String key) {
        if (key.startsWith("lib:")) {
            String guid = key.substring(4);
            for (int i = 0; i < libraries.size(); i++) {
                if (libraries.get(i).guid.equals(guid)) {
                    return libraries.get(i).name;
                }
            }
            return getString(R.string.nav_library);
        }
        if ("home".equals(key)) return getString(R.string.nav_home);
        if ("favorite".equals(key)) return getString(R.string.nav_favorite);
        if ("movie".equals(key)) return getString(R.string.cat_movie);
        if ("tv".equals(key)) return getString(R.string.cat_tv);
        if ("live".equals(key)) return getString(R.string.cat_live);
        if ("other".equals(key)) return getString(R.string.cat_other);
        return getString(R.string.cat_all);
    }

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_refresh) {
            loadData(currentCategory);
            return true;
        }
        if (id == R.id.action_search) {
            startActivity(new Intent(this, OfficialSearchActivity.class));
            return true;
        }
        if (id == R.id.action_account) {
            startActivity(new Intent(this, OfficialAccountActivity.class));
            return true;
        }
        if (id == R.id.action_more) {
            startActivity(new Intent(this, OfficialMoreActivity.class));
            return true;
        }
        if (id == R.id.action_settings) {
            startActivity(new Intent(this, OfficialSettingsActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---------------- 视图规则 / 屏幕自适应 ----------------

    /** 按当前分类 key 与媒体库 category 判定页面类型，决定筛选/排序/布局配置。 */
    private ViewRules.Kind currentKind() {
        String cat = "";
        if (currentCategory.startsWith("lib:")) {
            String guid = currentCategory.substring(4);
            for (int i = 0; i < libraries.size(); i++) {
                if (libraries.get(i).guid.equals(guid)) {
                    cat = libraries.get(i).category;
                    break;
                }
            }
        }
        return ViewRules.kindOf(currentCategory, cat);
    }

    private String prefsKey() {
        return currentCategory == null ? "home" : currentCategory;
    }

    private SharedPreferences viewPrefs() {
        return getSharedPreferences(VIEW_PREFS, MODE_PRIVATE);
    }

    private int savedView() {
        int v = viewPrefs().getInt(prefsKey() + ".view", ViewRules.VIEW_VERTICAL);
        return (v < 0 || v > ViewRules.VIEW_LIST) ? ViewRules.VIEW_VERTICAL : v;
    }

    private int savedColumns() {
        return viewPrefs().getInt(prefsKey() + ".columns", ViewRules.COLUMNS_AUTO);
    }

    private void saveView(int view) {
        SharedPreferences.Editor e = viewPrefs().edit();
        e.putInt(prefsKey() + ".view", view);
        e.commit();
    }

    private void saveColumns(int columns) {
        SharedPreferences.Editor e = viewPrefs().edit();
        e.putInt(prefsKey() + ".columns", columns);
        e.commit();
    }

    /** 内容区可用宽度（dp）：画布密度固定为 2，测量值优先，首帧按 1920 设计宽度减去 160px 留白。 */
    private int contentWidthDp() {
        int w = contentList.getWidth();
        if (w <= 0) {
            w = UiScale.DESIGN_WIDTH - 160;
        }
        w -= contentList.getPaddingLeft() + contentList.getPaddingRight();
        return Math.max(0, Math.round(w / 2f));
    }

    private int currentYear() {
        return Calendar.getInstance().get(Calendar.YEAR);
    }

    private String effectiveSortField(ViewRules.Spec spec) {
        return sortField == null ? spec.defaultSort : sortField;
    }

    private boolean hasActiveFilter() {
        for (Map.Entry<String, String> e : filterSelection.entrySet()) {
            String v = e.getValue();
            if (v != null && v.length() > 0 && !ViewRules.ALL.equals(v)) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 筛选控件的遥控器支持 ----------------

    /**
     * 统一给筛选按钮/选项附加：清晰的聚焦背景与描边、聚焦文字色、OK 键确认、独立 id。
     * 用 OnKeyListener 消费 OK 键（ACTION_UP），避免框架再触发一次 click。
     */
    private int attachRemoteFocus(final View v, View.OnClickListener click) {
        int id = focusIdCounter++;
        v.setId(id);
        v.setFocusable(true);
        // 触摸（含触屏遥控器）后系统进入 touch mode，普通 focusable 的
        // View 会丢焦点；TV 上必须保持可聚焦，否则方向键无法继续操作筛选控件。
        v.setFocusableInTouchMode(true);
        v.setClickable(true);
        HoloWidgets.setBackground(v, R.attr.holoButtonBackground);
        v.setSelected(activeForTag(v));
        v.setOnClickListener(click);
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View view, boolean hasFocus) {
                if (view instanceof TextView) {
                    ((TextView) view).setTextColor(hasFocus
                            ? HoloWidgets.color(view.getContext(), R.attr.holoText)
                            : HoloWidgets.color(view.getContext(), R.attr.holoTextSecondary));
                }
            }
        });
        v.setOnKeyListener(new View.OnKeyListener() {
            public boolean onKey(View view, int keyCode, KeyEvent event) {
                if (event.getAction() != KeyEvent.ACTION_UP) {
                    return false;
                }
                if (TvKeys.isOk(keyCode)) {
                    view.performClick();
                    return true;
                }
                // 弹窗式筛选：任何控件上按 BACK 都直接退出筛选，不需要靠方向键切出
                if (TvKeys.isBack(keyCode) && filterDialog != null) {
                    dismissFilterDialog();
                    return true;
                }
                return false;
            }
        });
        // focusableInTouchMode 的 View 第一次触摸默认只获焦点、不触发 click，
        // 这里显式在 ACTION_UP 触发一次，保证触摸/遥控器确认都只执行一次动作。
        v.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View view, android.view.MotionEvent ev) {
                if (ev.getAction() == android.view.MotionEvent.ACTION_UP) {
                    view.requestFocus();
                    view.performClick();
                }
                return true;
            }
        });
        return id;
    }

    /**
     * 同一行内建立左右焦点链。弹窗内部用 loopEnds=true 自环；筛选栏用 false，
     * 首尾不设强制目标，系统才能把 LEFT 焦点切回左侧导航、RIGHT 切到海报网格。
     */
    private void linkHorizontal(List<View> views, boolean loopEnds) {
        for (int i = 0; i < views.size(); i++) {
            View v = views.get(i);
            if (i > 0) {
                v.setNextFocusLeftId(views.get(i - 1).getId());
            } else {
                v.setNextFocusLeftId(loopEnds ? v.getId() : View.NO_ID);
            }
            if (i + 1 < views.size()) {
                v.setNextFocusRightId(views.get(i + 1).getId());
            } else {
                v.setNextFocusRightId(loopEnds ? v.getId() : View.NO_ID);
            }
        }
    }

    /** 弹窗内部：各组第一个选项与底部按钮之间建立上下链，首尾自环（不跨窗口）。 */
    private void linkDialogFocus() {
        for (int i = 0; i < filterRowFirstViews.size(); i++) {
            View v = filterRowFirstViews.get(i);
            v.setNextFocusUpId(i == 0 ? v.getId() : filterRowFirstViews.get(i - 1).getId());
            v.setNextFocusDownId(i + 1 < filterRowFirstViews.size()
                    ? filterRowFirstViews.get(i + 1).getId() : v.getId());
        }
    }

    /** 按 tag 判断该选项当前是否为生效条件，供聚焦/失焦时恢复颜色。 */
    private boolean activeForTag(View v) {
        Object t = v.getTag();
        if (!(t instanceof String)) {
            return false;
        }
        String tag = (String) t;
        if (tag.startsWith("bar:")) {
            return false;
        }
        int c = tag.indexOf(':');
        if (c <= 0) {
            return false;
        }
        String gid = tag.substring(0, c);
        String value = tag.substring(c + 1);
        String cur = filterSelection.get(gid);
        return ViewRules.ALL.equals(value)
                ? (cur == null || ViewRules.ALL.equals(cur))
                : value.equals(cur);
    }

    /** 弹窗内改选条件后，原地刷新所有选项的 ✓ 与颜色，不重建弹窗。 */
    private void updateDialogSelections() {
        if (filterDialogRoot == null) {
            return;
        }
        updateSelectionView(filterDialogRoot);
    }

    private void updateSelectionView(View v) {
        if (v instanceof TextView && v.getTag() instanceof String
                && !((String) v.getTag()).startsWith("bar:")) {
            String tag = (String) v.getTag();
            int c = tag.indexOf(':');
            if (c > 0) {
                String value = tag.substring(c + 1);
                boolean active = activeForTag(v);
                ((TextView) v).setText(active ? "✓ " + value : value);
                if (!v.hasFocus()) {
                    ((TextView) v).setTextColor(HoloWidgets.color(v.getContext(),
                            R.attr.holoTextSecondary));
                }
                v.setSelected(active);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                updateSelectionView(g.getChildAt(i));
            }
        }
    }

    /** 不重新请求网络、只按当前筛选/排序/布局偏好重绘内容区。 */
    private void refreshContent() {
        // 内容区会整体重建，先记下当前焦点控件的 tag，重建后把焦点还回去
        View focused = getCurrentFocus();
        final Object anchor = focused == null ? null : focused.getTag();
        if ("favorite".equals(currentCategory)) {
            renderFavorite();
        } else {
            renderContent(currentCategory, allItems, new ArrayList<MediaItem>());
        }
        contentList.post(new Runnable() {
            public void run() {
                // 筛选弹窗打开时，焦点属于弹窗而不是内容区，优先还原到弹窗内原选项
                if (filterDialog != null && filterDialogRoot != null && anchor != null) {
                    View inDialog = filterDialogRoot.findViewWithTag(anchor);
                    if (inDialog != null && inDialog.isFocusable()) {
                        inDialog.requestFocus();
                        return;
                    }
                }
                View target = anchor == null ? null : contentList.findViewWithTag(anchor);
                if (target == null && !filterBarViews.isEmpty()) {
                    target = filterBarViews.get(0);
                }
                if (target != null && target.isFocusable()) {
                    target.requestFocus();
                }
            }
        });
    }

    // ---------------- 内容渲染 ----------------

    /** 首页或分类列表：先加载数据，再渲染媒体库/继续观看/海报网格。 */
    private void renderHomeOrList(final String key) {
        loadData(key);
    }

    private void loadData(final String key) {
        if (!loadState.begin(key)) {
            return;
        }
        final int loadToken = loadState.generation();
        showLoading("正在连接 " + cfg.baseUrl + " …");
        new Thread(new Runnable() {
            public void run() {
                try {
                    ConfigCodec.ServerInfo info = api.verify(cfg);
                    // 多媒体库后条目会变多，一次拉全，避免新增库的内容被截断
                    final List<MediaItem> items = api.listMedia(cfg, true, 200);
                    final List<Library> libs = new ArrayList<Library>();
                    try {
                        libs.addAll(api.listLibraries(cfg));
                    } catch (Throwable t) {
                        // 老固件可能没有 mdb/list，退回「全部」视图，不影响主流程
                        L.w("MainActivity", "媒体库列表加载失败，退回单库视图：" + t.getMessage());
                    }
                    // 直播频道：网页端用 tags.type=["LiveChannel"] 查询，必须与影视条目合并，
                    // 否则「电视直播」分类和「自定义直播源」库会是空的。
                    final List<MediaItem> lives = new ArrayList<MediaItem>();
                    try {
                        // 直播频道必须拉全（Nas 实测 125 个），截断会表现为分组/频道显示不全
                        lives.addAll(api.listLiveChannels(cfg, Integer.MAX_VALUE));
                    } catch (Throwable t) {
                        L.w("MainActivity", "直播频道加载失败：" + t.getMessage());
                    }
                    items.addAll(lives);
                    // 服务端真实计数（total=352 / live=334 / 各库 guid），比本地已加载条数准确
                    final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
                    try {
                        counts.putAll(api.libraryCounts(cfg));
                    } catch (Throwable t) {
                        L.w("MainActivity", "库计数加载失败：" + t.getMessage());
                    }
                    final List<MediaItem> cont = new ArrayList<MediaItem>();
                    if ("home".equals(key)) {
                        try {
                            cont.addAll(api.listContinue(cfg));
                        } catch (Throwable ignored) {
                            L.w("MainActivity", "继续观看加载失败，跳过该行");
                        }
                    }
                    bundle.server = cfg;
                    store.save(bundle);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (!loadState.isCurrent(loadToken, key, currentCategory)) {
                                reconcileLoad(loadToken);
                                return;
                            }
                            allItems = items;
                            serverCounts = counts;
                            loadState.finish(loadToken);
                            libraries = libs;
                            if ("favorite".equals(key)) {
                                renderFavorite();
                            } else {
                                renderContent(key, items, cont);
                            }
                            startPendingLoad();
                        }
                    });

                    // 首屏已渲染；筛选维度与条目元数据异步补齐，不阻塞画面。
                    // tag/list 按范围返回不同的可用维度，这正是各库下拉项不同的来源。
                    String libCat = "";
                    if (key.startsWith("lib:")) {
                        String guid = key.substring(4);
                        for (int i = 0; i < libs.size(); i++) {
                            if (libs.get(i).guid.equals(guid)) {
                                libCat = libs.get(i).category;
                                break;
                            }
                        }
                    }
                    final ViewRules.Kind metaKind = ViewRules.kindOf(key, libCat);
                    final String metaScope = ViewRules.tagScope(metaKind, key,
                            "favorite".equals(key));
                    new Thread(new Runnable() {
                        public void run() {
                            final FilterEngine.TagSet tags = new FilterEngine.TagSet();
                            try {
                                tags.putAll(api.filterTags(cfg, metaScope));
                            } catch (Throwable t) {
                                L.w("MainActivity", "筛选维度加载失败：" + t.getMessage());
                            }
                            try {
                                api.enrichFilterMeta(cfg, items);
                            } catch (Throwable t) {
                                L.w("MainActivity", "筛选元数据补齐失败：" + t.getMessage());
                            }
                            runOnUiThread(new Runnable() {
                                public void run() {
                                    if (!loadState.isCurrent(loadToken, key, currentCategory)) {
                                        return;
                                    }
                                    filterTags = tags;
                                    // 弹窗打开时只更新数据、不重建弹窗，避免打断用户正在做的
                                    // 方向键/确认操作；下次打开自然会带上新的筛选维度。
                                    if (filterDialog == null
                                            && !"home".equals(currentCategory)
                                            && savedView() != ViewRules.VIEW_VERTICAL) {
                                        // 横幅/列表视图才需要横版剧照，到位后重绘一次；
                                        // 竖幅默认视图不刷新，避免无谓的界面跳动
                                        refreshContent();
                                    }
                                }
                            });
                        }
                    }, "fntv-filter-meta").start();
                } catch (final FnException ex) {
                    L.e("MainActivity", "加载片库失败：" + ex.getMessage());
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (!loadState.isCurrent(loadToken, key, currentCategory)) {
                                reconcileLoad(loadToken);
                                return;
                            }
                            loadState.finish(loadToken);
                            showError("加载失败：" + ex.reason.title());
                            Ui.error(MainActivity.this, ex, new Ui.Action() {
                                public void run() {
                                    renderHomeOrList(key);
                                }
                            });
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (!loadState.isCurrent(loadToken, key, currentCategory)) {
                                reconcileLoad(loadToken);
                                return;
                            }
                            loadState.finish(loadToken);
                            showError("加载异常");
                            Ui.error(MainActivity.this,
                                    new FnException(FailureReason.UNKNOWN, t.toString()), null);
                        }
                    });
                }
            }
        }, "fntv-library").start();
    }

    /** Discard a late result and immediately service the most recently selected category. */
    private void reconcileLoad(int loadToken) {
        if (loadState.finish(loadToken)) {
            startPendingLoad();
        }
    }

    private void startPendingLoad() {
        String pending = loadState.takePending();
        if (pending != null) {
            loadData(pending);
        }
    }

    private int countType(List<MediaItem> items, String type) {
        int n = 0;
        for (int i = 0; i < items.size(); i++) {
            if (type.equalsIgnoreCase(items.get(i).mediaType)) {
                n++;
            }
        }
        return n;
    }

    /** 优先用服务端 mediadb/sum 的真实计数，拿不到才退回本地已加载条数。 */
    private int countOf(Map<String, Integer> counts, String key, int fallback) {
        Integer v = counts.get(key);
        return v != null ? v.intValue() : fallback;
    }

    private void renderContent(String key, List<MediaItem> items, List<MediaItem> cont) {
        gridRows.clear();
        contentList.removeAllViews();
        filterBarViews.clear();
        List<MediaItem> shown = filterByCategory(key, items);
        if ("home".equals(key)) {
            addSection(getString(R.string.section_library), false, null);
            addLibraryRow();
            if (!cont.isEmpty()) {
                addSection(getString(R.string.section_continue), false, null);
                addContinueRow(cont);
            }
            // 网页端首页按媒体库分节：每个库一行海报，标题即库名，不再写死「Media」
            if (libraries.isEmpty()) {
                addSection(getString(R.string.section_all), true, null);
                addPosterRow(shown);
            } else {
                for (int i = 0; i < libraries.size(); i++) {
                    final Library lib = libraries.get(i);
                    addSection(lib.name, true, new View.OnClickListener() {
                        public void onClick(View v) {
                            selectCategory("lib:" + lib.guid);
                        }
                    });
                    addPosterRow(filterByLibrary(items, lib.guid));
                }
            }
        } else {
            ViewRules.Spec spec = ViewRules.specOf(currentKind());
            addSection(titleOf(key), false, null);
            // 筛选与排序都在本地真实执行，不重新请求网络
            shown = FilterEngine.apply(shown, filterSelection, currentYear());
            FilterEngine.sort(shown, effectiveSortField(spec), sortAscending);
            int realCount = shown.size();
            // 未筛选时用 mediadb/sum 的服务端真实总数；一旦筛选，网页端「共 N 项」变为结果数
            if (!hasActiveFilter()) {
                if ("all".equals(key)) realCount = countOf(serverCounts, "total", realCount);
                else if ("movie".equals(key)) realCount = countOf(serverCounts, "movie", realCount);
                else if ("tv".equals(key)) realCount = countOf(serverCounts, "tv", realCount);
                else if ("live".equals(key)) realCount = countOf(serverCounts, "live", realCount);
                else if ("other".equals(key)) realCount = countOf(serverCounts, "video", realCount);
                else if (key.startsWith("lib:")) {
                    realCount = countOf(serverCounts, key.substring(4), realCount);
                }
            }
            addFilterBar(realCount, spec);
            addPosterGrid(shown);
        }
        focusFirstContentItem();
    }

    /** Section headers are labels, not focus targets; initial focus goes to the first real control/card. */
    private void focusFirstContentItem() {
        contentList.post(new Runnable() {
            public void run() {
                if (filterDialog == null) {
                    requestFirstFocusable(contentList);
                }
            }
        });
    }

    private boolean requestFirstFocusable(View view) {
        if (view.getVisibility() != View.VISIBLE || !view.isEnabled()) {
            return false;
        }
        if (view.isFocusable()) {
            view.requestFocus();
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (requestFirstFocusable(group.getChildAt(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<MediaItem> filterByCategory(String key, List<MediaItem> items) {
        if (key.startsWith("lib:")) {
            return filterByLibrary(items, key.substring(4));
        }
        if ("movie".equals(key)) {
            return filterType(items, "Movie");
        }
        if ("tv".equals(key)) {
            return filterType(items, "TV");
        }
        if ("live".equals(key)) {
            return filterType(items, "LiveChannel");
        }
        if ("other".equals(key)) {
            return filterType(items, "Video");
        }
        return new ArrayList<MediaItem>(items);
    }

    /** 按 ancestor_guid 归属过滤，新增媒体库的内容会自动出现在对应导航项里。 */
    private List<MediaItem> filterByLibrary(List<MediaItem> items, String libraryGuid) {
        List<MediaItem> out = new ArrayList<MediaItem>();
        for (int i = 0; i < items.size(); i++) {
            if (libraryGuid.equalsIgnoreCase(items.get(i).libraryGuid)) {
                out.add(items.get(i));
            }
        }
        return out;
    }

    private List<MediaItem> filterType(List<MediaItem> items, String type) {
        List<MediaItem> out = new ArrayList<MediaItem>();
        for (int i = 0; i < items.size(); i++) {
            if (type.equalsIgnoreCase(items.get(i).mediaType)) {
                out.add(items.get(i));
            }
        }
        return out;
    }

    private void addSection(String title, boolean more, View.OnClickListener moreClick) {
        LinearLayout s = (LinearLayout) LayoutInflater.from(this).inflate(R.layout.row_section, contentList, false);
        ((TextView) s.findViewById(R.id.section_title)).setText(title);
        TextView moreView = (TextView) s.findViewById(R.id.section_more);
        if (more) {
            moreView.setVisibility(View.VISIBLE);
            if (moreClick != null) {
                moreView.setOnClickListener(moreClick);
            }
        }
        contentList.addView(s);
    }

    /**
     * 筛选栏按页面类型生成：影视页 3 个按钮；直播/其他视频页排序没有字段下拉；
     * 收藏页没有布局按钮；所有页面右侧都有「共 N 项」。
     */
    private void addFilterBar(int count, final ViewRules.Spec spec) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        // 底部留白统一由与网格相同的 bottomMargin 控制，避免控制按钮贴住第一行卡片
        bar.setPadding(0, UiScale.fromDp(4), 0, 0);

        if (spec.showFilter) {
            filterBarViews.add(addFilterButton(bar, getString(R.string.filter_label) + " ▾",
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            showFilterDialog(spec);
                        }
                    }));
        }
        if (spec.showSort) {
            String label = effectiveSortField(spec) + (sortAscending ? " ↑" : " ↓")
                    + (spec.sortFieldDropdown ? " ▾" : "");
            filterBarViews.add(addFilterButton(bar, label, new View.OnClickListener() {
                public void onClick(View v) {
                    showSortDialog(spec);
                }
            }));
        }
        if (spec.showLayout) {
            filterBarViews.add(addFilterButton(bar, getString(R.string.layout_label) + " ▾",
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            showLayoutDialog(spec);
                        }
                    }));
        }
        // 筛选栏首尾不强制自环，LEFT/RIGHT 交给系统默认（弹窗由 BACK 退出）
        linkHorizontal(filterBarViews, false);

        TextView countView = new TextView(this);
        countView.setText(getString(R.string.total_items, count));
        countView.setTextSize(TypedValue.COMPLEX_UNIT_PX, UiScale.fromSp(14));
        countView.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        countView.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        countView.setLayoutParams(cp);
        countView.setPadding(UiScale.fromDp(16), 0, 0, 0);
        bar.addView(countView);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        barLp.bottomMargin = UiScale.fromDp(ViewRules.GRID_GAP_DP);
        contentList.addView(bar, barLp);
    }

    private View addFilterButton(LinearLayout parent, String text, View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTag("bar:" + text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, UiScale.fromSp(14));
        b.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        b.setPadding(UiScale.fromDp(20), UiScale.fromDp(10),
                UiScale.fromDp(20), UiScale.fromDp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiScale.fromDp(12);
        b.setLayoutParams(lp);
        attachRemoteFocus(b, click);
        parent.addView(b);
        return b;
    }

    /**
     * 筛选改为独立弹窗：分组来自 tag/list 的可用维度，选项点击后真实过滤。
     * 方向键只在弹窗内循环（行内左右、跨组上下自环），退出统一用 BACK 或「关闭」。
     */
    private void showFilterDialog(final ViewRules.Spec spec) {
        if (filterDialog != null) {
            return;
        }
        List<MediaItem> unfiltered = filterByCategory(currentCategory, allItems);
        filterRowFirstViews.clear();

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        HoloWidgets.setBackground(panel, R.attr.holoPanelBackground);
        panel.setPadding(UiScale.fromDp(20), UiScale.fromDp(16),
                UiScale.fromDp(20), UiScale.fromDp(12));

        List<FilterEngine.Group> groups =
                FilterEngine.groups(spec.kind, filterTags, unfiltered, currentYear());
        if (groups.isEmpty()) {
            TextView hint = new TextView(this);
            hint.setText("正在读取可用筛选条件…");
            hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, UiScale.fromSp(14));
            hint.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
            panel.addView(hint);
        }
        for (int i = 0; i < groups.size(); i++) {
            final FilterEngine.Group g = groups.get(i);
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setPadding(0, UiScale.fromDp(6), 0, UiScale.fromDp(6));

            TextView label = new TextView(this);
            label.setText(g.label);
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX, UiScale.fromSp(14));
            label.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
            label.setWidth(UiScale.fromDp(130));
            line.addView(label);

            HorizontalScrollView hsv = new HorizontalScrollView(this);
            hsv.setFocusable(false); // 焦点必须落在选项按钮上，而不是滚动容器
            LinearLayout opts = new LinearLayout(this);
            opts.setOrientation(LinearLayout.HORIZONTAL);
            List<String> values = new ArrayList<String>();
            values.add(ViewRules.ALL);
            values.addAll(g.values);
            List<View> rowViews = new ArrayList<View>();
            for (int k = 0; k < values.size(); k++) {
                final String value = values.get(k);
                String cur = filterSelection.get(g.id);
                boolean active = ViewRules.ALL.equals(value)
                        ? (cur == null || ViewRules.ALL.equals(cur))
                        : value.equals(cur);
                TextView b = new TextView(this);
                b.setText(active ? "✓ " + value : value);
                b.setTag(g.id + ":" + value);
                b.setTextSize(TypedValue.COMPLEX_UNIT_PX, UiScale.fromSp(14));
                b.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
                b.setSelected(active);
                b.setPadding(UiScale.fromDp(16), UiScale.fromDp(8),
                        UiScale.fromDp(16), UiScale.fromDp(8));
                attachRemoteFocus(b, new View.OnClickListener() {
                    public void onClick(View v) {
                        filterSelection.put(g.id, value);
                        updateDialogSelections(); // 原地更新 ✓，不重建弹窗
                        refreshContent();         // 背后列表同步刷新，焦点仍留在弹窗内
                    }
                });
                opts.addView(b);
                rowViews.add(b);
            }
            linkHorizontal(rowViews, true);
            if (!rowViews.isEmpty()) {
                filterRowFirstViews.add(rowViews.get(0));
            }
            hsv.addView(opts);
            line.addView(hsv, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            panel.addView(line);
        }

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(0, UiScale.fromDp(10), 0, UiScale.fromDp(2));
        List<View> footerViews = new ArrayList<View>();
        footerViews.add(addFilterButton(footer, "清空筛选", new View.OnClickListener() {
            public void onClick(View v) {
                filterSelection.clear();
                updateDialogSelections();
                refreshContent();
            }
        }));
        footerViews.add(addFilterButton(footer, "关闭", new View.OnClickListener() {
            public void onClick(View v) {
                dismissFilterDialog();
            }
        }));
        linkHorizontal(footerViews, true);
        filterRowFirstViews.add(footerViews.get(0));
        panel.addView(footer);
        linkDialogFocus();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        filterDialogRoot = scroll;
        AlertDialog.Builder builder = new AlertDialog.Builder(UiScale.dialogContext(this));
        builder.setTitle("筛选 · " + titleOf(currentCategory));
        builder.setView(scroll);
        filterDialog = builder.create();
        filterDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface d) {
                // 系统 BACK 直接 dismiss 时走这里；手动关闭已提前置空，避免重复重绘
                if (filterDialog != null) {
                    filterDialog = null;
                    filterDialogRoot = null;
                    refreshContent();
                }
            }
        });
        filterDialog.show();
        UiScale.wrapDialog(filterDialog);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                UiScale.fromDp(contentWidthDp()) - UiScale.fromDp(16),
                UiScale.DESIGN_HEIGHT * 3 / 4, Gravity.CENTER));
        if (!filterRowFirstViews.isEmpty()) {
            filterRowFirstViews.get(0).requestFocus();
        }
    }

    private void dismissFilterDialog() {
        if (filterDialog == null) {
            return;
        }
        AlertDialog d = filterDialog;
        // 先置空，避免系统 BACK 触发的 onDismiss 与手动关闭路径各重绘一次
        filterDialog = null;
        filterDialogRoot = null;
        d.setOnDismissListener(null);
        d.dismiss();
        refreshContent();
    }

    /** 切页/搜索时静默关闭弹窗，不触发 onDismiss 的重绘（避免与切页渲染打架）。 */
    private void closeFilterDialogQuietly() {
        if (filterDialog == null) {
            return;
        }
        filterDialog.setOnDismissListener(null);
        filterDialog.dismiss();
        filterDialog = null;
        filterDialogRoot = null;
    }

    /** 筛选元数据异步到位后，若弹窗仍打开就原地重建一次，让新出现的维度可见。 */
    private void reopenFilterDialog() {
        if (filterDialog == null) {
            return;
        }
        filterDialog.setOnDismissListener(null);
        filterDialog.dismiss();
        filterDialog = null;
        filterDialogRoot = null;
        showFilterDialog(ViewRules.specOf(currentKind()));
    }

    /** 排序下拉：字段按类型给定；只有一个字段的页面点击直接切换升降序。 */
    private void showSortDialog(final ViewRules.Spec spec) {
        if (!spec.sortFieldDropdown) {
            sortAscending = !sortAscending;
            refreshContent();
            Ui.toast(MainActivity.this, "排序：" + effectiveSortField(spec)
                    + (sortAscending ? " 升序" : " 降序"));
            return;
        }
        final String[] fields = spec.sortFields;
        String[] items = new String[fields.length + 1];
        for (int i = 0; i < fields.length; i++) {
            items[i] = fields[i] + (fields[i].equals(effectiveSortField(spec)) ? " ✓" : "");
        }
        items[fields.length] = sortAscending ? "切换为降序 ↓" : "切换为升序 ↑";
        AlertDialog dialog = new AlertDialog.Builder(UiScale.dialogContext(this))
                .setTitle("排序")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == fields.length) {
                            sortAscending = !sortAscending;
                        } else {
                            sortField = fields[which];
                        }
                        refreshContent();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
        UiScale.wrapDialog(dialog);
    }

    /** 布局下拉：视图模式按类型给定（直播多「列表」），列数可自动或用户指定，均持久化。 */
    private void showLayoutDialog(final ViewRules.Spec spec) {
        final List<String> labels = new ArrayList<String>();
        final List<Integer> kinds = new ArrayList<Integer>(); // 1=视图 2=列数
        final List<Integer> values = new ArrayList<Integer>();
        int curView = savedView();
        int curCols = savedColumns();
        for (int i = 0; i < spec.layoutViews.length; i++) {
            int v = spec.layoutViews[i];
            String prefix = "";
            if (spec.viewModeSwitch) {
                prefix = v == ViewRules.VIEW_LIST ? "[列表] " : "[海报墙] ";
            }
            labels.add(prefix + ViewRules.viewLabel(v) + (v == curView ? " ✓" : ""));
            kinds.add(Integer.valueOf(1));
            values.add(Integer.valueOf(v));
        }
        List<Integer> choices = ViewRules.columnChoices();
        for (int i = 0; i < choices.size(); i++) {
            int c = choices.get(i).intValue();
            String text = c == ViewRules.COLUMNS_AUTO
                    ? "列数：自动（按屏幕 "
                            + ViewRules.columnsFor(contentWidthDp(), curView, 0) + " 列）"
                    : "列数：" + c + " 列";
            labels.add(text + (c == curCols ? " ✓" : ""));
            kinds.add(Integer.valueOf(2));
            values.add(Integer.valueOf(c));
        }
        AlertDialog dialog = new AlertDialog.Builder(UiScale.dialogContext(this))
                .setTitle("布局")
                .setItems(labels.toArray(new String[labels.size()]),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                int v = values.get(which).intValue();
                                if (kinds.get(which).intValue() == 1) {
                                    saveView(v);
                                } else {
                                    saveColumns(v);
                                }
                                refreshContent();
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
        UiScale.wrapDialog(dialog);
    }

    // ---------------- 媒体库行（拼接海报） ----------------

    private void addLibraryRow() {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setFocusable(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        if (libraries.isEmpty()) {
            // mdb/list 失败时也不伪造一个「媒体库」卡，给可点的重试提示即可
            TextView hint = new TextView(this);
            hint.setText("媒体库列表加载失败，点击重试");
            hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, UiScale.fromSp(16));
            hint.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
            hint.setPadding(UiScale.fromDp(16), UiScale.fromDp(48),
                    UiScale.fromDp(16), UiScale.fromDp(48));
            hint.setFocusableInTouchMode(true);
            attachRemoteFocus(hint, new View.OnClickListener() {
                public void onClick(View v) {
                    loadData(currentCategory);
                }
            });
            row.addView(hint);
        } else {
            // 网页端：每个媒体库一张四宫格拼图卡，新增库即时出现在这里
            int gap = UiScale.fromDp(ViewRules.GRID_GAP_DP);
            for (int i = 0; i < libraries.size(); i++) {
                Library lib = libraries.get(i);
                View card = buildLibraryCard(lib, "lib:" + lib.guid);
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
                lp.rightMargin = i + 1 < libraries.size() ? gap : 0;
                row.addView(card, lp);
            }
        }
        hsv.addView(row);
        contentList.addView(hsv);
    }

    private View buildLibraryCard(final Library lib, final String key) {
        View card = LayoutInflater.from(this).inflate(R.layout.card_library, contentList, false);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                selectCategory(key);
            }
        });
        ImageView[] imgs = {
                (ImageView) card.findViewById(R.id.lib_img1),
                (ImageView) card.findViewById(R.id.lib_img2),
                (ImageView) card.findViewById(R.id.lib_img3),
                (ImageView) card.findViewById(R.id.lib_img4)
        };
        // 优先用 mdb/list 返回的库海报；不足时从该库条目里补齐
        List<String> paths = new ArrayList<String>(lib.posters);
        List<MediaItem> inLib = filterByLibrary(allItems, lib.guid);
        for (int i = 0; i < inLib.size() && paths.size() < imgs.length; i++) {
            String p = inLib.get(i).posterPath;
            if (p != null && p.length() > 0 && !paths.contains(p)) {
                paths.add(p);
            }
        }
        for (int i = 0; i < imgs.length && i < paths.size(); i++) {
            imageLoader.load(api.imageUrl(cfg, paths.get(i), 300), imgs[i], api.authorizationHeader(cfg));
        }
        ((TextView) card.findViewById(R.id.lib_name)).setText(lib.name);
        return card;
    }

    // ---------------- 继续观看行 ----------------

    private void addContinueRow(List<MediaItem> cont) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setFocusable(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int gap = UiScale.fromDp(ViewRules.GRID_GAP_DP);
        // 进度轨道宽度 = 卡片宽度 - 左右内边距
        int maxPx = Math.max(1, getResources().getDimensionPixelSize(R.dimen.continue_w) - 24);
        for (int i = 0; i < cont.size(); i++) {
            final MediaItem item = cont.get(i);
            View card = LayoutInflater.from(this).inflate(R.layout.card_continue, contentList, false);
            card.setFocusableInTouchMode(true);
            ImageView img = (ImageView) card.findViewById(R.id.continue_image);
            imageLoader.load(api.imageUrl(cfg, item.posterPath, 640), img, api.authorizationHeader(cfg));
            String sub = "";
            if (item.seasonCount > 0 || item.episodeCount > 0) {
                sub = getString(R.string.season_label, item.seasonCount) + " · "
                        + getString(R.string.episode_label, item.episodeCount);
            }
            ((TextView) card.findViewById(R.id.continue_title)).setText(item.title);
            ((TextView) card.findViewById(R.id.continue_subtitle)).setText(sub);
            View progress = card.findViewById(R.id.continue_progress);
            // 父容器是 FrameLayout，不支持 weight；用固定像素宽度表达百分比
            int fillPx = maxPx * item.progressPercent / 100;
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                    fillPx, FrameLayout.LayoutParams.MATCH_PARENT);
            progress.setLayoutParams(p);
            card.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    // 继续观看是「接着上次看」的入口：直接起播并续到 play/list 的 ts，
                    // 不再先进详情页。播放器按 item.resumeSeconds 定位。
                    openPlayer(item);
                }
            });
            card.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    showContinueActions(item);
                    return true;
                }
            });
            card.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (TvKeys.isMenu(keyCode) && event.getAction() == KeyEvent.ACTION_DOWN) {
                        showContinueActions(item);
                        return true;
                    }
                    return false;
                }
            });
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
            lp.rightMargin = i + 1 < cont.size() ? gap : 0;
            row.addView(card, lp);
        }
        hsv.addView(row);
        contentList.addView(hsv);
    }

    /** Remote menu-key equivalent of the former continue-watching long-press menu. */
    private void showContinueActions(final MediaItem item) {
        final AlertDialog dialog = new AlertDialog.Builder(UiScale.dialogContext(this))
                .setView(LayoutInflater.from(UiScale.dialogContext(this))
                        .inflate(R.layout.dialog_continue_actions, null, false))
                .create();
        dialog.show();
        UiScale.wrapDialog(dialog);
        ((TextView) dialog.findViewById(R.id.continue_title)).setText(item.displayTitle());
        ((TextView) dialog.findViewById(R.id.continue_favorite)).setText(
                item.favorite ? R.string.unfavorite : R.string.favorite);
        dialog.findViewById(R.id.continue_remove).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                final String actionCategory = currentCategory;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            api.reportProgress(cfg, item, 0, false);
                        } catch (Throwable t) {
                            L.w("Home", "移除继续观看失败：" + t.getMessage());
                        }
                        reconcileContinueAction(actionCategory, false, false);
                    }
                }, "fntv-remove-continue").start();
            }
        });
        dialog.findViewById(R.id.continue_details).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                openItem(item);
            }
        });
        dialog.findViewById(R.id.continue_play).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                MediaItem copy = MediaItem.fromJson(item.toJson());
                copy.resumeSeconds = 0;
                copy.playbackPositionSec = 0;
                openPlayer(copy);
            }
        });
        dialog.findViewById(R.id.continue_watched).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                final String actionCategory = currentCategory;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            api.setWatched(cfg, item.guid, true);
                        } catch (Throwable t) {
                            L.w("Home", "标记已看失败：" + t.getMessage());
                        }
                        reconcileContinueAction(actionCategory, true, false);
                    }
                }, "fntv-mark-watched").start();
            }
        });
        dialog.findViewById(R.id.continue_favorite).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                final boolean target = !item.favorite;
                final String actionCategory = currentCategory;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        boolean succeeded = false;
                        String error = null;
                        try {
                            api.setFavorite(cfg, item.guid, target);
                            succeeded = true;
                        } catch (Throwable t) {
                            error = t.getMessage();
                            L.w("Home", "更新收藏失败：" + error);
                        }
                        final boolean success = succeeded;
                        final String errorMessage = error;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (isFinishing()) {
                                    return;
                                }
                                if (!success) {
                                    Ui.toast(MainActivity.this, "收藏失败：" + errorMessage);
                                    return;
                                }
                                item.favorite = target;
                                Ui.toast(MainActivity.this, target ? "收藏成功" : "已取消收藏");
                                reconcileContinueAction(actionCategory, false, true);
                            }
                        });
                    }
                }, "fntv-favorite").start();
            }
        });
        dialog.findViewById(R.id.continue_cancel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        dialog.findViewById(R.id.continue_remove).requestFocus();
    }

    /** Reconcile a completed action only with the navigation state that launched it. */
    private void reconcileContinueAction(final String category, final boolean watched,
                                         final boolean favorite) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || !category.equals(currentCategory)) {
                    return;
                }
                if (watched) {
                    DetailActivity.watchedChanged = true;
                }
                if (favorite) {
                    DetailActivity.favoriteChanged = true;
                }
                selectCategory(category);
            }
        });
    }

    // ---------------- 海报行 / 网格 ----------------

    private void addPosterRow(List<MediaItem> items) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setFocusable(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        // 与横版行共用同一套间距常量（GRID_GAP_DP），竖版海报不再紧贴
        int gap = UiScale.fromDp(ViewRules.GRID_GAP_DP);
        for (int i = 0; i < items.size(); i++) {
            View card = buildPosterCard(items.get(i));
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
            lp.rightMargin = i + 1 < items.size() ? gap : 0;
            row.addView(card, lp);
        }
        if (items.isEmpty()) {
            row.addView(buildEmptyView());
        }
        hsv.addView(row);
        contentList.addView(hsv);
    }

    private void addPosterGrid(List<MediaItem> items) {
        // 列数按屏幕可用宽度（或用户指定）确定，再把宽度均分给每列，让整行铺满
        int view = savedView();
        int columns = ViewRules.columnsFor(contentWidthDp(), view, savedColumns());
        // 列间与行间用同一个留白值，避免卡片上下贴在一起
        int gap = UiScale.fromDp(ViewRules.GRID_GAP_DP);
        int available = contentList.getWidth()
                - contentList.getPaddingLeft() - contentList.getPaddingRight();
        if (available <= 0) {
            available = UiScale.DESIGN_WIDTH - 160
                    - contentList.getPaddingLeft() - contentList.getPaddingRight();
        }
        int cardW = ViewRules.cardWidthPx(available, columns, gap);
        gridRows.clear();

        if (view == ViewRules.VIEW_LIST) {
            for (int i = 0; i < items.size(); i++) {
                View rowView = buildListRow(items.get(i));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = gap;
                rowView.setLayoutParams(lp);
                contentList.addView(rowView);
                List<View> one = new ArrayList<View>();
                one.add(rowView);
                gridRows.add(one);
            }
        } else {
            for (int i = 0; i < items.size(); i += columns) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                List<View> rowCards = new ArrayList<View>();
                for (int j = 0; j < columns && i + j < items.size(); j++) {
                    View c = view == ViewRules.VIEW_HORIZONTAL
                            ? buildHorizontalCard(items.get(i + j), cardW)
                            : buildPosterCard(items.get(i + j), cardW);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            cardW, LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = (j + 1 < columns && i + j + 1 < items.size()) ? gap : 0;
                    c.setLayoutParams(lp);
                    row.addView(c);
                    rowCards.add(c);
                }
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = gap; // 行间距：此前完全没有，卡片上下紧贴
                contentList.addView(row, rowLp);
                if (!rowCards.isEmpty()) {
                    gridRows.add(rowCards);
                }
            }
        }
        if (items.isEmpty()) {
            contentList.addView(buildEmptyView());
        } else {
            bindGridFocus();
        }
    }

    /**
     * 网格方向键焦点链（对齐官方实测）：
     * 行内左右相邻，行尾按右换到下一行首、行首按左回到上一行尾；
     * 上下行按同列移动，首行向上进筛选栏，末行向下保持在本网格内。
     * 这样可避免系统默认搜索在长列表里把焦点甩到别的行、甚至滚出视口。
     */
    private void bindGridFocus() {
        for (int r = 0; r < gridRows.size(); r++) {
            List<View> row = gridRows.get(r);
            for (int i = 0; i < row.size(); i++) {
                final View card = row.get(i);
                card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                    public void onFocusChange(View v, boolean hasFocus) {
                        if (hasFocus) {
                            centerGridFocus(v);
                        }
                    }
                });
            }
        }
        HoloFocus.linkGrid(gridRows,
                filterBarViews.isEmpty() ? null : filterBarViews.get(0),
                null,
                true);
        if (!filterBarViews.isEmpty() && !gridRows.isEmpty()) {
            int firstId = gridRows.get(0).get(0).getId();
            for (int i = 0; i < filterBarViews.size(); i++) {
                filterBarViews.get(i).setNextFocusDownId(firstId);
            }
        }
    }

    /** 焦点卡纵向落点：只在卡片贴近视口边缘时重定位到 45% 处，避免下行后焦点一直卡在屏幕最底部。 */
    private void centerGridFocus(final View focused) {
        contentScroll.post(new Runnable() {
            public void run() {
                int viewport = contentScroll.getHeight();
                if (viewport <= 0 || contentList.getHeight() <= 0) {
                    return;
                }
                int centerY = focused.getHeight() / 2;
                View current = focused;
                while (current != contentList && current.getParent() instanceof View) {
                    centerY += current.getTop();
                    current = (View) current.getParent();
                }
                if (current != contentList) {
                    return;
                }
                int scrollY = contentScroll.getScrollY();
                int top = centerY - focused.getHeight() / 2;
                int bottom = top + focused.getHeight();
                if (top >= scrollY + viewport / 20 && bottom <= scrollY + viewport * 17 / 20) {
                    return;
                }
                int target = centerY - Math.round(viewport * 0.45f);
                int max = Math.max(0, contentList.getHeight() - viewport);
                target = Math.max(0, Math.min(target, max));
                if (Math.abs(scrollY - target) > 1) {
                    contentScroll.smoothScrollTo(0, target);
                }
            }
        });
    }

    /** 横幅海报视图（16:9 横卡），仅影视类页面的布局下拉里出现。 */
    private View buildHorizontalCard(final MediaItem item, int widthPx) {
        int w = widthPx > 0 ? widthPx : UiScale.fromDp(320);
        int pad = UiScale.fromDp(8);
        int imgW = Math.max(1, w - 2 * pad);
        int h = (int) (imgW * 9f / 16f);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        HoloWidgets.setBackground(card, R.attr.holoCardBackground);
        card.setPadding(pad, pad, pad, pad);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.setClickable(true);
        ImageView img = new ImageView(this);
        img.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, h));
        // 切换卡片方向时不再把竖版海报 centerCrop 成横条：
        // 优先用 16:9 横版剧照；没有剧照就完整显示竖版封面（两侧留深色底）。
        String backdrop = item.backdropPath == null ? "" : item.backdropPath;
        boolean hasBackdrop = backdrop.length() > 0;
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        HoloWidgets.setBackground(img, R.attr.holoSurfaceRaised);
        img.setContentDescription(hasBackdrop ? "横幅剧照" : "完整封面");
        imageLoader.load(api.imageUrl(cfg, hasBackdrop ? backdrop : item.posterPath, 640),
                img, api.authorizationHeader(cfg));
        card.addView(wrapWithBadges(img, item,
                LinearLayout.LayoutParams.MATCH_PARENT, h));
        TextView title = new TextView(this);
        title.setText(item.title);
        title.setTextAppearance(this, R.style.Holo_Body);
        title.setSingleLine(true);
        title.setTextColor(HoloWidgets.color(this, R.attr.holoText));
        card.addView(title);
        TextView sub = new TextView(this);
        sub.setText(posterSubtitle(item));
        sub.setTextAppearance(this, R.style.Holo_Secondary);
        sub.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        card.addView(sub);
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openItem(item);
            }
        });
        return card;
    }

    /** 列表视图（直播页「海报墙 / 列表」切换后的单行条目）。 */
    private View buildListRow(final MediaItem item) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        HoloWidgets.setBackground(row, R.attr.holoRowBackground);
        row.setPadding(UiScale.fromDp(12), UiScale.fromDp(8),
                UiScale.fromDp(12), UiScale.fromDp(8));
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        ImageView img = new ImageView(this);
        img.setLayoutParams(new LinearLayout.LayoutParams(
                UiScale.fromDp(96), UiScale.fromDp(54)));
        // 直播台标多为宽幅图片，适配显示完整台标而不是裁掉上下
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        HoloWidgets.setBackground(img, R.attr.holoSurfaceRaised);
        img.setContentDescription("完整台标");
        imageLoader.load(api.imageUrl(cfg, item.posterPath, 240), img, api.authorizationHeader(cfg));
        int thumbW = UiScale.fromDp(96);
        int thumbH = UiScale.fromDp(54);
        row.addView(wrapWithBadges(img, item, thumbW, thumbH));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(UiScale.fromDp(16), 0, 0, 0);
        TextView title = new TextView(this);
        title.setText(item.title);
        title.setTextAppearance(this, R.style.Holo_Body);
        text.addView(title);
        TextView sub = new TextView(this);
        sub.setText(posterSubtitle(item));
        sub.setTextAppearance(this, R.style.Holo_Secondary);
        sub.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        text.addView(sub);
        row.addView(text, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openItem(item);
            }
        });
        return row;
    }

    /** 按网页端规则在封面右下角渲染最多 2 个清晰度角标；设置里关掉分辨率时不画。 */
    private void addQualityBadges(LinearLayout box, MediaItem item) {
        box.removeAllViews();
        if (!displayPref("resolution", true)) {
            return;
        }
        List<String> badges = QualityBadges.from(item.resolutions);
        for (int i = 0; i < badges.size(); i++) {
            String label = badges.get(i);
            TextView b = Ui.qualityBadge(this, label);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = i > 0 ? UiScale.fromDp(5) : 0;
            box.addView(b, lp);
        }
        box.setVisibility(badges.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** 横幅/列表视图给封面图套一层容器，把角标叠在右下角。 */
    private View wrapWithBadges(ImageView img, MediaItem item, int widthPx, int heightPx) {
        FrameLayout box = new FrameLayout(this);
        box.setLayoutParams(new LinearLayout.LayoutParams(widthPx, heightPx));
        box.addView(img, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        lp.bottomMargin = UiScale.fromDp(6);
        lp.rightMargin = lp.bottomMargin;
        box.addView(badges, lp);
        addQualityBadges(badges, item);
        return box;
    }

    private String posterSubtitle(MediaItem item) {
        if (item.seasonCount > 0) {
            return getString(R.string.seasons_label, item.seasonCount);
        }
        if (item.year != null && item.year.length() >= 4) {
            return item.year.substring(0, 4);
        }
        return "";
    }

    /** 首页横向海报行用固定尺寸；网格页由 addPosterGrid 传入均分后的列宽。 */
    private View buildPosterCard(final MediaItem item) {
        return buildPosterCard(item, -1);
    }

    private View buildPosterCard(final MediaItem item, int widthPx) {
        View card = LayoutInflater.from(this).inflate(R.layout.card_poster, contentList, false);
        card.setFocusableInTouchMode(true);
        if (widthPx > 0) {
            // 卡片左右各有 12px 内边距，海报实际宽度要扣掉
            int imgW = Math.max(1, widthPx - 24);
            View frame = (View) ((ImageView) card.findViewById(R.id.card_image)).getParent();
            ViewGroup.LayoutParams fp = frame.getLayoutParams();
            fp.height = (int) (imgW * 3f / 2f);
            frame.setLayoutParams(fp);
        }
        ImageView img = (ImageView) card.findViewById(R.id.card_image);
        // 竖版海报按 2:3 完整填充；直播台标等横图也不裁掉左右，居中留深色底
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        HoloWidgets.setBackground(img, R.attr.holoSurfaceRaised);
        img.setContentDescription("完整竖版封面");
        imageLoader.load(api.imageUrl(cfg, item.posterPath, 400), img, api.authorizationHeader(cfg));
        ((TextView) card.findViewById(R.id.card_title)).setText(item.title);
        // 网页端剧集海报副标题是「共 N 季」，集数要进季详情才显示
        ((TextView) card.findViewById(R.id.card_subtitle)).setText(posterSubtitle(item));
        TextView rating = (TextView) card.findViewById(R.id.card_rating);
        if (item.voteAverage > 0 && displayPref("score", true)) {
            rating.setVisibility(View.VISIBLE);
            rating.setText(String.format(java.util.Locale.US, "%.1f", item.voteAverage));
        }
        addQualityBadges((LinearLayout) card.findViewById(R.id.quality_badges), item);
        addWatchedMark(img, item);
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openItem(item);
            }
        });
        return card;
    }

    /** 设置页「外观」里的封面显示开关：评分 / 分辨率 / 已观看标记。 */
    private boolean displayPref(String key, boolean def) {
        return getSharedPreferences("official_settings", MODE_PRIVATE).getBoolean(key, def);
    }

    /** 设置里开启「已观看」标记后，在封面左下角画 ic_watched_filled 图标；关闭则不画。 */
    private void addWatchedMark(ImageView img, MediaItem item) {
        if (!item.watched) {
            return;
        }
        if (!displayPref("watched", false)) {
            return;
        }
        if (!(img.getParent() instanceof FrameLayout)) {
            return;
        }
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_watched_filled);
        mark.setColorFilter(HoloWidgets.color(this, R.attr.holoText));
        mark.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        android.graphics.drawable.GradientDrawable gd =
                new android.graphics.drawable.GradientDrawable();
        gd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        gd.setColor(HoloWidgets.color(this, R.attr.holoSurfaceRaised));
        mark.setBackground(gd);
        int size = UiScale.fromDp(22);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
        lp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        lp.leftMargin = UiScale.fromDp(6);
        lp.bottomMargin = UiScale.fromDp(6);
        ((FrameLayout) img.getParent()).addView(mark, lp);
    }

    private View buildEmptyView() {
        return HoloWidgets.state(this, android.R.drawable.ic_menu_info_details, R.string.no_data);
    }

    // ---------------- 收藏 / 媒体库 ----------------

    private String favoriteTab = "全部";

    private void renderFavorite() {
        contentList.removeAllViews();
        filterBarViews.clear();
        addSection(R.string.nav_favorite, false, null);
        // 网页端收藏页 Tab：全部/电影/电视节目/电视直播/单集/人物
        addFavoriteTabs();
        List<MediaItem> fav = new ArrayList<MediaItem>();
        for (int i = 0; i < allItems.size(); i++) {
            MediaItem it = allItems.get(i);
            if (!it.favorite) {
                continue;
            }
            String t = it.mediaType == null ? "" : it.mediaType.toLowerCase();
            boolean match = "全部".equals(favoriteTab)
                    || ("电影".equals(favoriteTab) && t.indexOf("movie") >= 0)
                    || ("电视节目".equals(favoriteTab) && t.indexOf("tv") >= 0)
                    || ("电视直播".equals(favoriteTab) && t.indexOf("live") >= 0)
                    || ("单集".equals(favoriteTab) && t.indexOf("episode") >= 0);
            if (match) {
                fav.add(it);
            }
        }
        ViewRules.Spec spec = ViewRules.specOf(ViewRules.Kind.FAVORITE);
        fav = FilterEngine.apply(fav, filterSelection, currentYear());
        FilterEngine.sort(fav, effectiveSortField(spec), sortAscending);
        addFilterBar(fav.size(), spec); // 收藏页 spec.showLayout=false，网页端也没有布局按钮
        addPosterGrid(fav);
        if (allItems.isEmpty()) {
            loadData("favorite");
        }
    }

    private void addFavoriteTabs() {
        String[] tabs = {"全部", "电影", "电视节目", "电视直播", "单集", "人物"};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < tabs.length; i++) {
            final String tab = tabs[i];
            TextView t = new TextView(this);
            t.setText(tab);
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, UiScale.fromSp(17));
            t.setPadding(UiScale.fromDp(18), UiScale.fromDp(10),
                    UiScale.fromDp(18), UiScale.fromDp(10));
            boolean active = tab.equals(favoriteTab);
            t.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
            attachRemoteFocus(t, new View.OnClickListener() {
                public void onClick(View v) {
                    favoriteTab = tab;
                    renderFavorite();
                }
            });
            t.setSelected(active);
            row.addView(t);
        }
        contentList.addView(row);
    }

    private void addSection(int labelRes, boolean more, View.OnClickListener moreClick) {
        addSection(getString(labelRes), more, moreClick);
    }

    // ---------------- 加载 / 错误状态 ----------------

    private void showLoading(String message) {
        contentList.removeAllViews();
        View state = HoloWidgets.state(this, android.R.drawable.ic_menu_rotate, R.string.loading);
        ((TextView) state.findViewById(R.id.state_text)).setText(message);
        int height = contentScroll.getHeight() > 0 ? contentScroll.getHeight() : UiScale.DESIGN_HEIGHT;
        contentList.addView(state, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, height));
    }

    private void showError(String message) {
        contentList.removeAllViews();
        final View state = HoloWidgets.state(this, android.R.drawable.ic_dialog_alert, R.string.load_failed);
        ((TextView) state.findViewById(R.id.state_text)).setText(message);
        state.findViewById(R.id.state_action).setVisibility(View.VISIBLE);
        ((TextView) state.findViewById(R.id.state_action)).setText(R.string.dialog_retry);
        state.findViewById(R.id.state_action).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderHomeOrList(currentCategory);
            }
        });
        int height = contentScroll.getHeight() > 0 ? contentScroll.getHeight() : UiScale.DESIGN_HEIGHT;
        contentList.addView(state, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, height));
    }

    // ---------------- 跳转 ----------------

    /** 网页端：影视卡片进详情页；直播卡片点击/确认直接起播（/v/live/&lt;guid&gt;）。 */
    void openItem(MediaItem item) {
        String t = item == null || item.mediaType == null ? "" : item.mediaType.toLowerCase();
        if (t.indexOf("live") >= 0 || t.indexOf("channel") >= 0) {
            openPlayer(item);
        } else {
            openDetail(item);
        }
    }

    private void openDetail(MediaItem item) {
        long now = System.currentTimeMillis();
        if (now - lastOpenAt < 500L) {
            return;
        }
        lastOpenAt = now;
        Intent i = new Intent(this, DetailActivity.class);
        i.putExtra("item", com.juying.medianest.core.util.Json.stringify(item.toJson()));
        startActivity(i);
    }

    void openPlayer(MediaItem item) {
        long now = System.currentTimeMillis();
        if (now - lastOpenAt < 600L) {
            return;
        }
        lastOpenAt = now;
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("item", com.juying.medianest.core.util.Json.stringify(item.toJson()));
        store.saveLastItem(com.juying.medianest.core.util.Json.stringify(item.toJson()));
        startActivity(i);
    }

    // ---------------- 遥控器 ----------------

    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (TvKeys.isMenu(keyCode)) {
            openOptionsMenu();
            return true;
        }
        if (TvKeys.isBack(keyCode)) {
            // 状态流转：弹窗（含筛选弹窗）由系统先消费；兜底再检查一次，
            // 只有回到普通列表态才弹退出确认，避免误退出。
            if (filterDialog != null) {
                dismissFilterDialog();
                return true;
            }
            if (!"home".equals(currentCategory)) {
                selectCategory("home");
                return true;
            }
            Ui.confirm(this, "退出", "确定退出聚映 MediaNest？", new Ui.Action() {
                public void run() {
                    finish();
                }
            });
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    protected void onDestroy() {
        loadState.invalidate();
        super.onDestroy();
    }
}
