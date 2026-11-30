package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;
import com.juying.medianest.core.util.L;

import android.app.ActionBar;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.juying.medianest.core.model.AudioTrack;
import com.juying.medianest.ui.ImageLoader;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.util.Json;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.Person;
import com.juying.medianest.core.policy.QualityBadges;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.core.model.SubtitleTrack;
import com.juying.medianest.domain.usecase.MediaUseCases;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 详情页：按官方 181 客户端（com.trim.tv 1.5.1）逐块复刻，坐标取自 1920×1080 实机 dump。
 *
 * <p>三种形态共用一套「全屏背景 + 滚动内容」骨架：
 * <ul>
 *   <li>剧集详情：标题字图 → 元信息（分级/年份/国家/流派）→ 角标行 → 简介 → 播放/收藏/已看
 *       → 「共 N 季」→ 季卡片网格（6 列）。</li>
 *   <li>季详情：左竖版海报 + 右侧剧名/季名/评分/简介/按钮 → 「选集」+ 视图切换
 *       → 集数按钮（默认）或集缩略图卡片。</li>
 *   <li>电影/直播：同剧集头部，多出「剩余 X 小时 Y 分钟」进度行；电影还有字幕/音频下拉。</li>
 * </ul>
 *
 * <p>返回由原生 ActionBar 向上导航提供；无「更多」菜单、无右侧大封面。
 * 背景整屏铺满横版 backdrops，季详情没有 backdrops 时按网页端规则用竖版海报低分辨率放大。
 */
public final class DetailActivity extends HoloActivity {

    // ---- 官方 1920 设计稿尺寸 ----
    private static final int LOGO_HEIGHT = 165;
    private static final int META_HEIGHT = 69;
    private static final int BTN_HEIGHT = 112;
    private static final int CARD_W = 260;
    private static final int CARD_POSTER_H = 406;
    private static final int CARD_GAP = 30;
    private static final int CARD_COLUMNS = 6;
    private static final int SEASON_POSTER_W = 316;
    private static final int SEASON_POSTER_H = 474;
    private static final int EP_BTN_W = 96;
    private static final int EP_BTN_H = 64;
    private static final int EP_BTN_GAP = 22;
    private static final int EPISODE_COLUMNS = 15;
    // Non-resource IDs keep focus targets unique for any episode count on API 16.
    private static final int EPISODE_VIEW_ID_BASE = 0x6E000000;
    private static final int CAST_VIEW_ID_BASE = 0x6D000000;
    private static final int EP_CARD_W = 544;
    private static final int EP_CARD_IMG_H = 308;
    private static final int EP_CARD_GAP = 40;
    private static final int DROPDOWN_W = 300;
    private static final int DROPDOWN_H = 73;

    private ConfigRepository store;
    private ConfigCodec.ConfigBundle bundle;
    private ServerConfig cfg;
    private MediaUseCases api;
    private ImageLoader imageLoader;
    private MediaItem item;

    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout body;
    private ImageView cover;
    private View blurScrim;
    private ImageView posterView;

    private ImageView logo;
    private TextView titleText;
    private TextView subtitleText;
    private LinearLayout metaRow;
    private LinearLayout badgeRow;
    private TextView overview;
    private LinearLayout progressRow;
    private View progressFill;
    private TextView progressLabel;

    private LinearLayout buttonsRow;
    private LinearLayout playPill;
    private TextView playLabelView;
    private ImageView playIcon;
    private FrameLayout collectButton;
    private ImageView collectIcon;
    private FrameLayout watchButton;
    private ImageView watchIcon;

    private TextView subValue;
    private TextView audioValue;
    private LinearLayout selectorRow;
    private List<SubtitleTrack> subTracks = new ArrayList<SubtitleTrack>();
    private List<AudioTrack> audioTracks = new ArrayList<AudioTrack>();

    private List<MediaItem> seasons = new ArrayList<MediaItem>();
    private List<MediaItem> episodes = new ArrayList<MediaItem>();
    private MediaItem currentEpisode;
    private int currentEpNumber = 0;
    private int episodeViewMode = 0;
    private View firstEpisodeView;
    private final List<View> episodeViews = new ArrayList<View>();
    private View firstCastView;
    private final List<View> castViews = new ArrayList<View>();

    private boolean gridFocused = false;
    private long lastOpenAt = 0L;

    /** 收藏状态变化标记：返回首页时收藏页需要重新拉 item/list 才能看到新收藏。 */
    public static boolean favoriteChanged = false;
    /** 详情页改过已看状态，返回首页需要重建卡片才会出现「已观看」图标。 */
    public static boolean watchedChanged = false;

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = App.from(this).config();
        bundle = store.load();
        cfg = bundle.server;
        api = App.from(this).useCases(cfg);
        imageLoader = new ImageLoader(this);
        item = MediaItem.fromJson(Json.parseObject(getIntent().getStringExtra("item")));

        buildUi();
        applyHeader();
        loadImages();
        playPill.requestFocus();
        loadDetail();
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---------------- 基础工具 ----------------

    private int px(int design) {
        return design;
    }

