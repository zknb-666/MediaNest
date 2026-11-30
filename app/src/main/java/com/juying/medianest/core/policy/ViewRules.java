package com.juying.medianest.core.policy;

/**
 * 网页端「排序 / 布局」按页面类型区分的配置与自适应列数计算。
 *
 * <p>布局只保留两种海报视图：竖幅海报与横幅海报（网页端 2026-11 实测与产品确认）。
 * 横幅用 16:9 剧照，竖幅用竖版封面；电视直播 / 其他视频库与影视库一样只有这两种。
 * 列数不提供手动选项，始终按屏幕可用宽度 / 卡片目标宽度自动计算。
 *
 * <p>实测依据（trimemedia-web，1280x720 16:9，2026-11-19）：
 * <ul>
 *   <li>混合库 / 全部 / 电影 / 电视节目 / 其他视频：布局「竖幅海报 / 横幅海报」。</li>
 *   <li>电视直播 / IPTV 库：排序「标题」（无字段下拉），布局同样是两种海报视图。</li>
 *   <li>收藏页：排序「收藏时间」，<b>没有布局按钮</b>。</li>
 *   <li>所有页面右侧都有「共 N 项」。</li>
 * </ul>
 */
public final class ViewRules {

    public enum Kind { MIXED, MOVIE, TV, LIVE, VIDEO, FAVORITE, SEARCH }

    // ---- 布局视图 ----
    public static final int VIEW_VERTICAL = 0;
    public static final int VIEW_HORIZONTAL = 1;
    /** 网格列间/行间留白（dp）：TV 远距离观看需要比网页端更宽松的间距。 */
    public static final int GRID_GAP_DP = 20;

    // ---- 排序字段 ----
    public static final String SORT_ADDED = "添加日期";
    public static final String SORT_RELEASE = "发行日期";
    public static final String SORT_TITLE = "标题";
    public static final String SORT_RATING = "评分";
    public static final String SORT_FAVORITE = "收藏时间";

    private static final String[] SORTS_MEDIA = {
            SORT_ADDED, SORT_RELEASE, SORT_TITLE, SORT_RATING};
    private static final String[] SORTS_TITLE_ONLY = {SORT_TITLE};
    private static final String[] SORTS_FAVORITE = {
            SORT_FAVORITE, SORT_ADDED, SORT_RELEASE, SORT_TITLE, SORT_RATING};

    private static final int[] VIEWS_POSTER = {VIEW_VERTICAL, VIEW_HORIZONTAL};
    private static final int[] VIEWS_NONE = {};

    /** 某个页面类型的完整排序栏配置。 */
    public static final class Spec {
        public final Kind kind;
        public final boolean showLayout;
        /** 排序按钮右侧是否有独立的字段下拉（直播/其他视频只有一个字段）。 */
        public final boolean sortFieldDropdown;
        public final String defaultSort;
        public final String[] sortFields;
        public final int[] layoutViews;

        private Spec(Kind kind, String defaultSort, String[] sortFields,
                     boolean sortFieldDropdown, boolean showLayout, int[] layoutViews) {
            this.kind = kind;
            this.showLayout = showLayout;
            this.sortFieldDropdown = sortFieldDropdown;
            this.defaultSort = defaultSort;
            this.sortFields = sortFields;
            this.layoutViews = layoutViews;
        }
    }

    /** key 是 App 内部的分类 key（"all"/"movie"/"lib:&lt;guid&gt;"…），category 是库的 category 字段。 */
    public static Kind kindOf(String key, String libraryCategory) {
        if (key == null) {
            return Kind.MIXED;
        }
        if ("favorite".equals(key)) {
            return Kind.FAVORITE;
        }
        if ("search".equals(key)) {
            return Kind.SEARCH;
        }
        if ("live".equals(key)) {
            return Kind.LIVE;
        }
        if ("movie".equals(key)) {
            return Kind.MOVIE;
        }
        if ("tv".equals(key)) {
            return Kind.TV;
        }
        if ("other".equals(key)) {
            return Kind.VIDEO;
        }
        if (key.startsWith("lib:")) {
            return kindOfLibrary(libraryCategory);
        }
        return Kind.MIXED; // home / all
    }

    /** mediadb/list 的 category：Mix / Movie / TV / Others / IPTV。 */
    public static Kind kindOfLibrary(String category) {
        if (category == null) {
            return Kind.MIXED;
        }
        String s = category.toLowerCase(java.util.Locale.US);
        if (s.indexOf("iptv") >= 0 || s.indexOf("live") >= 0) {
            return Kind.LIVE;
        }
        if (s.indexOf("other") >= 0 || s.indexOf("video") >= 0) {
            return Kind.VIDEO;
        }
        if ("movie".equals(s)) {
            return Kind.MOVIE;
        }
        if ("tv".equals(s)) {
            return Kind.TV;
        }
        return Kind.MIXED; // Mix / 混合影片
    }

    public static Spec specOf(Kind kind) {
        if (kind == null) {
            kind = Kind.MIXED;
        }
        switch (kind) {
            case FAVORITE:
                return new Spec(kind, SORT_FAVORITE, SORTS_FAVORITE, true, false, VIEWS_NONE);
            case LIVE:
            case VIDEO:
                return new Spec(kind, SORT_TITLE, SORTS_TITLE_ONLY, false, true, VIEWS_POSTER);
            case MOVIE:
            case TV:
            case SEARCH:
            case MIXED:
            default:
                return new Spec(kind, SORT_ADDED, SORTS_MEDIA, true, true, VIEWS_POSTER);
        }
    }

    public static String viewLabel(int view) {
        return view == VIEW_HORIZONTAL ? "横幅海报" : "竖幅海报";
    }

    /** 单个卡片的目标宽度（dp），列数由可用宽度除以它自动得出。 */
    public static int cardWidthDp(int view) {
        return view == VIEW_HORIZONTAL ? 400 : 240;
    }

    /** 列数 = 可用宽度 / 卡片目标宽度，结果钳制在 [2, 8]。 */
    public static int columnsFor(int contentWidthDp, int view) {
        int target = cardWidthDp(view);
        if (contentWidthDp <= 0 || target <= 0) {
            return 2;
        }
        return clampColumns(contentWidthDp / target);
    }

    private static int clampColumns(int n) {
        if (n < 2) return 2;
        if (n > 8) return 8;
        return n;
    }

    /**
     * 列数确定后，把内容区可用宽度均分给每列，保证整行铺满且列间只留 gapPx 间距。
     * 返回单张卡片宽度（px）；返回值满足 columns*w + (columns-1)*gap <= availablePx。
     */
    public static int cardWidthPx(int availablePx, int columns, int gapPx) {
        int c = columns < 1 ? 1 : columns;
        int g = gapPx < 0 ? 0 : gapPx;
        int w = (availablePx - (c - 1) * g) / c;
        return w < 1 ? 1 : w;
    }

    private ViewRules() {
    }
}
