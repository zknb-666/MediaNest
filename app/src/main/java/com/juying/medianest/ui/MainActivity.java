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
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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
 * 首页：原生 ActionBar 顶部 Tabs + ScrollView/GridView 原生媒体内容。
 *
 * 遥控器焦点与选中态由平台控件和主题选择器处理，OK 使用 View 点击；
 * 返回键先关闭系统弹窗，普通列表页返回首页，首页再确认退出。
 *
 * minSdk=16：图片加载继续使用 ImageLoader，无 RecyclerView/Glide 依赖。
 */
public final class MainActivity extends PlatformActivity {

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
    /** 筛选以系统列表弹窗呈现，不持有自绘视图或显式焦点链。 */
    private AlertDialog filterDialog = null;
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
        setContentView(R.layout.activity_main_native);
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
        } else if (PlayerActivity.playbackChanged) {
            PlayerActivity.playbackChanged = false;
            // 播放会持续改写服务端进度，返回时重拉当前页拿最新「继续观看」数据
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

    /** 内容区可用宽度（dp）：优先使用原生布局测量值，首帧退回屏幕宽度。 */
    private int contentWidthDp() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int width = contentList.getWidth();
        if (width <= 0) width = dm.widthPixels;
        int available = width - contentList.getPaddingLeft() - contentList.getPaddingRight();
        return Math.max(0, Math.round(available / dm.density));
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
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

    // ---------------- 内容渲染 ----------------

    /** 不重新请求网络、只按当前筛选/排序/布局偏好重绘内容区。 */
    private void refreshContent() {
        if ("favorite".equals(currentCategory)) {
            renderFavorite();
        } else {
            renderContent(currentCategory, allItems, new ArrayList<MediaItem>());
        }
    }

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
                                    // 弹窗打开时只更新数据、不重建弹窗，避免打断用户正在做的操作。
                                    if (filterDialog == null
                                            && !"home".equals(currentCategory)
                                            && savedView() != ViewRules.VIEW_VERTICAL) {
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
                            Ui.error(MainActivity.this, new FnException(FailureReason.UNKNOWN,
                                    t.getClass().getSimpleName(), 0, 0, t), new Ui.Action() {
                                public void run() {
                                    renderHomeOrList(key);
                                }
                            });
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

    private int countOf(Map<String, Integer> counts, String key, int fallback) {
        Integer v = counts.get(key);
        return v != null ? v.intValue() : fallback;
    }

    private void renderContent(String key, List<MediaItem> items, List<MediaItem> cont) {
        contentList.removeAllViews();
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
        LinearLayout s = (LinearLayout) LayoutInflater.from(this)
                .inflate(R.layout.item_section, contentList, false);
        ((TextView) s.findViewById(R.id.section_title)).setText(title);
        Button moreView = (Button) s.findViewById(R.id.section_more);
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
        bar.setPadding(0, dp(4), 0, 0);

        if (spec.showFilter) {
            addFilterButton(bar, getString(R.string.filter_label) + " ▾",
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            showFilterDialog(spec);
                        }
                    });
        }
        if (spec.showSort) {
            String label = effectiveSortField(spec) + (sortAscending ? " ↑" : " ↓")
                    + (spec.sortFieldDropdown ? " ▾" : "");
            addFilterButton(bar, label, new View.OnClickListener() {
                public void onClick(View v) {
                    showSortDialog(spec);
                }
            });
        }
        if (spec.showLayout) {
            addFilterButton(bar, getString(R.string.layout_label) + " ▾",
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            showLayoutDialog(spec);
                        }
                    });
        }

        TextView countView = new TextView(this);
        countView.setText(getString(R.string.total_items, count));
        countView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        countView.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        countView.setLayoutParams(cp);
        countView.setPadding(dp(16), 0, 0, 0);
        bar.addView(countView);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        barLp.bottomMargin = dp(ViewRules.GRID_GAP_DP);
        contentList.addView(bar, barLp);
    }

    private View addFilterButton(LinearLayout parent, String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        parent.addView(b);
        return b;
    }

    /** 筛选按原生系统列表分组呈现；每个维度内单选并立即应用真实过滤。 */
    private void showFilterDialog(final ViewRules.Spec spec) {
        if (filterDialog != null) {
            return;
        }
        List<MediaItem> unfiltered = filterByCategory(currentCategory, allItems);
        List<FilterEngine.Group> groups =
                FilterEngine.groups(spec.kind, filterTags, unfiltered, currentYear());
        if (groups.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("筛选 · " + titleOf(currentCategory))
                    .setMessage("正在读取可用筛选条件…")
                    .setPositiveButton(R.string.close, null)
                    .show();
            return;
        }
        String[] labels = new String[groups.size()];
        for (int i = 0; i < groups.size(); i++) {
            FilterEngine.Group group = groups.get(i);
            String selected = filterSelection.get(group.id);
            labels[i] = group.label + (selected == null ? "" : "：" + selected);
        }
        filterDialog = new AlertDialog.Builder(this)
                .setTitle("筛选 · " + titleOf(currentCategory))
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        showFilterGroupDialog(spec, which);
                    }
                })
                .setPositiveButton(R.string.close, null)
                .show();
        filterDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface dialog) {
                // A delayed dismissal from an older dialog must not release a newer one.
                if (filterDialog == dialog) {
                    filterDialog = null;
                }
            }
        });
    }

    private void showFilterGroupDialog(final ViewRules.Spec spec, int groupIndex) {
        List<MediaItem> unfiltered = filterByCategory(currentCategory, allItems);
        List<FilterEngine.Group> groups =
                FilterEngine.groups(spec.kind, filterTags, unfiltered, currentYear());
        if (groupIndex < 0 || groupIndex >= groups.size()) {
            return;
        }
        final FilterEngine.Group group = groups.get(groupIndex);
        List<String> values = new ArrayList<String>();
        values.add(ViewRules.ALL);
        values.addAll(group.values);
        final String[] labels = values.toArray(new String[values.size()]);
        String current = filterSelection.get(group.id);
        int checked = current == null ? 0 : values.indexOf(current);
        new AlertDialog.Builder(this)
                .setTitle(group.label)
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        filterSelection.put(group.id, labels[which]);
                        refreshContent();
                    }
                })
                .setNeutralButton("清空筛选", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        filterSelection.clear();
                        refreshContent();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** 切页/搜索时静默关闭弹窗，不触发额外重绘。 */
    private void closeFilterDialogQuietly() {
        if (filterDialog != null) {
            filterDialog.setOnDismissListener(null);
            filterDialog.dismiss();
            filterDialog = null;
        }
    }

    /** 排序字段与升降序均保留，通过系统单选列表修改。 */
    private void showSortDialog(final ViewRules.Spec spec) {
        final String[] fields = spec.sortFields;
        final String[] items = new String[fields.length + 2];
        for (int i = 0; i < fields.length; i++) {
            items[i] = fields[i];
        }
        items[fields.length] = "升序 ↑";
        items[fields.length + 1] = "降序 ↓";
        int checked = 0;
        for (int i = 0; i < fields.length; i++) {
            if (fields[i].equals(effectiveSortField(spec))) {
                checked = i;
                break;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("排序")
                .setSingleChoiceItems(items, checked, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == fields.length) {
                            sortAscending = true;
                        } else if (which == fields.length + 1) {
                            sortAscending = false;
                        } else {
                            sortField = fields[which];
                        }
                        refreshContent();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** 布局视图与列数均持久化，使用同一个系统单选列表。 */
    private void showLayoutDialog(final ViewRules.Spec spec) {
        final List<String> labels = new ArrayList<String>();
        final List<Integer> kinds = new ArrayList<Integer>(); // 1=视图 2=列数
        final List<Integer> values = new ArrayList<Integer>();
        int curView = savedView();
        int curCols = savedColumns();
        int checked = 0;
        for (int i = 0; i < spec.layoutViews.length; i++) {
            int v = spec.layoutViews[i];
            String prefix = "";
            if (spec.viewModeSwitch) {
                prefix = v == ViewRules.VIEW_LIST ? "[列表] " : "[海报墙] ";
            }
            labels.add(prefix + ViewRules.viewLabel(v));
            if (v == curView) checked = labels.size() - 1;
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
            labels.add(text);
            if (c == curCols) checked = labels.size() - 1;
            kinds.add(Integer.valueOf(2));
            values.add(Integer.valueOf(c));
        }
        new AlertDialog.Builder(this)
                .setTitle("布局")
                .setSingleChoiceItems(labels.toArray(new String[labels.size()]), checked,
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
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ---------------- 原生 GridView 行 ----------------

    private void addPosterRow(List<MediaItem> items) {
        GridView grid = new GridView(this);
        int columns = ViewRules.columnsFor(contentWidthDp(), ViewRules.VIEW_VERTICAL,
                ViewRules.COLUMNS_AUTO);
        configureRowGrid(grid, columns, new MediaGridAdapter(items),
                R.dimen.native_card_w, R.dimen.native_card_h);
        if (items.isEmpty()) contentList.addView(buildEmptyView());
    }

    private void addLibraryRow() {
        if (libraries.isEmpty()) {
            // mdb/list 失败时不伪造媒体库卡，保留可点击重试入口。
            TextView hint = new TextView(this);
            hint.setText("媒体库列表加载失败，点击重试");
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            hint.setPadding(dp(16), dp(24), dp(16), dp(24));
            hint.setFocusable(true);
            hint.setFocusableInTouchMode(true);
            hint.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    loadData(currentCategory);
                }
            });
            contentList.addView(hint);
            return;
        }
        GridView grid = new GridView(this);
        int columns = ViewRules.columnsFor(contentWidthDp(), ViewRules.VIEW_VERTICAL,
                ViewRules.COLUMNS_AUTO);
        configureRowGrid(grid, columns, new LibraryAdapter(libraries),
                R.dimen.native_library_w, R.dimen.native_library_h);
    }

    private void addContinueRow(List<MediaItem> cont) {
        GridView grid = new GridView(this);
        int columns = ViewRules.columnsFor(contentWidthDp(), ViewRules.VIEW_VERTICAL,
                ViewRules.COLUMNS_AUTO);
        configureRowGrid(grid, columns, new ContinueAdapter(cont),
                R.dimen.native_continue_w, R.dimen.native_continue_h);
        if (cont.isEmpty()) contentList.addView(buildEmptyView());
    }

    private void configureRowGrid(GridView grid, int columns, BaseAdapter adapter,
                                  int itemWidthRes, int itemHeightRes) {
        grid.setNumColumns(columns);
        grid.setColumnWidth(getResources().getDimensionPixelSize(itemWidthRes));
        grid.setHorizontalSpacing(dp(ViewRules.GRID_GAP_DP));
        grid.setVerticalSpacing(dp(ViewRules.GRID_GAP_DP));
        grid.setStretchMode(GridView.NO_STRETCH);
        grid.setAdapter(adapter);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ViewRules.GRID_GAP_DP);
        contentList.addView(grid, lp);
        configureGrid(grid, columns, itemHeightRes);
    }

    /** 继续观看长按或 Menu 键调用系统列表，保留所有原有动作。 */
    private void showContinueActions(final MediaItem item) {
        String[] actions = {
                getString(R.string.continue_play),
                getString(R.string.play_from_start),
                getString(R.string.view_details),
                getString(R.string.remove_from_continue),
                getString(R.string.mark_watched),
                getString(item.favorite ? R.string.unfavorite : R.string.favorite)
        };
        new AlertDialog.Builder(this)
                .setTitle(item.displayTitle())
                .setItems(actions, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) openPlayer(item);
                        else if (which == 1) {
                            MediaItem copy = MediaItem.fromJson(item.toJson());
                            copy.resumeSeconds = 0;
                            copy.playbackPositionSec = 0;
                            openPlayer(copy);
                        } else if (which == 2) openItem(item);
                        else {
                            final String actionCategory = currentCategory;
                            new Thread(new Runnable() {
                                public void run() {
                                    try {
                                        if (which == 3) api.reportProgress(cfg, item, 0, false);
                                        else if (which == 4) api.setWatched(cfg, item.guid, true);
                                        else api.setFavorite(cfg, item.guid, !item.favorite);
                                    } catch (final Throwable t) {
                                        L.w("MainActivity", "继续观看操作失败：" + t.getMessage());
                                        runOnUiThread(new Runnable() {
                                            public void run() {
                                                Toast.makeText(MainActivity.this, "操作失败",
                                                        Toast.LENGTH_SHORT).show();
                                            }
                                        });
                                    }
                                    reconcileContinueAction(actionCategory, which == 4,
                                            which == 5 ? !item.favorite : item.favorite);
                                }
                            }, "fntv-continue-action").start();
                            return;
                        }
                        reconcileContinueAction(currentCategory, false, false);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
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

    // ---------------- 海报网格与原生 adapters ----------------

    private void addPosterGrid(List<MediaItem> items) {
        int view = savedView();
        int columns = ViewRules.columnsFor(contentWidthDp(), view, savedColumns());
        GridView grid = new GridView(this);
        grid.setNumColumns(columns);
        grid.setHorizontalSpacing(dp(ViewRules.GRID_GAP_DP));
        grid.setVerticalSpacing(dp(ViewRules.GRID_GAP_DP));
        grid.setStretchMode(GridView.NO_STRETCH);
        int cardWidthRes = view == ViewRules.VIEW_HORIZONTAL
                ? R.dimen.native_backdrop_w : R.dimen.native_card_w;
        int cardHeightRes = view == ViewRules.VIEW_LIST ? R.dimen.native_row_h
                : view == ViewRules.VIEW_HORIZONTAL ? R.dimen.native_backdrop_h
                : R.dimen.native_card_h;
        grid.setColumnWidth(getResources().getDimensionPixelSize(cardWidthRes));
        grid.setAdapter(new MediaGridAdapter(items, view));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ViewRules.GRID_GAP_DP);
        contentList.addView(grid, lp);
        configureGrid(grid, columns, cardHeightRes);
        if (items.isEmpty()) contentList.addView(buildEmptyView());
    }

    private void configureGrid(final GridView grid, final int columns, final int itemHeightRes) {
        grid.post(new Runnable() {
            public void run() {
                int rows = (grid.getCount() + columns - 1) / columns;
                int spacing = dp(ViewRules.GRID_GAP_DP);
                int height = rows * getResources().getDimensionPixelSize(itemHeightRes)
                        + Math.max(0, rows - 1) * spacing;
                ViewGroup.LayoutParams lp = grid.getLayoutParams();
                lp.height = height;
                grid.setLayoutParams(lp);
            }
        });
    }

    static int mediaLayoutRes(int view) {
        if (view == ViewRules.VIEW_LIST) return R.layout.item_media_row;
        if (view == ViewRules.VIEW_HORIZONTAL) return R.layout.item_media_horizontal;
        return R.layout.item_media_grid;
    }

    static String mediaImagePath(MediaItem item, int view) {
        if (view == ViewRules.VIEW_HORIZONTAL && item.backdropPath != null
                && item.backdropPath.length() > 0) {
            return item.backdropPath;
        }
        return item.posterPath;
    }

    private class MediaGridAdapter extends BaseAdapter {
        private final List<MediaItem> items;
        private final int view;

        MediaGridAdapter(List<MediaItem> items) { this(items, ViewRules.VIEW_VERTICAL); }
        MediaGridAdapter(List<MediaItem> items, int view) {
            this.items = items;
            this.view = view;
        }
        public int getCount() { return items.size(); }
        public Object getItem(int position) { return items.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView == null
                    ? LayoutInflater.from(MainActivity.this).inflate(mediaLayoutRes(view), parent, false)
                    : convertView;
            final MediaItem media = items.get(position);
            ImageView image = (ImageView) row.findViewById(R.id.card_image);
            imageLoader.clear(image);
            if (view == ViewRules.VIEW_HORIZONTAL) {
                image.setScaleType(media.backdropPath != null && media.backdropPath.length() > 0
                        ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
            }
            String imagePath = mediaImagePath(media, view);
            if (imagePath != null && imagePath.length() > 0) {
                imageLoader.load(api.imageUrl(cfg, imagePath, view == ViewRules.VIEW_HORIZONTAL
                        ? 640 : 400), image, api.authorizationHeader(cfg));
            }
            ((TextView) row.findViewById(R.id.card_title)).setText(media.title);
            ((TextView) row.findViewById(R.id.card_subtitle)).setText(posterSubtitle(media));
            TextView rating = (TextView) row.findViewById(R.id.card_rating);
            if (rating != null) {
                rating.setVisibility(media.voteAverage > 0 && displayPref("score", true)
                        ? View.VISIBLE : View.GONE);
                rating.setText(media.voteAverage > 0
                        ? String.format(java.util.Locale.US, "%.1f", media.voteAverage) : "");
            }
            ImageView watched = (ImageView) row.findViewById(R.id.card_watched);
            if (watched != null) {
                watched.setVisibility(media.watched && displayPref("watched", false)
                        ? View.VISIBLE : View.GONE);
            }
            addQualityBadges((LinearLayout) row.findViewById(R.id.quality_badges), media, view == ViewRules.VIEW_VERTICAL);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openItem(media); }
            });
            return row;
        }
    }

    private final class MediaRowAdapter extends MediaGridAdapter {
        MediaRowAdapter(List<MediaItem> items) { super(items, ViewRules.VIEW_LIST); }
    }

    private final class LibraryAdapter extends BaseAdapter {
        private final List<Library> items;
        LibraryAdapter(List<Library> items) { this.items = items; }
        public int getCount() { return items.size(); }
        public Object getItem(int position) { return items.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView == null
                    ? LayoutInflater.from(MainActivity.this).inflate(R.layout.item_library, parent, false)
                    : convertView;
            final Library library = items.get(position);
            ImageView[] images = {
                    (ImageView) row.findViewById(R.id.lib_img1),
                    (ImageView) row.findViewById(R.id.lib_img2),
                    (ImageView) row.findViewById(R.id.lib_img3),
                    (ImageView) row.findViewById(R.id.lib_img4)
            };
            List<String> paths = new ArrayList<String>(library.posters);
            List<MediaItem> inLibrary = filterByLibrary(allItems, library.guid);
            for (int i = 0; i < inLibrary.size() && paths.size() < images.length; i++) {
                String path = inLibrary.get(i).posterPath;
                if (path != null && path.length() > 0 && !paths.contains(path)) paths.add(path);
            }
            for (int i = 0; i < images.length; i++) {
                imageLoader.clear(images[i]);
                if (i < paths.size()) {
                    imageLoader.load(api.imageUrl(cfg, paths.get(i), 300), images[i],
                            api.authorizationHeader(cfg));
                }
            }
            ((TextView) row.findViewById(R.id.lib_name)).setText(library.name);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { selectCategory("lib:" + library.guid); }
            });
            return row;
        }
    }

    private final class ContinueAdapter extends BaseAdapter {
        private final List<MediaItem> items;
        ContinueAdapter(List<MediaItem> items) { this.items = items; }
        public int getCount() { return items.size(); }
        public Object getItem(int position) { return items.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView == null
                    ? LayoutInflater.from(MainActivity.this).inflate(R.layout.item_continue, parent, false)
                    : convertView;
            final MediaItem media = items.get(position);
            ImageView image = (ImageView) row.findViewById(R.id.continue_image);
            imageLoader.clear(image);
            if (media.posterPath != null && media.posterPath.length() > 0) {
                imageLoader.load(api.imageUrl(cfg, media.posterPath, 640), image,
                        api.authorizationHeader(cfg));
            }
            String subtitle = "";
            if (media.seasonCount > 0 || media.episodeCount > 0) {
                subtitle = getString(R.string.season_label, media.seasonCount) + " · "
                        + getString(R.string.episode_label, media.episodeCount);
            }
            ((TextView) row.findViewById(R.id.continue_title)).setText(media.title);
            ((TextView) row.findViewById(R.id.continue_subtitle)).setText(subtitle);
            ProgressBar progress = (ProgressBar) row.findViewById(R.id.continue_progress);
            progress.setMax(100);
            progress.setProgress(media.progressPercent);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openPlayer(media); }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    showContinueActions(media);
                    return true;
                }
            });
            row.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (TvKeys.isMenu(keyCode) && event.getAction() == KeyEvent.ACTION_DOWN) {
                        showContinueActions(media);
                        return true;
                    }
                    return false;
                }
            });
            return row;
        }
    }

    /** 按网页端规则在封面右下角渲染最多 2 个清晰度角标；竖版海报叠在封面上，用底色保证可读。 */
    private void addQualityBadges(LinearLayout box, MediaItem item, boolean overlay) {
        box.removeAllViews();
        if (!displayPref("resolution", true)) {
            box.setVisibility(View.GONE);
            return;
        }
        List<String> badges = QualityBadges.from(item.resolutions);
        for (int i = 0; i < badges.size(); i++) {
            String label = badges.get(i);
            TextView b = new TextView(this);
            b.setText(label);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            if (overlay) {
                boolean inverted = QualityBadges.inverted(label);
                b.setTextColor(inverted ? 0xFF000000 : 0xFFFFFFFF);
                b.setBackgroundColor(inverted ? 0xF2FFFFFF : 0xCC000000);
                b.setPadding(dp(5), dp(1), dp(5), dp(1));
            } else {
                b.setPadding(dp(4), 0, dp(4), 0);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = i > 0 ? dp(5) : 0;
            box.addView(b, lp);
        }
        box.setVisibility(badges.isEmpty() ? View.GONE : View.VISIBLE);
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

    /** 设置页「外观」里的封面显示开关：评分 / 分辨率 / 已观看标记。 */
    private boolean displayPref(String key, boolean def) {
        return getSharedPreferences("official_settings", MODE_PRIVATE).getBoolean(key, def);
    }

    private View buildEmptyView() {
        TextView empty = new TextView(this);
        empty.setText(R.string.no_data);
        empty.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        empty.setPadding(dp(16), dp(24), dp(16), dp(24));
        empty.setFocusable(false);
        return empty;
    }

    // ---------------- 收藏 / 媒体库 ----------------

    private String favoriteTab = "全部";

    private void renderFavorite() {
        contentList.removeAllViews();
        addSection(R.string.nav_favorite, false, null);
        // 网页端收藏页 Tab：全部/电影/电视节目/电视直播/单集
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
        String[] tabs = {"全部", "电影", "电视节目", "电视直播", "单集"};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < tabs.length; i++) {
            final String tab = tabs[i];
            Button t = new Button(this);
            t.setText(tab);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            t.setMinWidth(0);
            t.setMinimumWidth(0);
            t.setPadding(0, dp(6), 0, dp(6));
            boolean active = tab.equals(favoriteTab);
            t.setSelected(active);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    favoriteTab = tab;
                    renderFavorite();
                }
            });
            row.addView(t, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        contentList.addView(row);
    }

    private void addSection(int labelRes, boolean more, View.OnClickListener moreClick) {
        addSection(getString(labelRes), more, moreClick);
    }

    // ---------------- 加载 / 错误状态 ----------------

    private void showLoading(String message) {
        contentList.removeAllViews();
        TextView state = new TextView(this);
        state.setText(message);
        state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        state.setPadding(dp(16), dp(24), dp(16), dp(24));
        int height = contentScroll.getHeight() > 0 ? contentScroll.getHeight() : dp(320);
        contentList.addView(state, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, height));
    }

    private void showError(String message) {
        contentList.removeAllViews();
        LinearLayout state = new LinearLayout(this);
        state.setOrientation(LinearLayout.VERTICAL);
        state.setPadding(dp(16), dp(24), dp(16), dp(24));
        TextView text = new TextView(this);
        text.setText(message);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        state.addView(text);
        Button retry = new Button(this);
        retry.setText(R.string.dialog_retry);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderHomeOrList(currentCategory);
            }
        });
        state.addView(retry);
        int height = contentScroll.getHeight() > 0 ? contentScroll.getHeight() : dp(320);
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
            // 系统弹窗先由框架消费；回到普通列表态才处理页面返回。
            if (filterDialog != null) {
                closeFilterDialogQuietly();
                return true;
            }
            if (!"home".equals(currentCategory)) {
                selectCategory("home");
                return true;
            }
            new AlertDialog.Builder(this)
                    .setTitle(R.string.exit)
                    .setMessage("确定退出聚映 MediaNest？")
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.dialog_confirm, new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog, int which) {
                            finish();
                        }
                    })
                    .show();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    protected void onDestroy() {
        loadState.invalidate();
        super.onDestroy();
    }
}