    private TextView text(String value, int size, boolean primary, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        view.setTextColor(HoloWidgets.color(this,
                primary ? R.attr.holoText : R.attr.holoTextSecondary));
        view.setIncludeFontPadding(false);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    private static LinearLayout.LayoutParams lp(int w, int h, int left, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.leftMargin = left;
        p.topMargin = top;
        return p;
    }

    private boolean isTv() {
        return item.mediaType != null && item.mediaType.toLowerCase(Locale.US).indexOf("tv") >= 0;
    }

    private boolean isSeason() {
        return item.isSeason();
    }

    private boolean isLive() {
        String t = item.mediaType == null ? "" : item.mediaType.toLowerCase(Locale.US);
        return t.indexOf("live") >= 0 || t.indexOf("channel") >= 0;
    }

    private boolean isMovie() {
        return !isTv() && !isSeason() && !isLive();
    }

    private int margin() {
        return px(isTv() ? 104 : 80);
    }

    private int topInset() {
        return 0;
    }

    // ---------------- 骨架 ----------------

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(HoloWidgets.color(this, R.attr.holoBackground));
        root.setClipChildren(false);

        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(cover, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        blurScrim = new View(this);
        blurScrim.setBackgroundColor(HoloWidgets.color(this, R.attr.holoDetailScrimSolid));
        blurScrim.setVisibility(View.GONE);
        root.addView(blurScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(margin(), topInset(), margin(), px(80));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (isSeason()) {
            buildSeasonLayout();
        } else {
            buildStandardLayout();
        }

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        content.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        enableActionBar(true);
        installActionBarInset();
    }

    /** 剧集 / 电影 / 直播：标题字图在上，元信息、角标、简介、进度、按钮依次排列。 */
    private void buildStandardLayout() {
        logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_START);
        logo.setVisibility(View.GONE);
        // 宽度铺满可用列：FIT_START 会按高度 165 等比缩放，官方电影 logo 1000×165、
        // 剧集 logo 313×165，都正好是等比结果；用 wrap 会把 430×71 的原图纵向拉高。
        content.addView(logo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, px(LOGO_HEIGHT)));

        titleText = text("", 76, true, true);
        titleText.setSingleLine(true);
        titleText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleText.setVisibility(View.GONE);
        content.addView(titleText);

        subtitleText = text("", 44, false, false);
        subtitleText.setVisibility(View.GONE);

        metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.TOP);
        content.addView(metaRow, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                px(META_HEIGHT), 0, px(44)));

        badgeRow = new LinearLayout(this);
        badgeRow.setOrientation(LinearLayout.HORIZONTAL);
        badgeRow.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(badgeRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, px(49)));

        overview = buildOverview();
        if (isMovie()) {
            // 官方电影页 profile_view 固定在文字下方留 16 内边距
            overview.setPadding(0, 0, 0, px(16));
        }
        LinearLayout.LayoutParams ovp = new LinearLayout.LayoutParams(
                px(984), ViewGroup.LayoutParams.WRAP_CONTENT);
        ovp.topMargin = px(24);
        content.addView(overview, ovp);

        buildProgressRow();
        content.addView(progressRow, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                px(36), 0, px(isMovie() ? 26 : 16)));

        buttonsRow = buildButtonsRow();
        content.addView(buttonsRow, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                px(BTN_HEIGHT), 0, px(isMovie() ? 16 : 44)));
    }

    /** 季详情：左海报 + 右信息列（剧名/季名/评分/简介/按钮）。 */
    private void buildSeasonLayout() {
        logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_START);
        logo.setVisibility(View.GONE);
        content.addView(logo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, px(LOGO_HEIGHT)));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);

        posterView = new ImageView(this);
        posterView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        row.addView(posterView, new LinearLayout.LayoutParams(px(SEASON_POSTER_W), px(SEASON_POSTER_H)));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = px(60);
        row.addView(column, cp);

        titleText = text("", 76, true, false);
        titleText.setSingleLine(true);
        titleText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleText.setGravity(Gravity.CENTER_VERTICAL);
        // 官方季页 tv_title 高 98（181 实测），固定高度保证下方各行纵向对齐
        column.addView(titleText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, px(98)));

        subtitleText = text("", 44, true, false);
        subtitleText.setSingleLine(true);
        subtitleText.setGravity(Gravity.CENTER_VERTICAL);
        subtitleText.setVisibility(View.GONE);
        column.addView(subtitleText, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                px(57), 0, px(8)));

        metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.TOP);
        column.addView(metaRow, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                px(META_HEIGHT), 0, px(8)));

        overview = buildOverview();
        overview.setPadding(0, 0, 0, px(16));
        column.addView(overview, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(24)));

        buttonsRow = buildButtonsRow();
        column.addView(buttonsRow, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                px(BTN_HEIGHT), 0, px(28)));

        content.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private TextView buildOverview() {
        TextView v = text("", 36, false, false);
        v.setMaxLines(4);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setLineSpacing(px(8), 1f);
        v.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                final String full = item.overview != null && item.overview.length() > 0
                        ? item.overview : "暂无简介";
                HoloWidgets.dialog(DetailActivity.this, R.string.detail_overview,
                        full, R.string.close, null, 0, null);
            }
        });
        return v;
    }

    private void buildProgressRow() {
        progressRow = new LinearLayout(this);
        progressRow.setOrientation(LinearLayout.HORIZONTAL);
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        progressRow.setVisibility(View.GONE);

        FrameLayout bar = new FrameLayout(this);
        HoloWidgets.setBackground(bar, R.attr.holoInputBackground);
        progressFill = new View(this);
        progressFill.setBackgroundResource(R.drawable.holo_progress);
        bar.addView(progressFill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        progressRow.addView(bar, new LinearLayout.LayoutParams(px(400), px(6)));

        progressLabel = text("", 28, false, false);
        progressRow.addView(progressLabel, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, px(8), 0));
    }

    // ---------------- 按钮 ----------------

    private LinearLayout buildButtonsRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        playPill = new LinearLayout(this);
        playPill.setId(R.id.detail_play);
        playPill.setOrientation(LinearLayout.HORIZONTAL);
        playPill.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        playPill.setFocusable(true);
        playPill.setClickable(true);
        playPill.setPadding(px(36), 0, px(36), 0);
        playPill.setMinimumWidth(px(260));
        HoloWidgets.setBackground(playPill, R.attr.holoButtonBackground);

        playIcon = new ImageView(this);
        playIcon.setImageResource(android.R.drawable.ic_media_play);
        playIcon.setColorFilter(HoloWidgets.color(this, R.attr.holoTextSecondary));
        playPill.addView(playIcon, new LinearLayout.LayoutParams(px(36), px(36)));

        playLabelView = text("", 40, true, true);
        playPill.addView(playLabelView, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, px(14), 0));

        playPill.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                refreshPill(hasFocus);
                if (hasFocus) {
                    setGridFocused(false);
                }
            }
        });
        playPill.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                playMain();
            }
        });
        row.addView(playPill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, px(BTN_HEIGHT)));

        if (!isLive() && !isSeason()) {
            collectButton = circleButton(android.R.drawable.btn_star_big_off, true);
            collectButton.setId(R.id.detail_favorite);
            collectButton.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    toggleFavorite();
                }
            });
            row.addView(collectButton, lp(px(BTN_HEIGHT), px(BTN_HEIGHT), px(15), 0));
        }

        if (!isLive()) {
            watchButton = circleButton(android.R.drawable.checkbox_off_background, false);
            watchButton.setId(R.id.detail_watched);
            watchButton.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    toggleWatched();
                }
            });
            row.addView(watchButton, lp(px(BTN_HEIGHT), px(BTN_HEIGHT),
                    px(isSeason() ? 15 : 28), 0));
        }
        return row;
    }

    private FrameLayout circleButton(int iconRes, final boolean collect) {
        final FrameLayout c = new FrameLayout(this);
        c.setFocusable(true);
        c.setClickable(true);
        HoloWidgets.setBackground(c, R.attr.holoImageButtonBackground);
        c.setContentDescription(getString(collect ? R.string.favorite : R.string.detail_watched));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(HoloWidgets.color(this, R.attr.holoText));
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(px(60), px(60));
        ip.gravity = Gravity.CENTER;
        c.addView(icon, ip);
        if (collect) {
            collectIcon = icon;
        } else {
            watchIcon = icon;
        }
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    setGridFocused(false);
                }
            }
        });
        return c;
    }

    private void refreshPill(boolean focused) {
        playPill.setSelected(focused);
        playLabelView.setTextColor(HoloWidgets.color(this, R.attr.holoText));
    }

    private void refreshCollectIcon() {
        if (collectIcon == null) {
            return;
        }
        collectButton.setSelected(item.favorite);
        collectIcon.setImageResource(item.favorite
                ? android.R.drawable.btn_star_big_on : android.R.drawable.btn_star_big_off);
        collectIcon.setColorFilter(HoloWidgets.color(this,
                item.favorite ? R.attr.holoAccent : R.attr.holoText));
    }

    /** 已看/未看用图标区分，选中态由 selector 背景表达。 */
    private void refreshWatchIcon() {
        if (watchIcon == null) {
            return;
        }
        watchButton.setSelected(item.watched);
        watchIcon.setImageResource(item.watched
                ? android.R.drawable.checkbox_on_background : android.R.drawable.checkbox_off_background);
        watchIcon.setColorFilter(HoloWidgets.color(this,
                item.watched ? R.attr.holoAccent : R.attr.holoText));
    }

    private void updatePlayLabel() {
        String label;
        if (isLive()) {
            label = "播放直播";
        } else if (isSeason() || isTv()) {
            label = currentEpNumber > 0 ? getString(R.string.episode_label, currentEpNumber) : "播放";
        } else {
            label = "播放";
        }
        playLabelView.setText(label);
    }

    // ---------------- 头部内容 ----------------

    private void applyHeader() {
        if (isSeason()) {
            String show = item.showTitle.length() > 0 ? item.showTitle : item.displayTitle();
            boolean hasLogo = item.logoPath != null && item.logoPath.length() > 0;
            logo.setVisibility(hasLogo ? View.VISIBLE : View.GONE);
            titleText.setVisibility(hasLogo ? View.GONE : View.VISIBLE);
            titleText.setText(show);
            String seasonName = item.title != null && !item.title.equals(show) ? item.title : "";
            subtitleText.setText(seasonName);
            subtitleText.setVisibility(seasonName.length() > 0 ? View.VISIBLE : View.GONE);
        } else {
            boolean hasLogo = item.logoPath != null && item.logoPath.length() > 0;
            logo.setVisibility(hasLogo ? View.VISIBLE : View.GONE);
            titleText.setVisibility(hasLogo ? View.GONE : View.VISIBLE);
            titleText.setText(item.displayTitle());
        }
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setTitle(item.displayTitle());
            bar.setSubtitle(subtitleText.getText());
        }
        renderMeta();
        renderBadges();
        overview.setText(item.overview != null && item.overview.length() > 0
                ? item.overview : "暂无简介");
        renderProgress();
        refreshCollectIcon();
        refreshWatchIcon();
        updatePlayLabel();
    }

    private void renderMeta() {
        metaRow.removeAllViews();
        boolean first = true;
        if (!isTv() && item.voteAverage > 0) {
            TextView score = text(String.format(Locale.US, "%.1f", item.voteAverage), 36, true, true);
            score.setTextColor(HoloWidgets.color(this, R.attr.holoAccent));
            metaRow.addView(score);
            TextView fen = text("分", 36, false, false);
            metaRow.addView(fen, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, px(2), 0));
            first = false;
        }
        if (isSeason()) {
            addMetaSeparator(first);
            first = addMetaText(first, yearText(), true);
            return;
        }
        if (item.contentRating != null && item.contentRating.length() > 0) {
            addMetaSeparator(first);
            first = addMetaText(first, item.contentRating, true);
        }
        if (yearText().length() > 0) {
            addMetaSeparator(first);
            first = addMetaText(first, yearText(), true);
        }
        if (!item.countries.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < item.countries.size(); i++) {
                if (i > 0) {
                    sb.append("、");
                }
                sb.append(item.countries.get(i));
            }
            addMetaSeparator(first);
            first = addMetaText(first, sb.toString(), true);
        }
        if (!item.genres.isEmpty()) {
            addMetaSeparator(first);
            int shown = Math.min(4, item.genres.size());
            for (int i = 0; i < shown; i++) {
                if (i > 0) {
                    metaRow.addView(text("·", 36, false, false), lp(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                            px(16), 0));
                }
                metaRow.addView(text(item.genres.get(i), 36, true, false), lp(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        px(16), 0));
            }
            first = false;
            if (item.genres.size() > shown) {
                // 官方流派列表尾部是「· ...」，不是字段间的「/」
                metaRow.addView(text("·", 36, false, false), lp(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        px(16), 0));
                metaRow.addView(text("...", 36, false, false), lp(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        px(16), 0));
            }
        }
    }

    private String yearText() {
        if (item.year != null && item.year.length() >= 4) {
            return item.year.substring(0, 4);
        }
        return "";
    }

    private boolean addMetaSeparator(boolean first) {
        if (!first) {
            metaRow.addView(text("/", 36, false, false), lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    px(16), 0));
        }
        return false;
    }

    private boolean addMetaText(boolean first, String value, boolean primary) {
        metaRow.addView(text(value, 36, primary, false), lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                first ? 0 : px(16), 0));
        return false;
    }

    private void renderBadges() {
        if (badgeRow == null) {
            // 季详情版式没有库/角标行（官方季页同样不显示）
            return;
        }
        badgeRow.removeAllViews();
        badgeRow.setVisibility(isSeason() ? View.GONE : View.VISIBLE);
        if (isSeason()) {
            return;
        }
        // 官方 181 实测：剧集/季详情不显示清晰度、色域、音频角标，只剩媒体库行；
        // 电影详情才显示 4K/SDR/Dolby Atmos 并与库名同一行。
        if (isMovie()) {
            List<String> resolutions = QualityBadges.from(item.resolutions);
            for (int i = 0; i < resolutions.size(); i++) {
                addBadge(resolutions.get(i), QualityBadges.inverted(resolutions.get(i)), i == 0);
            }
            for (int i = 0; i < item.colorRanges.size() && i < 1; i++) {
                addBadge(item.colorRanges.get(i), false, false);
            }
            for (int i = 0; i < item.audioTypes.size() && i < 2; i++) {
                addAudioBadge(item.audioTypes.get(i), false);
            }
        }
        if (item.libraryName != null && item.libraryName.length() > 0) {
            if (isMovie() && badgeRow.getChildCount() > 0) {
                badgeRow.addView(text("/", 32, false, false), lp(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        px(16), 0));
            }
            ImageView icon = new ImageView(this);
            icon.setImageResource(android.R.drawable.ic_menu_gallery);
            icon.setColorFilter(HoloWidgets.color(this, R.attr.holoTextSecondary));
            badgeRow.addView(icon, lp(px(32), px(32),
                    badgeRow.getChildCount() == 0 ? 0 : px(12), 0));
            badgeRow.addView(text(item.libraryName, 36, true, false), lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    px(12), 0));
        }
    }

    /** 音频角标：官方把 Dolby Atmos 画成两行小字 logo（约 80 宽），其余值仍是普通描边角标。 */
    private void addAudioBadge(String raw, boolean first) {
        String s = raw == null ? "" : raw.toLowerCase(Locale.US);
        if (s.indexOf("dolby") >= 0 || s.indexOf("atmos") >= 0) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView top = text("Dolby", 20, true, true);
            top.setGravity(Gravity.CENTER);
            col.addView(top);
            TextView bottom = text("ATMOS", 11, true, false);
            bottom.setGravity(Gravity.CENTER);
            col.addView(bottom);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(px(80), px(49));
            if (!first) {
                p.leftMargin = px(16);
            }
            badgeRow.addView(col, p);
            return;
        }
        addBadge(raw, false, first);
    }

    private void addBadge(String label, boolean inverted, boolean first) {
        TextView b = HoloWidgets.badge(this, label);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(22));
        b.setPadding(px(8), 0, px(8), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, px(40));
        if (!first) {
            p.leftMargin = px(16);
        }
        badgeRow.addView(b, p);
    }

    private void renderProgress() {
        if (progressRow == null) {
            return;
        }
        int runtimeSeconds = item.runtimeMinutes * 60;
        if (!isMovie() || item.watchedSeconds <= 0 || runtimeSeconds <= 0) {
            progressRow.setVisibility(View.GONE);
            return;
        }
        progressRow.setVisibility(View.VISIBLE);
        int remaining = Math.max(0, runtimeSeconds - item.watchedSeconds);
        progressLabel.setText("剩余 " + durationText(remaining));
        float fraction = Math.min(1f, item.watchedSeconds / (float) runtimeSeconds);
        ViewGroup.LayoutParams p = progressFill.getLayoutParams();
        p.width = Math.round(px(400) * fraction);
        progressFill.setLayoutParams(p);
    }

    private static String durationText(int seconds) {
        int hours = seconds / 3600;
        int minutes = Math.max(1, (seconds % 3600) / 60);
        if (hours > 0) {
            return hours + " 小时 " + minutes + " 分钟";
        }
        return minutes + " 分钟";
    }

    // ---------------- 图片 ----------------

    private void loadImages() {
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (isSeason()) {
            if (item.posterPath != null && item.posterPath.length() > 0) {
                imageLoader.load(api.imageUrl(cfg, item.posterPath, 500), posterView,
                        api.authorizationHeader(cfg));
            }
            if (item.backdropPath != null && item.backdropPath.length() > 0) {
                imageLoader.load(api.imageUrl(cfg, item.backdropPath, 1600), cover,
                        api.authorizationHeader(cfg));
                applyGradientScrim();
            } else if (item.posterPath != null && item.posterPath.length() > 0) {
                // 官方季详情背景是同一张竖版海报低清放大，但蒙层更重。
                applySolidScrim(R.attr.holoDetailScrimSolidStrong);
                imageLoader.load(api.imageUrl(cfg, item.posterPath, 800), cover,
                        api.authorizationHeader(cfg));
            }
            if (item.logoPath != null && item.logoPath.length() > 0) {
                imageLoader.load(api.imageUrl(cfg, item.logoPath, 0), logo,
                        api.authorizationHeader(cfg));
            }
            return;
        }
        if (item.backdropPath != null && item.backdropPath.length() > 0) {
            // 官方背景用原始 backdrop（清晰）+ 左深右浅的横向渐变蒙层
            imageLoader.load(api.imageUrl(cfg, item.backdropPath, 1600), cover, api.authorizationHeader(cfg));
            applyGradientScrim();
        } else if (item.posterPath != null && item.posterPath.length() > 0) {
            applySolidScrim(R.attr.holoDetailScrimSolid);
            imageLoader.load(api.imageUrl(cfg, item.posterPath, 800), cover, api.authorizationHeader(cfg));
        }
        if (item.logoPath != null && item.logoPath.length() > 0) {
            // 带 w 参数会被转成无 alpha 的 webp（黑底），logo 必须取原图 PNG
            imageLoader.load(api.imageUrl(cfg, item.logoPath, 0), logo, api.authorizationHeader(cfg));
        }
    }

    private void applyGradientScrim() {
        GradientDrawable scrim = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{HoloWidgets.color(this, R.attr.holoDetailScrimStart),
                        HoloWidgets.color(this, R.attr.holoDetailScrimMiddle),
                        HoloWidgets.color(this, R.attr.holoDetailScrimSoft),
                        HoloWidgets.color(this, R.attr.holoDetailScrimEnd)});
        blurScrim.setBackground(scrim);
        blurScrim.setVisibility(View.VISIBLE);
    }

    private void applySolidScrim(int colorAttribute) {
        blurScrim.setBackgroundColor(HoloWidgets.color(this, colorAttribute));
        blurScrim.setVisibility(View.VISIBLE);
    }

    // ---------------- 详情补齐 ----------------

    private void loadDetail() {
        new Thread(new Runnable() {
            public void run() {
                try {
                    api.loadDetail(cfg, item);
                } catch (Throwable t) {
                    L.w("DetailActivity", "详情补齐失败，沿用列表快照：" + t.getMessage());
                }
                runOnUiThread(new Runnable() {
                    public void run() {
                        applyHeader();
                        loadImages();
                        loadContent();
                    }
                });
            }
        }, "fntv-detail").start();
    }

    private void loadContent() {
        if (isSeason()) {
            loadSeasonContent();
        } else if (isTv()) {
            loadTvContent();
        } else if (isMovie()) {
            loadMovieContent();
        } else {
            updatePlayLabel();
        }
    }

    // ---------------- 剧集：季卡片 ----------------

    private void loadTvContent() {
        body.removeAllViews();
        final TextView label = text("", 40, true, false);
        body.addView(label, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(32)));
        label.setText(item.seasonCount > 0
                ? getString(R.string.seasons_label, item.seasonCount) : "");

        new Thread(new Runnable() {
            public void run() {
                List<MediaItem> list = new ArrayList<MediaItem>();
                int continueEp = 0;
                MediaItem playable = null;
                try {
                    list = api.listSeasons(cfg, item.guid);
                    MediaItem continueItem = continueEpisodeForShow(list);
                    if (continueItem != null) {
                        for (int i = 0; i < list.size() && playable == null; i++) {
                            MediaItem season = list.get(i);
                            boolean sameSeason = continueItem.seasonGuid.length() > 0
                                    && continueItem.seasonGuid.equals(season.guid);
                            if (!sameSeason && continueItem.seasonCount > 0) {
                                sameSeason = continueItem.seasonCount == season.seasonCount;
                            }
                            if (!sameSeason) {
                                continue;
                            }
                            List<MediaItem> eps = api.listEpisodes(cfg, season.guid);
                            for (int k = 0; k < eps.size(); k++) {
                                MediaItem ep = eps.get(k);
                                boolean sameEpisode = continueItem.guid.length() > 0
                                        && continueItem.guid.equals(ep.guid);
                                if (sameEpisode || ep.episodeCount == continueItem.episodeCount) {
                                    playable = ep;
                                    continueEp = DetailState.episodeNumber(ep, k);
                                    break;
                                }
                            }
                        }
                    }
                    if (playable == null && !list.isEmpty()) {
                        List<MediaItem> eps = api.listEpisodes(cfg, list.get(0).guid);
                        if (!eps.isEmpty()) {
                            playable = eps.get(0);
                            continueEp = DetailState.episodeNumber(playable, 0);
                        }
                    }
                } catch (Throwable t) {
                    L.w("DetailActivity", "季列表加载失败：" + t.getMessage());
                }
                final List<MediaItem> seasonsFinal = list;
                final MediaItem playableFinal = playable;
                final int epFinal = continueEp;
                runOnUiThread(new Runnable() {
                    public void run() {
                        seasons = seasonsFinal;
                        currentEpisode = playableFinal;
                        currentEpNumber = epFinal;
                        renderSeasonGrid();
                        updatePlayLabel();
                    }
                });
            }
        }, "fntv-seasons").start();
    }

    /** 继续观看记录必须同时匹配剧名和所属季，避免跨季同集号被误选。 */
    private MediaItem continueEpisodeForShow(List<MediaItem> seasonList) {
        try {
            List<MediaItem> list = api.listContinue(cfg);
            for (int i = 0; i < list.size(); i++) {
                MediaItem c = list.get(i);
                boolean sameShow = c.title != null && (c.title.equalsIgnoreCase(item.title)
                        || (item.showTitle.length() > 0 && c.title.equalsIgnoreCase(item.showTitle)));
                if (!sameShow) {
                    continue;
                }
                for (int k = 0; k < seasonList.size(); k++) {
                    MediaItem season = seasonList.get(k);
                    if ((c.seasonGuid.length() > 0 && c.seasonGuid.equals(season.guid))
                            || (c.seasonCount > 0 && c.seasonCount == season.seasonCount)) {
                        return c;
                    }
                }
            }
        } catch (Throwable t) {
            L.w("DetailActivity", "继续观看读取失败：" + t.getMessage());
        }
        return null;
    }

    private void renderSeasonGrid() {
        body.removeAllViews();
        TextView label = text(item.seasonCount > 0
                ? getString(R.string.seasons_label, item.seasonCount) : "", 32, true, false);
        body.addView(label, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(32)));

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        body.addView(grid, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(32)));

        LinearLayout row = null;
        for (int i = 0; i < seasons.size(); i++) {
            if (i % CARD_COLUMNS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                grid.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, i == 0 ? 0 : px(28)));
            }
            View card = buildSeasonCard(seasons.get(i), i == 0);
            row.addView(card, lp(px(CARD_W), ViewGroup.LayoutParams.WRAP_CONTENT,
                    i % CARD_COLUMNS == 0 ? 0 : px(CARD_GAP), 0));
        }
        appendCastSection();
    }

    private View buildSeasonCard(final MediaItem season, final boolean first) {
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        HoloWidgets.setBackground(card, R.attr.holoCardBackground);
        int padding = px(12);
        card.setPadding(padding, padding, padding, padding);
        int posterWidth = px(CARD_W) - 2 * padding;
        int posterHeight = Math.round(posterWidth * CARD_POSTER_H / (float) CARD_W);

        RoundedClipLayout clip = new RoundedClipLayout(this, px(8));
        clip.setClipChildren(false);
        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        clip.addView(poster, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (season.posterPath != null && season.posterPath.length() > 0) {
            imageLoader.load(api.imageUrl(cfg, season.posterPath, 400), poster, api.authorizationHeader(cfg));
        }
        card.addView(clip, new LinearLayout.LayoutParams(posterWidth, posterHeight));

        if (season.voteAverage > 0) {
            // 官方评分是左上角一块深色圆角底 + 金色数字（约 62×44，内缩 10）。
            TextView score = HoloWidgets.badge(this,
                    String.format(Locale.US, "%.1f", season.voteAverage));
            score.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(36));
            score.setPadding(px(8), 0, px(8), 0);
            FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, px(44));
            sp.leftMargin = px(10);
            sp.topMargin = px(10);
            clip.addView(score, sp);
        }
        String quality = qualityLabel(season);
        if (quality.length() > 0) {
            TextView badge = HoloWidgets.badge(this, quality);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(20));
            badge.setPadding(px(8), 0, px(8), 0);
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, px(34));
            bp.gravity = Gravity.RIGHT | Gravity.BOTTOM;
            bp.rightMargin = px(12);
            bp.bottomMargin = px(12);
            clip.addView(badge, bp);
        }

        String title = season.seasonCount > 0
                ? getString(R.string.season_label, season.seasonCount)
                : (season.title == null ? "" : season.title);
        card.addView(text(title, 30, true, false), lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(13)));
        card.addView(text(seasonSubtitle(season), 26, false, false), lp(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, px(6)));

        card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                setGridFocused(hasFocus);
                if (hasFocus) {
                    ensureVisible(card);
                }
            }
        });
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openDetail(season);
            }
        });
        return card;
    }

    private String seasonSubtitle(MediaItem season) {
        StringBuilder sb = new StringBuilder();
        if (season.episodeCount > 0) {
            sb.append(getString(R.string.episodes_label, season.episodeCount));
        }
        if (season.year != null && season.year.length() >= 4) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(season.year.substring(0, 4));
        }
        return sb.toString();
    }

    private String qualityLabel(MediaItem m) {
        List<String> labels = QualityBadges.from(m.resolutions);
        if (!labels.isEmpty()) {
            return labels.get(0);
        }
        if (m.height >= 2160) {
            return "4K";
        }
        if (m.height >= 1080) {
            return "1080";
        }
        if (m.height >= 720) {
            return "720";
        }
        return "";
    }

    // ---------------- 季：选集 ----------------

    private void loadSeasonContent() {
        body.removeAllViews();
        new Thread(new Runnable() {
            public void run() {
                List<MediaItem> eps = new ArrayList<MediaItem>();
                int cur = 0;
                try {
                    eps = api.listEpisodes(cfg, item.guid);
                    List<MediaItem> cont = api.listContinue(cfg);
                    for (int i = 0; i < cont.size(); i++) {
                        if (item.guid.equals(cont.get(i).seasonGuid)) {
                            cur = cont.get(i).episodeCount;
                            break;
                        }
                    }
                } catch (Throwable t) {
                    L.w("DetailActivity", "集列表加载失败：" + t.getMessage());
                }
                MediaItem playable = DetailState.episodeForNumber(eps, cur);
                if (playable == null && !eps.isEmpty()) {
                    playable = eps.get(0);
                }
                if (playable != null) {
                    cur = DetailState.currentEpisodeNumber(eps, playable);
                }
                final List<MediaItem> epsFinal = eps;
                final MediaItem playableFinal = playable;
                final int curFinal = cur;
                runOnUiThread(new Runnable() {
                    public void run() {
                        episodes = epsFinal;
                        currentEpisode = playableFinal;
                        currentEpNumber = curFinal;
                        renderSeasonBody();
                        updatePlayLabel();
                    }
                });
            }
        }, "fntv-episodes").start();
    }

    private void renderSeasonBody() {
        body.removeAllViews();
        firstEpisodeView = null;
        episodeViews.clear();

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text("选集", 36, true, false);
        header.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(buildViewSwitcher(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, px(72)));
        body.addView(header, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(32)));

        LinearLayout area = new LinearLayout(this);
        area.setOrientation(LinearLayout.VERTICAL);
        body.addView(area, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(28)));
        if (episodeViewMode == 0) {
            renderEpisodeNumbers(area);
        } else {
            renderEpisodeCards(area);
        }
        configureEpisodeGrid();
        configureEpisodeFocus();
        appendCastSection();
    }

    private View buildViewSwitcher() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        wrap.setPadding(px(4), px(4), px(4), px(4));
        HoloWidgets.setBackground(wrap, R.attr.holoCardBackground);

        final FrameLayout cardIcon = switcherIcon(android.R.drawable.ic_menu_view, episodeViewMode == 1);
        final FrameLayout listIcon = switcherIcon(android.R.drawable.ic_menu_agenda, episodeViewMode == 0);
        cardIcon.setId(R.id.detail_view_cards);
        listIcon.setId(R.id.detail_view_list);
        cardIcon.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (episodeViewMode != 1) {
                    episodeViewMode = 1;
                    renderSeasonBody();
                }
            }
        });
        listIcon.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (episodeViewMode != 0) {
                    episodeViewMode = 0;
                    renderSeasonBody();
                }
            }
        });
        wrap.addView(cardIcon, new LinearLayout.LayoutParams(px(58), px(59)));
        wrap.addView(listIcon, new LinearLayout.LayoutParams(px(58), px(59)));
        return wrap;
    }

    private FrameLayout switcherIcon(int iconRes, final boolean selected) {
        final FrameLayout box = new FrameLayout(this);
        box.setFocusable(true);
        box.setClickable(true);
        box.setSelected(selected);
        HoloWidgets.setBackground(box, R.attr.holoImageButtonBackground);
        final ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(HoloWidgets.color(this, R.attr.holoText));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(px(38), px(38));
        p.gravity = Gravity.CENTER;
        box.addView(icon, p);
        box.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    setGridFocused(false);
                }
            }
        });
        return box;
    }

    private static int episodeViewId(int index) {
        return EPISODE_VIEW_ID_BASE + index;
    }

    private void configureEpisodeGrid() {
        int count = episodeViews.size();
        for (int i = 0; i < count; i++) {
            final int index = i;
            final View current = episodeViews.get(i);
            current.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (event.getAction() != KeyEvent.ACTION_DOWN) {
                        return false;
                    }
                    int direction = HoloFocus.direction(keyCode);
                    if (direction < 0) {
                        return false;
                    }
                    int target = GridNavigation.moveWithoutRowWrap(index, episodeViews.size(),
                            DetailState.episodeColumns(episodeViewMode, episodeViews.size(), EPISODE_COLUMNS),
                            direction);
                    View destination = v;
                    if (target >= 0) {
                        destination = episodeViews.get(target);
                    } else if (direction == GridNavigation.UP) {
                        destination = playPill;
                    } else if (direction == GridNavigation.DOWN) {
                        destination = firstCastView;
                    }
                    return HoloFocus.requestFocus(destination);
                }
            });
        }
    }

    private void configureEpisodeFocus() {
        View activeView = findViewById(episodeViewMode == 1
                ? R.id.detail_view_cards : R.id.detail_view_list);
        configureActionFocus(activeView);
        View cardView = findViewById(R.id.detail_view_cards);
        View listView = findViewById(R.id.detail_view_list);
        if (cardView != null) {
            cardView.setNextFocusLeftId(HoloFocus.focusId(watchButton, cardView));
            cardView.setNextFocusRightId(HoloFocus.focusId(listView, cardView));
            cardView.setNextFocusDownId(HoloFocus.focusId(firstEpisodeView, cardView));
        }
        if (listView != null) {
            listView.setNextFocusLeftId(HoloFocus.focusId(cardView, listView));
            listView.setNextFocusDownId(HoloFocus.focusId(firstEpisodeView, listView));
        }
        if (firstEpisodeView != null) {
            firstEpisodeView.setNextFocusUpId(HoloFocus.focusId(playPill, firstEpisodeView));
        }
    }

    private void configureActionFocus(View activeView) {
        activeView = HoloFocus.isFocusTarget(activeView) ? activeView : null;
        boolean favoriteAvailable = HoloFocus.isFocusTarget(collectButton);
        boolean watchedAvailable = HoloFocus.isFocusTarget(watchButton);
        View first = favoriteAvailable ? collectButton
                : watchedAvailable ? watchButton : activeView;
        View last = watchedAvailable ? watchButton
                : favoriteAvailable ? collectButton : activeView;

        playPill.setNextFocusRightId(HoloFocus.focusId(first, playPill));
        playPill.setNextFocusDownId(HoloFocus.focusId(firstEpisodeView, playPill));
        if (favoriteAvailable) {
            collectButton.setNextFocusLeftId(HoloFocus.focusId(playPill, collectButton));
            collectButton.setNextFocusRightId(HoloFocus.focusId(
                    watchedAvailable ? watchButton : activeView, collectButton));
            collectButton.setNextFocusDownId(HoloFocus.focusId(firstEpisodeView, collectButton));
        }
        if (watchedAvailable) {
            watchButton.setNextFocusLeftId(HoloFocus.focusId(
                    favoriteAvailable ? collectButton : playPill, watchButton));
            watchButton.setNextFocusRightId(HoloFocus.focusId(activeView, watchButton));
            watchButton.setNextFocusDownId(HoloFocus.focusId(firstEpisodeView, watchButton));
        }
        if (activeView != null) {
            activeView.setNextFocusLeftId(HoloFocus.focusId(last != null ? last : playPill, activeView));
            activeView.setNextFocusDownId(HoloFocus.focusId(firstEpisodeView, activeView));
        }
    }

    private void renderEpisodeNumbers(LinearLayout area) {
        LinearLayout row = null;
        for (int i = 0; i < episodes.size(); i++) {
            final MediaItem ep = episodes.get(i);
            int number = DetailState.episodeNumber(ep, i);
            if (i % EPISODE_COLUMNS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                area.addView(row, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, i == 0 ? 0 : px(EP_BTN_GAP)));
            }
            final TextView b = text(String.valueOf(number), 30, true, false);
            b.setId(episodeViewId(i));
            episodeViews.add(b);
            b.setGravity(Gravity.CENTER);
            b.setFocusable(true);
            b.setClickable(true);
            HoloWidgets.setBackground(b, R.attr.holoCardBackground);
            b.setTextColor(HoloWidgets.color(this, R.attr.holoText));
            b.setSelected(number == currentEpNumber);
            b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    setGridFocused(hasFocus);
                    if (hasFocus) {
                        ensureVisible(v);
                    }
                }
            });
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    openEpisode(ep);
                }
            });
            if (i == 0) {
                firstEpisodeView = b;
            }
            row.addView(b, lp(px(EP_BTN_W), px(EP_BTN_H), i % EPISODE_COLUMNS == 0 ? 0 : px(EP_BTN_GAP), 0));
        }
    }

    private void refreshEpisodeSelection() {
        for (int i = 0; i < episodeViews.size() && i < episodes.size(); i++) {
            MediaItem episode = episodes.get(i);
            int number = DetailState.episodeNumber(episode, i);
            episodeViews.get(i).setSelected(number == currentEpNumber);
        }
    }

    private void renderEpisodeCards(LinearLayout area) {
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        area.addView(hs, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(row);

        for (int i = 0; i < episodes.size(); i++) {
            row.addView(buildEpisodeCard(episodes.get(i), i),
                    lp(px(EP_CARD_W), ViewGroup.LayoutParams.WRAP_CONTENT,
                            i == 0 ? 0 : px(EP_CARD_GAP), 0));
        }
    }

    private View buildEpisodeCard(final MediaItem ep, int index) {
        final LinearLayout card = new LinearLayout(this);
        card.setId(episodeViewId(index));
        int number = DetailState.episodeNumber(ep, index);
        card.setSelected(number == currentEpNumber);
        episodeViews.add(card);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setClipChildren(false);
        HoloWidgets.setBackground(card, R.attr.holoCardBackground);

        RoundedClipLayout clip = new RoundedClipLayout(this, px(8));
        ImageView still = new ImageView(this);
        still.setScaleType(ImageView.ScaleType.CENTER_CROP);
        clip.addView(still, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (ep.posterPath != null && ep.posterPath.length() > 0) {
            imageLoader.load(api.imageUrl(cfg, ep.posterPath, 600), still, api.authorizationHeader(cfg));
        }
        card.addView(clip, new LinearLayout.LayoutParams(px(EP_CARD_W), px(EP_CARD_IMG_H)));

        String quality = qualityLabel(ep);
        if (quality.length() > 0) {
            TextView badge = HoloWidgets.badge(this, quality);
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bp.gravity = Gravity.RIGHT | Gravity.BOTTOM;
            bp.rightMargin = px(12);
            bp.bottomMargin = px(12);
            clip.addView(badge, bp);
        }
        if (ep.progressPercent > 0) {
            FrameLayout bar = new FrameLayout(this);
            HoloWidgets.setBackground(bar, R.attr.holoInputBackground);
            View fill = new View(this);
            fill.setBackgroundResource(R.drawable.holo_progress);
            int fillWidth = Math.round(px(EP_CARD_W - 32) * Math.min(100, ep.progressPercent) / 100f);
            bar.addView(fill, new FrameLayout.LayoutParams(fillWidth,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, px(6));
            bp.gravity = Gravity.BOTTOM;
            bp.leftMargin = px(16);
            bp.rightMargin = px(16);
            bp.bottomMargin = px(12);
            clip.addView(bar, bp);
        }

        String name = ep.title == null ? "" : ep.title.trim();
        if (name.equals(item.title) || name.equals(item.showTitle)) {
            name = "";
        }
        String title = name.length() > 0 ? number + "." + name : "第 " + number + " 集";
        card.addView(text(title, 32, true, false), lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(12)));
        if (ep.overview != null && ep.overview.length() > 0) {
            TextView desc = text(ep.overview, 26, false, false);
            desc.setMaxLines(2);
            desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.addView(desc, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(6)));
        }

        card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                setGridFocused(hasFocus);
                if (hasFocus) {
                    ensureVisible(card);
                }
            }
        });
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openEpisode(ep);
            }
        });
        if (index == 0) {
            firstEpisodeView = card;
        }
        return card;
    }

    // ---------------- 电影：字幕 / 音频 ----------------

    private void loadMovieContent() {
        body.removeAllViews();
        selectorRow = new LinearLayout(this);
        selectorRow.setOrientation(LinearLayout.HORIZONTAL);
        selectorRow.setVisibility(View.GONE);
        body.addView(selectorRow, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(52)));

        final LinearLayout subtitleBlock = buildDropdown("字幕", true);
        selectorRow.addView(subtitleBlock, lp(px(DROPDOWN_W),
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
        final LinearLayout audioBlock = buildDropdown("音频", false);
        selectorRow.addView(audioBlock, lp(px(DROPDOWN_W),
                ViewGroup.LayoutParams.WRAP_CONTENT, px(80), 0));

        new Thread(new Runnable() {
            public void run() {
                List<SubtitleTrack> subs = new ArrayList<SubtitleTrack>();
                List<AudioTrack> audios = new ArrayList<AudioTrack>();
                try {
                    subs = api.listSubtitles(cfg, item);
                } catch (Throwable t) {
                    L.w("DetailActivity", "字幕轨读取失败：" + t.getMessage());
                }
                try {
                    audios = api.listAudioTracks(cfg, item);
                } catch (Throwable t) {
                    L.w("DetailActivity", "音频轨读取失败：" + t.getMessage());
                }
                final List<SubtitleTrack> subsFinal = subs;
                final List<AudioTrack> audiosFinal = audios;
                runOnUiThread(new Runnable() {
                    public void run() {
                        subTracks = subsFinal;
                        audioTracks = audiosFinal;
                        subtitleBlock.setVisibility(subTracks.isEmpty() ? View.GONE : View.VISIBLE);
                        audioBlock.setVisibility(audioTracks.isEmpty() ? View.GONE : View.VISIBLE);
                        selectorRow.setVisibility(subTracks.isEmpty() && audioTracks.isEmpty()
                                ? View.GONE : View.VISIBLE);
                        refreshSubtitleValue();
                        refreshAudioValue();
                        if (!subTracks.isEmpty()) {
                            playPill.setNextFocusDownId(subtitleBlock.getId());
                        } else if (!audioTracks.isEmpty()) {
                            playPill.setNextFocusDownId(audioBlock.getId());
                        }
                        appendCastSection();
                    }
                });
            }
        }, "fntv-tracks").start();
    }

    private LinearLayout buildDropdown(String labelText, final boolean subtitle) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setId(subtitle ? R.id.detail_subtitle_dropdown : R.id.detail_audio_dropdown);
        block.addView(text(labelText, 36, false, false));

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setFocusable(true);
        box.setClickable(true);
        box.setPadding(px(24), 0, px(24), 0);
        HoloWidgets.setBackground(box, R.attr.holoInputBackground);
        final TextView value = text(subtitle ? "关闭" : "", 36, true, false);
        box.addView(value, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = text("▾", 36, false, false);
        arrow.setGravity(Gravity.CENTER);
        box.addView(arrow, new LinearLayout.LayoutParams(px(36), px(37)));
        if (subtitle) {
            subValue = value;
        } else {
            audioValue = value;
        }
        box.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    setGridFocused(false);
                }
            }
        });
        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showTrackDialog(subtitle);
            }
        });
        block.addView(box, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                px(DROPDOWN_H), 0, px(20)));
        return block;
    }

    private void refreshSubtitleValue() {
        if (subValue == null) {
            return;
        }
        int chosenIndex = DetailState.subtitleDialogIndex(subTracks, item.subtitleGuid) - 1;
        if (chosenIndex >= 0) {
            SubtitleTrack chosen = subTracks.get(chosenIndex);
            subValue.setText(chipName(chosen.title, chosen.language));
        } else {
            subValue.setText("关闭");
        }
    }

    private void refreshAudioValue() {
        if (audioValue == null) {
            return;
        }
        int chosenIndex = DetailState.audioTrackIndex(audioTracks, item.audioGuid);
        AudioTrack chosen = chosenIndex >= 0 ? audioTracks.get(chosenIndex) : null;
        audioValue.setText(chosen == null ? "" : chipName(chosen.title, chosen.language));
    }

    /** 下拉框收起态显示语言名：官方字幕轨标题「简体中文.SH」在收起态显示为「中文」。 */
    private static String chipName(String title, String language) {
        String lang = language == null ? "" : language.toLowerCase(Locale.US);
        if (lang.equals("chi") || lang.equals("zho") || lang.equals("zh")) {
            return "中文";
        }
        if (lang.equals("jpn") || lang.equals("ja")) {
            return "日语";
        }
        if (lang.equals("eng") || lang.equals("en")) {
            return "英语";
        }
        return trackName(title, language);
    }

    private static String trackName(String title, String language) {
        if (title != null && title.length() > 0) {
            return title;
        }
        if ("chi".equals(language) || "zho".equals(language)) {
            return "中文";
        }
        if ("jpn".equals(language)) {
            return "日语";
        }
        if ("eng".equals(language)) {
            return "英语";
        }
        return language == null ? "" : language;
    }

    private void showTrackDialog(final boolean subtitle) {
        List<String> labels = new ArrayList<String>();
        if (subtitle) {
            labels.add("关闭");
            for (int i = 0; i < subTracks.size(); i++) {
                labels.add(trackName(subTracks.get(i).title, subTracks.get(i).language));
            }
        } else {
            for (int i = 0; i < audioTracks.size(); i++) {
                labels.add(trackName(audioTracks.get(i).title, audioTracks.get(i).language));
            }
        }
        if (labels.isEmpty()) {
            return;
        }
        final AlertDialog dialog = new AlertDialog.Builder(UiScale.dialogContext(this))
                .setTitle(subtitle ? "字幕" : "音频")
                .setNegativeButton(R.string.cancel, null)
                .create();
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        int selectedIndex = subtitle
                ? DetailState.subtitleDialogIndex(subTracks, item.subtitleGuid)
                : DetailState.audioTrackIndex(audioTracks, item.audioGuid);
        final int selectedFocusIndex = selectedIndex;
        for (int i = 0; i < labels.size(); i++) {
            final int index = i;
            final TextView option = text(labels.get(i), 36, true, false);
            option.setFocusable(true);
            option.setClickable(true);
            option.setSelected(index == selectedIndex);
            option.setPadding(px(32), px(24), px(32), px(24));
            HoloWidgets.setBackground(option, R.attr.holoRowBackground);
            option.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (subtitle) {
                        if (index == 0) {
                            item.subtitleGuid = "";
                        } else {
                            item.subtitleGuid = subTracks.get(index - 1).guid;
                        }
                        refreshSubtitleValue();
                    } else {
                        item.audioGuid = audioTracks.get(index).guid;
                        refreshAudioValue();
                    }
                    v.setSelected(true);
                    dialog.dismiss();
                }
            });
            options.addView(option, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, px(112)));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(options, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog.setView(scroll);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            public void onShow(DialogInterface ignored) {
                UiScale.wrapDialog(dialog);
                options.getChildAt(selectedFocusIndex >= 0 ? selectedFocusIndex : 0).requestFocus();
            }
        });
        dialog.show();
    }

    // ---------------- 状态与跳转 ----------------

    @Override
    protected void onResume() {
        super.onResume();
        if (isSeason()) {
            currentEpNumber = DetailState.currentEpisodeNumber(episodes, currentEpisode);
        }
        refreshEpisodeSelection();
        refreshFavoriteFromServer();
        refreshWatchedFromServer();
        refreshCollectIcon();
        refreshWatchIcon();
    }

    private void refreshFavoriteFromServer() {
        if (isLive()) {
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                try {
                    final boolean fav = api.isFavorite(cfg, item.guid);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (item.favorite != fav) {
                                item.favorite = fav;
                                refreshCollectIcon();
                            }
                        }
                    });
                } catch (Throwable ignored) {
                    // 读回失败就保留列表快照，不打扰用户
                }
            }
        }, "fntv-favorite").start();
    }

    /** 网页端或其他设备改过已看状态后，回到详情页要看到最新值。 */
    private void refreshWatchedFromServer() {
        if (isLive()) {
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                try {
                    final boolean seen = api.isWatched(cfg, item.guid);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (item.watched != seen) {
                                item.watched = seen;
                                watchedChanged = true;
                                refreshWatchIcon();
                            }
                        }
                    });
                } catch (Throwable ignored) {
                    // 读回失败就保留列表快照，不打扰用户
                }
            }
        }, "fntv-watched-read").start();
    }

    private void toggleFavorite() {
        final boolean target = !item.favorite;
        collectButton.setEnabled(false);
        new Thread(new Runnable() {
            public void run() {
                try {
                    api.setFavorite(cfg, item.guid, target);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            item.favorite = target;
                            favoriteChanged = true;
                            collectButton.setEnabled(true);
                            refreshCollectIcon();
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            collectButton.setEnabled(true);
                            Ui.toast(DetailActivity.this, "收藏失败：" + t.getMessage());
                        }
                    });
                }
            }
        }, "fntv-favorite-set").start();
    }

    private void toggleWatched() {
        final boolean target = !item.watched;
        watchButton.setEnabled(false);
        new Thread(new Runnable() {
            public void run() {
                try {
                    api.setWatched(cfg, item.guid, target);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            item.watched = target;
                            watchedChanged = true;
                            watchButton.setEnabled(true);
                            refreshWatchIcon();
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            watchButton.setEnabled(true);
                            Ui.toast(DetailActivity.this, "标记失败：" + t.getMessage());
                        }
                    });
                }
            }
        }, "fntv-watched-set").start();
    }

    private void playMain() {
        long now = System.currentTimeMillis();
        if (now - lastOpenAt < 500L) {
            return;
        }
        lastOpenAt = now;
        if (isSeason() || isTv()) {
            if (currentEpisode != null) {
                openPlayer(currentEpisode);
            } else {
                Ui.toast(this, "暂无可播放的集");
            }
            return;
        }
        openPlayer(item);
    }

    private void openEpisode(MediaItem ep) {
        currentEpisode = ep;
        currentEpNumber = DetailState.currentEpisodeNumber(episodes, ep);
        refreshEpisodeSelection();
        updatePlayLabel();
        openPlayer(ep);
    }

    private void openPlayer(MediaItem target) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("item", com.juying.medianest.core.util.Json.stringify(target.toJson()));
        startActivity(i);
    }

    private void openDetail(MediaItem target) {
        Intent i = new Intent(this, DetailActivity.class);
        i.putExtra("item", com.juying.medianest.core.util.Json.stringify(target.toJson()));
        startActivity(i);
    }

    // ---------------- 演职人员（官方 item_actor 横向行） ----------------

    /**
     * 官方详情页底部「演职人员」：标题 32sp + 横向可滚动头像行。
     * item_actor 规格：200 宽、200×200 正圆头像（1px 白边）、姓名 28sp、角色 24sp。
     */
    private void appendCastSection() {
        if (isLive() || item == null || item.guid == null || item.guid.length() == 0) {
            return;
        }
        firstCastView = null;
        castViews.clear();
        final LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setVisibility(View.GONE);
        body.addView(section, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(56)));
        section.addView(text("演职人员", 32, false, false), lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));

        final String itemGuid = item.guid;
        new Thread(new Runnable() {
            public void run() {
                List<Person> people = new ArrayList<Person>();
                try {
                    people = api.listPersons(cfg, itemGuid);
                } catch (Throwable t) {
                    L.w("DetailActivity", "演职人员读取失败：" + t.getMessage());
                }
                final List<Person> peopleFinal = people;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (peopleFinal.isEmpty() || isFinishing() || section.getParent() == null) {
                            return;
                        }
                        fillCastSection(section, peopleFinal);
                        section.setVisibility(View.VISIBLE);
                        configureCastFocus();
                    }
                });
            }
        }, "fntv-persons").start();
    }

    private void fillCastSection(LinearLayout section, List<Person> people) {
        android.widget.HorizontalScrollView scroll =
                new android.widget.HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        scroll.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        section.addView(scroll, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(24)));
        for (int i = 0; i < people.size(); i++) {
            row.addView(buildPersonCard(people.get(i), i), lp(px(200),
                    ViewGroup.LayoutParams.WRAP_CONTENT, i == 0 ? 0 : px(24), 0));
        }
    }

    private void configureCastFocus() {
        for (int i = 0; i < castViews.size(); i++) {
            View current = castViews.get(i);
            View left = i > 0 ? castViews.get(i - 1) : current;
            View right = i + 1 < castViews.size() ? castViews.get(i + 1) : current;
            View up = firstEpisodeView != null ? firstEpisodeView : current;
            current.setNextFocusLeftId(HoloFocus.focusId(left, current));
            current.setNextFocusRightId(HoloFocus.focusId(right, current));
            current.setNextFocusUpId(HoloFocus.focusId(up, current));
            current.setNextFocusDownId(HoloFocus.focusId(current, current));
        }
    }

    private View buildPersonCard(final Person p, final int index) {
        final LinearLayout card = new LinearLayout(this);
        card.setId(CAST_VIEW_ID_BASE + index);
        castViews.add(card);
        if (index == 0) {
            firstCastView = card;
        }
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        HoloWidgets.setBackground(card, R.attr.holoCardBackground);

        final CircleClipImageView avatar = new CircleClipImageView(this);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setImageResource(R.drawable.default_img_person);
        if (p.profilePath != null && p.profilePath.length() > 0) {
            imageLoader.load(api.imageUrl(cfg, p.profilePath, 200), avatar, api.authorizationHeader(cfg));
        }
        card.addView(avatar, new LinearLayout.LayoutParams(px(200), px(200)));

        TextView name = text(p.name == null ? "" : p.name, 28, true, false);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(name, lp(px(200), ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(20)));

        TextView role = text(p.role == null ? "" : p.role, 24, false, false);
        role.setGravity(Gravity.CENTER);
        role.setSingleLine(true);
        role.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(role, lp(px(200), ViewGroup.LayoutParams.WRAP_CONTENT, 0, px(4)));

        card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    setGridFocused(false);
                    ensureVisible(card);
                }
            }
        });
        card.setOnKeyListener(new View.OnKeyListener() {
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (event.getAction() != KeyEvent.ACTION_DOWN) {
                    return false;
                }
                int direction = HoloFocus.direction(keyCode);
                if (direction < 0) {
                    return false;
                }
                View target = v;
                if (direction == GridNavigation.LEFT) {
                    target = index > 0 ? castViews.get(index - 1) : v;
                } else if (direction == GridNavigation.RIGHT) {
                    target = index + 1 < castViews.size() ? castViews.get(index + 1) : v;
                } else if (direction == GridNavigation.UP) {
                    target = firstEpisodeView;
                }
                return HoloFocus.requestFocus(target);
            }
        });
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                PersonDetailActivity.start(DetailActivity.this, p);
            }
        });
        return card;
    }

    // ---------------- 焦点辅助 ----------------

    private void setGridFocused(boolean focused) {
        gridFocused = focused;
    }

    private void ensureVisible(View v) {
        v.post(new Runnable() {
            public void run() {
                View target = v;
                int[] a = new int[2];
                target.getLocationOnScreen(a);
                int[] b = new int[2];
                scroll.getLocationOnScreen(b);
                int sTop = b[1];
                int sBottom = b[1] + scroll.getHeight();
                int top = a[1];
                int bottom = top + target.getHeight();
                int delta = 0;
                if (bottom > sBottom - px(40)) {
                    delta = bottom - sBottom + px(140);
                } else if (top < sTop + px(100)) {
                    delta = top - sTop - px(140);
                }
                if (delta != 0) {
                    scroll.smoothScrollBy(0, delta);
                }
            }
        });
    }
}
