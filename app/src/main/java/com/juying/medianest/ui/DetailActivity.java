package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;
import com.juying.medianest.core.util.L;

import android.app.ActionBar;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.juying.medianest.core.model.AudioTrack;
import com.juying.medianest.ui.ImageLoader;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.util.Json;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.policy.QualityBadges;
import com.juying.medianest.core.policy.ViewRules;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.core.model.SubtitleTrack;
import com.juying.medianest.domain.usecase.MediaUseCases;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 详情页：平台 ScrollView/Button/GridView 呈现，保留原有数据加载、选集与播放流程。
 *
 * <p>minSdk=16：使用 BaseAdapter 与 LayoutInflater，不引入 RecyclerView 或其他新依赖。
 */
public final class DetailActivity extends PlatformActivity {

    private ConfigRepository store;
    private ConfigCodec.ConfigBundle bundle;
    private ServerConfig cfg;
    private MediaUseCases api;
    private ImageLoader imageLoader;
    private MediaItem item;

    private ScrollView scroll;
    private FrameLayout backdropLayer;
    private ImageView backdropView;
    private ImageView logo;
    private ImageView posterView;
    private TextView titleText;
    private TextView subtitleText;
    private LinearLayout metaRow;
    private LinearLayout badgeRow;
    private TextView overview;
    private LinearLayout progressRow;
    private TextView progressLabel;

    private Button playButton;
    private Button collectButton;
    private Button watchButton;
    private Button subValue;
    private Button audioValue;
    private GridView episodeGrid;

    private List<SubtitleTrack> subTracks = new ArrayList<SubtitleTrack>();
    private List<AudioTrack> audioTracks = new ArrayList<AudioTrack>();

    private List<MediaItem> seasons = new ArrayList<MediaItem>();
    private List<MediaItem> episodes = new ArrayList<MediaItem>();
    private MediaItem currentEpisode;
    private int currentEpNumber = 0;
    private int episodeViewMode = 0;
    /** 选集按钮表格每行集数：15 集换行。 */
    private static final int EPISODE_BUTTON_COLUMNS = 15;
    private int activatedBackgroundRes = 0;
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
        playButton.post(new Runnable() {
            public void run() {
                playButton.requestFocus();
            }
        });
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

    private int px(int designPx) {
        return Math.round((designPx / 2f) * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int designSp, boolean primary, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextAppearance(this, primary
                ? android.R.style.TextAppearance_Holo_Large
                : android.R.style.TextAppearance_Holo_Medium);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, designSp / 2f);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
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

    // ---------------- 骨架 ----------------

    private void buildUi() {
        setContentView(R.layout.activity_detail_native);
        scroll = (ScrollView) findViewById(R.id.detail_scroll);
        backdropLayer = (FrameLayout) findViewById(R.id.detail_backdrop_layer);
        backdropView = (ImageView) findViewById(R.id.detail_backdrop);
        findViewById(R.id.detail_scrim).setBackgroundColor(
                ThemePrefs.get(this) == ThemeChoice.LIGHT ? 0xB3FFFFFF : 0xB3000000);
        logo = (ImageView) findViewById(R.id.detail_logo);
        posterView = (ImageView) findViewById(R.id.detail_poster);
        titleText = (TextView) findViewById(R.id.detail_title);
        subtitleText = (TextView) findViewById(R.id.detail_subtitle);
        metaRow = (LinearLayout) findViewById(R.id.detail_meta);
        badgeRow = (LinearLayout) findViewById(R.id.detail_badges);
        overview = (TextView) findViewById(R.id.detail_overview);
        progressRow = (LinearLayout) findViewById(R.id.detail_progress_row);
        progressLabel = (TextView) findViewById(R.id.detail_progress_label);
        playButton = (Button) findViewById(R.id.detail_play);
        collectButton = (Button) findViewById(R.id.detail_favorite);
        watchButton = (Button) findViewById(R.id.detail_watched);
        subValue = (Button) findViewById(R.id.detail_subtitle_dropdown);
        audioValue = (Button) findViewById(R.id.detail_audio_dropdown);
        episodeGrid = (GridView) findViewById(R.id.detail_episodes);
        episodeGrid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (parent.getAdapter() instanceof EpisodeAdapter
                        || parent.getAdapter() instanceof EpisodeButtonAdapter) {
                    openEpisode((MediaItem) parent.getAdapter().getItem(position));
                } else if (parent.getAdapter() instanceof SeasonAdapter) {
                    openDetail((MediaItem) parent.getAdapter().getItem(position));
                }
            }
        });
        episodeGrid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                revealGridSelection(episodeGrid);
            }
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        enableActionBar(true);

        playButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { playMain(); }
        });
        collectButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggleFavorite(); }
        });
        watchButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggleWatched(); }
        });
        subValue.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showTrackDialog(true); }
        });
        audioValue.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showTrackDialog(false); }
        });
        findViewById(R.id.detail_view_cards).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { episodeViewMode = 0; renderEpisodeCards(episodes); }
        });
        findViewById(R.id.detail_view_list).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { episodeViewMode = 1; renderEpisodeCards(episodes); }
        });
        overview.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new AlertDialog.Builder(DetailActivity.this)
                        .setTitle(R.string.detail_overview)
                        .setMessage(item.overview == null || item.overview.length() == 0
                                ? "暂无简介" : item.overview)
                        .setPositiveButton(R.string.close, null)
                        .show();
            }
        });

        progressRow.setVisibility(View.GONE);
        findViewById(R.id.detail_subtitle_label).setVisibility(View.GONE);
        subValue.setVisibility(View.GONE);
        findViewById(R.id.detail_audio_label).setVisibility(View.GONE);
        audioValue.setVisibility(View.GONE);
        findViewById(R.id.detail_view_cards).setVisibility(View.GONE);
        findViewById(R.id.detail_view_list).setVisibility(View.GONE);
        findViewById(R.id.detail_episode_header).setVisibility(View.GONE);
        episodeGrid.setVisibility(View.GONE);
        collectButton.setVisibility(isLive() ? View.GONE : View.VISIBLE);
        watchButton.setVisibility(isLive() ? View.GONE : View.VISIBLE);
    }

    // ---------------- 按钮与头部内容 ----------------

    private void refreshCollectIcon() {
        if (collectButton == null) {
            return;
        }
        collectButton.setText(item.favorite ? "已收藏" : "收藏");
    }

    private void refreshWatchIcon() {
        if (watchButton == null) {
            return;
        }
        watchButton.setText(item.watched ? "已看" : "标记已看");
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
        playButton.setText(label);
    }

    private void applyHeader() {
        if (isSeason()) {
            posterView.setVisibility(View.VISIBLE);
            String show = item.showTitle.length() > 0 ? item.showTitle : item.displayTitle();
            boolean hasLogo = item.logoPath != null && item.logoPath.length() > 0;
            logo.setVisibility(hasLogo ? View.VISIBLE : View.GONE);
            titleText.setVisibility(hasLogo ? View.GONE : View.VISIBLE);
            titleText.setText(show);
            String seasonName = item.title != null && !item.title.equals(show) ? item.title : "";
            subtitleText.setText(seasonName);
            subtitleText.setVisibility(seasonName.length() > 0 ? View.VISIBLE : View.GONE);
        } else {
            posterView.setVisibility(View.GONE);
            boolean hasLogo = item.logoPath != null && item.logoPath.length() > 0;
            logo.setVisibility(hasLogo ? View.VISIBLE : View.GONE);
            titleText.setVisibility(hasLogo ? View.GONE : View.VISIBLE);
            titleText.setText(item.displayTitle());
            subtitleText.setVisibility(View.GONE);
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
            metaRow.addView(score);
            TextView fen = text("分", 36, false, false);
            metaRow.addView(fen, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, px(2), 0));
            first = false;
        }
        if (isSeason()) {
            addMetaSeparator(first);
            addMetaText(first, yearText(), true);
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
            if (item.genres.size() > shown) {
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
        badgeRow.removeAllViews();
        badgeRow.setVisibility(isSeason() ? View.GONE : View.VISIBLE);
        if (isSeason()) {
            return;
        }
        ImageView typeIcon = new ImageView(this);
        typeIcon.setImageResource(mediaTypeIcon());
        typeIcon.setColorFilter(HoloTheme.iconColor(), PorterDuff.Mode.SRC_IN);
        badgeRow.addView(typeIcon, lp(px(32), px(32), 0, 0));
        if (isMovie()) {
            List<String> resolutions = QualityBadges.from(item.resolutions);
            for (int i = 0; i < resolutions.size(); i++) {
                addBadge(resolutions.get(i), QualityBadges.inverted(resolutions.get(i)), false);
            }
            for (int i = 0; i < item.colorRanges.size() && i < 1; i++) {
                addBadge(item.colorRanges.get(i), false, false);
            }
            for (int i = 0; i < item.audioTypes.size() && i < 2; i++) {
                addAudioBadge(item.audioTypes.get(i), false);
            }
        }
        if (item.libraryName != null && item.libraryName.length() > 0) {
            if (isMovie() && badgeRow.getChildCount() > 1) {
                badgeRow.addView(text("/", 32, false, false), lp(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        px(16), 0));
            }
            badgeRow.addView(text(item.libraryName, 36, true, false), lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    px(12), 0));
        }
    }

    private int mediaTypeIcon() {
        if (isLive()) {
            return R.drawable.ic_media_live;
        }
        if (isTv()) {
            return R.drawable.ic_media_series;
        }
        return R.drawable.ic_media_movie;
    }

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
        TextView b = Ui.qualityBadge(this, label);
        b.setGravity(Gravity.CENTER);
        b.setPadding(px(8), 0, px(8), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, px(40));
        if (!first) {
            p.leftMargin = px(16);
        }
        badgeRow.addView(b, p);
    }

    private void renderProgress() {
        if (item.durationSeconds <= 0) {
            progressRow.setVisibility(View.GONE);
            return;
        }
        progressRow.setVisibility(View.VISIBLE);
        ProgressBar bar = (ProgressBar) findViewById(R.id.detail_progress);
        bar.setMax(1000);
        int progress = (int) Math.max(0, Math.min(1000,
                item.resumeSeconds * 1000L / item.durationSeconds));
        bar.setProgress(progress);
        progressLabel.setText(durationText(item.resumeSeconds) + " / "
                + durationText((int) item.durationSeconds));
    }

    private static String durationText(int seconds) {
        int hours = seconds / 3600;
        int minutes = (seconds % 3600) / 60;
        if (hours > 0) {
            return hours + " 小时 " + minutes + " 分钟";
        }
        return minutes + " 分钟";
    }

    // ---------------- 图片 ----------------

    private void loadImages() {
        int logoOutlineColor = ThemePrefs.get(this) == ThemeChoice.LIGHT
                ? 0xFF000000 : 0xFFFFFFFF;
        if (item.backdropPath != null && item.backdropPath.length() > 0) {
            backdropLayer.setVisibility(View.VISIBLE);
            imageLoader.load(api.imageUrl(cfg, item.backdropPath, 1280), backdropView,
                    api.authorizationHeader(cfg));
        } else {
            backdropLayer.setVisibility(View.GONE);
            imageLoader.clear(backdropView);
        }
        if (isSeason()) {
            if (item.posterPath != null && item.posterPath.length() > 0) {
                imageLoader.load(api.imageUrl(cfg, item.posterPath, 500), posterView,
                        api.authorizationHeader(cfg));
            }
            if (item.logoPath != null && item.logoPath.length() > 0) {
                imageLoader.loadLogo(api.imageUrl(cfg, item.logoPath, 0), logo,
                        api.authorizationHeader(cfg), logoOutlineColor);
            }
            return;
        }
        if (item.logoPath != null && item.logoPath.length() > 0) {
            imageLoader.loadLogo(api.imageUrl(cfg, item.logoPath, 0), logo,
                    api.authorizationHeader(cfg), logoOutlineColor);
        }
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
                        if (isFinishing()) {
                            return;
                        }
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

    // ---------------- 剧集：季网格 ----------------

    private void loadTvContent() {
        final TextView label = (TextView) findViewById(R.id.detail_episode_header);
        label.setVisibility(View.VISIBLE);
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
                        if (isFinishing()) {
                            return;
                        }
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
        TextView label = (TextView) findViewById(R.id.detail_episode_header);
        label.setVisibility(View.VISIBLE);
        label.setText(item.seasonCount > 0
                ? getString(R.string.seasons_label, item.seasonCount) : "");
        int columns = ViewRules.columnsFor(gridContentWidthDp(episodeGrid),
                ViewRules.VIEW_VERTICAL);
        episodeGrid.setNumColumns(columns);
        episodeGrid.setColumnWidth(getResources().getDimensionPixelSize(R.dimen.native_card_w));
        episodeGrid.setStretchMode(GridView.NO_STRETCH);
        episodeGrid.setChoiceMode(GridView.CHOICE_MODE_NONE);
        episodeGrid.setAdapter(new SeasonAdapter(seasons));
        episodeGrid.setVisibility(View.VISIBLE);
        configureGridHeight(episodeGrid, columns);
    }

    /** 网格内容区可用宽度（dp）：优先原生测量宽度，首帧退回屏幕宽度减去页面留白。 */
    private int gridContentWidthDp(GridView grid) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int width = grid.getWidth();
        if (width <= 0) {
            width = dm.widthPixels
                    - 2 * getResources().getDimensionPixelSize(R.dimen.native_page_padding);
        }
        return Math.max(0, Math.round(width / dm.density));
    }

    // ---------------- 季：选集 ----------------

    private void loadSeasonContent() {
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
                        if (isFinishing()) {
                            return;
                        }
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
        TextView header = (TextView) findViewById(R.id.detail_episode_header);
        header.setVisibility(View.VISIBLE);
        header.setText("选集");
        findViewById(R.id.detail_view_cards).setVisibility(View.VISIBLE);
        findViewById(R.id.detail_view_list).setVisibility(View.VISIBLE);
        episodeGrid.setVisibility(View.VISIBLE);
        renderEpisodeCards(episodes);
    }

    private void renderEpisodeCards(List<MediaItem> values) {
        boolean listMode = episodeViewMode == 1;
        episodeGrid.setNumColumns(listMode ? 1 : EPISODE_BUTTON_COLUMNS);
        episodeGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        episodeGrid.setChoiceMode(GridView.CHOICE_MODE_SINGLE);
        episodeGrid.setAdapter(listMode
                ? new EpisodeAdapter(values)
                : new EpisodeButtonAdapter(values));
        syncEpisodeChoice();
        configureGridHeight(episodeGrid, listMode ? 1 : EPISODE_BUTTON_COLUMNS);
    }

    private void syncEpisodeChoice() {
        if (!(episodeGrid.getAdapter() instanceof EpisodeAdapter)
                && !(episodeGrid.getAdapter() instanceof EpisodeButtonAdapter)) {
            return;
        }
        BaseAdapter adapter = (BaseAdapter) episodeGrid.getAdapter();
        int selected = -1;
        for (int i = 0; i < adapter.getCount(); i++) {
            if (DetailState.episodeNumber((MediaItem) adapter.getItem(i), i) == currentEpNumber) {
                selected = i;
                break;
            }
        }
        if (selected >= 0) {
            episodeGrid.setItemChecked(selected, true);
        } else if (episodeGrid.getCheckedItemPosition() >= 0) {
            episodeGrid.setItemChecked(episodeGrid.getCheckedItemPosition(), false);
        }
        adapter.notifyDataSetChanged();
    }

    /** 网格被撑到整页高后自身无法滚动：选中项移动时由外层 ScrollView 跟随，保证后续集可见。 */
    private void revealGridSelection(GridView grid) {
        if (grid == null || !grid.hasFocus()) {
            return;
        }
        int position = grid.getSelectedItemPosition();
        if (position == AdapterView.INVALID_POSITION) {
            return;
        }
        View selected = grid.getChildAt(position - grid.getFirstVisiblePosition());
        if (selected == null) {
            return;
        }
        Rect rect = new Rect(0, selected.getTop(), grid.getWidth(), selected.getBottom());
        grid.requestRectangleOnScreen(rect, false);
    }

    private void configureGridHeight(final GridView grid, final int columns) {
        final BaseAdapter adapter = (BaseAdapter) grid.getAdapter();
        grid.getViewTreeObserver().addOnGlobalLayoutListener(
                new ViewTreeObserver.OnGlobalLayoutListener() {
                    public void onGlobalLayout() {
                        ViewTreeObserver observer = grid.getViewTreeObserver();
                        if (!observer.isAlive()) {
                            return;
                        }
                        if (grid.getAdapter() != adapter) {
                            observer.removeOnGlobalLayoutListener(this);
                            return;
                        }
                        if (grid.getWidth() <= 0
                                || (grid.getCount() > 0 && grid.getChildCount() == 0)) {
                            return;
                        }
                        observer.removeOnGlobalLayoutListener(this);
                        int count = grid.getCount();
                        int rows = (count + columns - 1) / columns;
                        int rowHeight = count == 0 ? 0 : grid.getChildAt(0).getHeight();
                        int spacing = grid.getVerticalSpacing();
                        int height = rows * rowHeight + Math.max(0, rows - 1) * spacing
                                + grid.getPaddingTop() + grid.getPaddingBottom();
                        ViewGroup.LayoutParams lp = grid.getLayoutParams();
                        lp.height = height;
                        grid.setLayoutParams(lp);
                    }
                });
    }

    /** 选集行格式「第N集:集标题」：只用集标题，不再拼 displayTitle 的剧名副标题。 */
    private String episodeTitleText(MediaItem episode, int number) {
        String title = episode.title == null ? "" : episode.title;
        return title.length() > 0
                ? getString(R.string.episode_title_label, number, title)
                : getString(R.string.episode_label, number);
    }

    /** 查看详情列表：缩略图 + 「第N集:集标题」行。 */
    private final class EpisodeAdapter extends BaseAdapter {
        private final List<MediaItem> items;
        EpisodeAdapter(List<MediaItem> items) {
            this.items = items;
        }
        public int getCount() { return items.size(); }
        public Object getItem(int position) { return items.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView == null
                    ? LayoutInflater.from(DetailActivity.this)
                            .inflate(R.layout.item_episode_list, parent, false)
                    : convertView;
            final MediaItem episode = items.get(position);
            ImageView image = (ImageView) row.findViewById(R.id.ep_image);
            imageLoader.clear(image);
            imageLoader.load(api.imageUrl(cfg, episode.posterPath, 400), image,
                    api.authorizationHeader(cfg));
            int number = DetailState.episodeNumber(episode, position);
            ((TextView) row.findViewById(R.id.ep_title)).setText(episodeTitleText(episode, number));
            TextView rating = (TextView) row.findViewById(R.id.ep_rating);
            rating.setVisibility(episode.voteAverage > 0 ? View.VISIBLE : View.INVISIBLE);
            rating.setText(episode.voteAverage > 0
                    ? String.format(java.util.Locale.US, "%.1f", episode.voteAverage) : "");
            row.setActivated(episodeGrid.isItemChecked(position));
            return row;
        }
    }

    /** Holo Button 背景无 activated 态：解析主题的 activatedBackgroundIndicator 供当前集着色。 */
    private int activatedBackgroundIndicator() {
        if (activatedBackgroundRes == 0) {
            TypedValue value = new TypedValue();
            getTheme().resolveAttribute(
                    android.R.attr.activatedBackgroundIndicator, value, true);
            activatedBackgroundRes = value.resourceId;
        }
        return activatedBackgroundRes;
    }

    /** 选集按钮表格：每行 15 个纯数字按钮，焦点在按钮上由行内点击直接起播。 */
    private final class EpisodeButtonAdapter extends BaseAdapter {
        private final List<MediaItem> items;
        EpisodeButtonAdapter(List<MediaItem> items) {
            this.items = items;
        }
        public int getCount() { return items.size(); }
        public Object getItem(int position) { return items.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View convertView, ViewGroup parent) {
            Button button = convertView == null
                    ? (Button) LayoutInflater.from(DetailActivity.this)
                            .inflate(R.layout.item_episode_button, parent, false)
                    : (Button) convertView;
            if (button.getTag() == null) {
                button.setTag(button.getBackground());
            }
            final MediaItem episode = items.get(position);
            boolean checked = episodeGrid.isItemChecked(position);
            button.setText(String.valueOf(DetailState.episodeNumber(episode, position)));
            button.setActivated(checked);
            button.setTypeface(null, checked ? Typeface.BOLD : Typeface.NORMAL);
            if (checked) {
                button.setBackgroundResource(activatedBackgroundIndicator());
            } else {
                button.setBackground((Drawable) button.getTag());
            }
            button.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openEpisode(episode); }
            });
            return button;
        }
    }

    private final class SeasonAdapter extends BaseAdapter {
        private final List<MediaItem> items;
        SeasonAdapter(List<MediaItem> items) { this.items = items; }
        public int getCount() { return items.size(); }
        public Object getItem(int position) { return items.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView == null
                    ? LayoutInflater.from(DetailActivity.this).inflate(R.layout.item_media_grid, parent, false)
                    : convertView;
            final MediaItem season = items.get(position);
            ImageView image = (ImageView) row.findViewById(R.id.card_image);
            imageLoader.clear(image);
            imageLoader.load(api.imageUrl(cfg, season.posterPath, 400), image,
                    api.authorizationHeader(cfg));
            String title = season.seasonCount > 0
                    ? getString(R.string.season_label, season.seasonCount) : season.displayTitle();
            ((TextView) row.findViewById(R.id.card_title)).setText(title);
            row.findViewById(R.id.card_subtitle).setVisibility(View.GONE);
            TextView rating = (TextView) row.findViewById(R.id.card_rating);
            rating.setVisibility(season.voteAverage > 0 ? View.VISIBLE : View.INVISIBLE);
            rating.setText(season.voteAverage > 0
                    ? String.format(java.util.Locale.US, "%.1f", season.voteAverage) : "");
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openDetail(season); }
            });
            return row;
        }
    }

    // ---------------- 电影：字幕 / 音频 ----------------

    private void loadMovieContent() {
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
                        if (isFinishing()) {
                            return;
                        }
                        subTracks = subsFinal;
                        audioTracks = audiosFinal;
                        int subtitleVisibility = subTracks.isEmpty() ? View.GONE : View.VISIBLE;
                        int audioVisibility = audioTracks.isEmpty() ? View.GONE : View.VISIBLE;
                        findViewById(R.id.detail_subtitle_label).setVisibility(subtitleVisibility);
                        subValue.setVisibility(subtitleVisibility);
                        findViewById(R.id.detail_audio_label).setVisibility(audioVisibility);
                        audioValue.setVisibility(audioVisibility);
                        refreshSubtitleValue();
                        refreshAudioValue();
                    }
                });
            }
        }, "fntv-tracks").start();
    }

    private void refreshSubtitleValue() {
        int chosenIndex = DetailState.subtitleDialogIndex(
                subTracks, item.subtitleGuid, item.subtitleSelectionExplicit) - 1;
        if (chosenIndex >= 0) {
            SubtitleTrack chosen = subTracks.get(chosenIndex);
            subValue.setText(chipName(chosen.title, chosen.language));
        } else {
            subValue.setText("关闭");
        }
    }

    private void refreshAudioValue() {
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
        final List<String> labels = new ArrayList<String>();
        final List<String> guids = new ArrayList<String>();
        if (subtitle) {
            labels.add("关闭");
            guids.add("");
            for (SubtitleTrack track : subTracks) {
                labels.add(track.displayName());
                guids.add(track.guid);
            }
        } else {
            for (AudioTrack track : audioTracks) {
                labels.add(trackName(track.title, track.language));
                guids.add(track.guid);
            }
        }
        if (labels.isEmpty()) return;
        int selected = subtitle
                ? DetailState.subtitleDialogIndex(
                        subTracks, item.subtitleGuid, item.subtitleSelectionExplicit)
                : DetailState.audioTrackIndex(audioTracks, item.audioGuid);
        final int checked = Math.max(0, selected);
        new AlertDialog.Builder(this)
                .setTitle(subtitle ? R.string.subtitle : R.string.audio)
                .setSingleChoiceItems(labels.toArray(new String[labels.size()]), checked,
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                if (subtitle) {
                                    item.subtitleGuid = guids.get(which);
                                    item.subtitleSelectionExplicit = true;
                                    refreshSubtitleValue();
                                } else {
                                    item.audioGuid = guids.get(which);
                                    refreshAudioValue();
                                }
                                dialog.dismiss();
                            }
                        })
                .setNegativeButton(R.string.cancel, null)
                .show();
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

    private void refreshEpisodeSelection() {
        if (episodeGrid != null && episodeGrid.getAdapter() != null) {
            ((BaseAdapter) episodeGrid.getAdapter()).notifyDataSetChanged();
            syncEpisodeChoice();
        }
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
}
