package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;
import com.juying.medianest.core.util.L;
import com.juying.medianest.player.PlaySessionKeeper;
import com.juying.medianest.player.Libass;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.juying.medianest.core.policy.BitrateController;
import com.juying.medianest.core.model.Capability;
import com.juying.medianest.core.model.FsEntry;
import com.juying.medianest.ui.ImageLoader;
import com.juying.medianest.player.AuthProxy;
import com.juying.medianest.player.JellyfinDirectRoute;
import com.juying.medianest.player.PlaybackHeaders;
import com.juying.medianest.player.PlaybackStartupPolicy;
import com.juying.medianest.player.HlsClock;
import com.juying.medianest.player.HlsVtt;
import com.juying.medianest.player.LiveProxy;
import com.juying.medianest.core.policy.SessionPolicy;
import com.juying.medianest.core.policy.SeekSettlePolicy;
import com.juying.medianest.core.model.SubtitleSearchItem;
import com.juying.medianest.core.model.SubtitleTrack;
import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.Json;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.policy.NasLevels;
import com.juying.medianest.domain.playback.FallbackPlayback;
import com.juying.medianest.domain.playback.PlaybackCoordinator;
import com.juying.medianest.domain.usecase.MediaUseCases;
import com.juying.medianest.core.model.PlaybackPlan;
import com.juying.medianest.core.model.PlaybackRequest;
import com.juying.medianest.core.model.PlaybackSession;
import com.juying.medianest.core.model.QualityLevel;
import com.juying.medianest.core.model.RouteOption;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.core.model.StreamCandidate;
import com.juying.medianest.core.model.StreamSource;
import com.juying.medianest.core.policy.SubtitlePolicy;
import com.juying.medianest.core.policy.SubtitleTimelinePolicy;
import com.juying.medianest.player.EngineFactory;
import com.juying.medianest.player.EngineSelector;
import com.juying.medianest.player.Exo2Engine;
import com.juying.medianest.player.MediaPlayerEngine;
import com.juying.medianest.player.PlayerEngine;

import java.util.ArrayList;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 播放器：基于 API 1 就存在的 MediaPlayer + SurfaceView。
 *
 * 与直接用 VideoView 的区别：可以在 API 14+ 通过反射调用
 * MediaPlayer.setDataSource(Context, Uri, Map) 给原始流带上 Authorization /
 * Play-Link 请求头；老系统自动退回无头的 setDataSource(String)。
 */
public final class PlayerActivity extends PlatformActivity implements SurfaceHolder.Callback {

    /** 连续降级重建会话的最大次数；超过后交给回退状态机换播放方式。 */
    private static final int MAX_STALL_RECOVERIES = 3;
    /**
     * 起播检查节奏。NAS 转码首片实测要约 8 秒才就绪，旧的「8 秒一刀切」会在
     * 首片刚到的瞬间把播放器判死，同时触发新会话重转码，越等越慢。
     * 这里改成 8 秒一次渐进检查：只要代理仍在等上游首片就不判死。
     */
    private static final long PREPARE_FIRST_CHECK_MS = 8000L;
    private static final long PREPARE_STAGE_MS = 8000L;
    /** 兜底上限：48 秒仍没有任何媒体数据才认为真的不可播。 */
    private static final long PREPARE_HARD_CAP_MS = 48000L;
    /** 无在途请求时，媒体流量静默超过这个时长才判定卡死。 */
    private static final long PREPARE_IDLE_LIMIT_MS = 16000L;
    /** 稳定播放超过这个时长后，停滞计数归零（避免长片累计到上限直接跳外部播放器）。 */
    private static final long HEALTHY_RESET_MS = 30000L;
    /** 1080p 解码缓冲按 16 行对齐后多出的填充行（1088-1080），见 extendSurfaceForDecoderPadding。 */
    private static final int DECODER_PAD_ROWS = 8;

    private SurfaceView surface;
    private TextView osdNotice;
    private TextView osdTitle;
    private TextView loading;
    private View loadingIndicator;
    private View seekIndicator;
    private TextView seekText;
    private boolean seekHeld = false;
    private int seekDirection = 0;
    private int seekHoldSeconds = 0;
    private long lastSeekDownAt = 0L;
;
    /** 中心播放/暂停图标：暂停时显示，不参与焦点。 */
    /** 字幕容器：libass 渲染的位图覆盖层（双语/花式定位由 libass 原生完成）。 */
    private FrameLayout playerSubtitle;
    /** libass 字幕渲染器：C 层做时间轴/样式解析，Java 层只绘制位图。 */
    private Libass libass;
    /** 承载 libass 位图的视图；不聚焦、不拦截按键。 */
    private android.widget.ImageView subtitleImage;
    /** 进度条焦点容器：聚焦后 ←→ 拖动定位（进度条本身太细，直接聚焦看不见）。 */
    /** 平台 MediaController：根层独立宿主，不进入设计画布。 */
    private MediaController mediaController;
    /** 当前播放器系统对话框；同一时刻只保留一个。 */
    private AlertDialog activeDialog;
    private FrameLayout controllerHost;
    private final MediaControlBridge mediaControlBridge = new MediaControlBridge();
    private final MediaController.MediaPlayerControl mediaControl =
            new MediaController.MediaPlayerControl() {
                public boolean canPause() { return prepared; }
                public boolean canSeekBackward() { return prepared && !liveMode; }
                public boolean canSeekForward() { return prepared && !liveMode; }
                public int getBufferPercentage() { return 0; }
                public int getAudioSessionId() { return 0; }
                public int getCurrentPosition() {
                    return (int) Math.min(Integer.MAX_VALUE,
                            mediaControlBridge.getCurrentPosition());
                }
                public int getDuration() {
                    return (int) Math.min(Integer.MAX_VALUE, mediaControlBridge.getDuration());
                }
                public boolean isPlaying() { return mediaControlBridge.isPlaying(); }
                public void pause() { mediaControlBridge.pause(); }
                public void seekTo(int pos) { mediaControlBridge.seekTo(pos); }
                public void start() { mediaControlBridge.start(); }
            };

    /** API 17 的 MediaPlayerControl 使用 int 毫秒；内部播放状态仍按 long 计算。 */
    private final class MediaControlBridge {
        public long getCurrentPosition() {
            return player == null ? 0L : toAbsolutePositionMs(player.getPositionMs());
        }

        public long getDuration() {
            return resolveDurationMs();
        }

        public boolean isPlaying() {
            return player != null && prepared && player.isPlaying();
        }

        public void pause() {
            if (isPlaying()) togglePlay();
        }

        public void start() {
            if (!isPlaying()) togglePlay();
        }

        public void seekTo(long pos) {
            long absolute = clampPosition(pos);
            seekPending = true;
            pendingSeekPositionMs = absolute;
            seekStartedAtMs = SystemClock.elapsedRealtime();
            seekWatchdogGraceUntilMs = seekStartedAtMs + SEEK_COMPLETE_GRACE_MS;
            lastProgressMs = -1L;
            stalledTicks = 0;
            if (!seekApplyScheduled) {
                seekApplyScheduled = true;
                ui.postDelayed(applyPendingSeek, SEEK_APPLY_DEBOUNCE_MS);
            }
        }
    }

    /**
     * 平台 MediaController 默认创建悬浮 Window；改为嵌入播放器根层，
     * show/hide 只切换可见性，避免悬浮条落在全屏画面之外。
     */
    private final class InlineMediaController extends MediaController {
        private static final int AUTO_HIDE_MS = 3000;
        private static final int PROGRESS_TICK_MS = 1000;
        private final Runnable autoHide = new Runnable() {
            public void run() { hide(); }
        };
        private final Runnable progressTick = new Runnable() {
            public void run() {
                if (!inlineShowing) return;
                refreshProgress();
                postDelayed(this, PROGRESS_TICK_MS);
            }
        };
        private final int pauseButtonId;
        private final int progressId;
        private final int endTimeId;
        private final int currentTimeId;
        private final int[] buttonIds;
        private SeekBar progressBar;
        private TextView endTime;
        private TextView currentTime;
        private boolean inlineShowing;

        InlineMediaController(Context context) {
            super(context);
            setVisibility(GONE);
            android.content.res.Resources res = context.getResources();
            pauseButtonId = res.getIdentifier("pause", "id", "android");
            progressId = res.getIdentifier("mediacontroller_progress", "id", "android");
            endTimeId = res.getIdentifier("time", "id", "android");
            currentTimeId = res.getIdentifier("time_current", "id", "android");
            buttonIds = new int[] {
                    res.getIdentifier("prev", "id", "android"),
                    res.getIdentifier("rew", "id", "android"),
                    pauseButtonId,
                    res.getIdentifier("ffwd", "id", "android"),
                    res.getIdentifier("next", "id", "android")
            };
        }

        @Override
        public void setAnchorView(View view) {
            super.setAnchorView(view);
            applyFocusVisuals();
        }

        /**
         * 部分电视固件把 android:style/MediaButton 的背景置空，焦点与按压状态
         * 没有任何视觉反馈；这里补回平台 Holo 的 item 高亮，并让无焦点标识的
         * SeekBar 退出焦点链，保证遥控器焦点始终落在可见控件上。
         */
        private void applyFocusVisuals() {
            View root = getChildAt(0);
            if (root == null) return;
            android.content.res.Resources res = getContext().getResources();
            int focusBackground = res.getIdentifier("item_background_holo_dark",
                    "drawable", "android");
            if (focusBackground == 0) {
                focusBackground = res.getIdentifier("list_selector_holo_dark",
                        "drawable", "android");
            }
            if (focusBackground == 0) focusBackground = android.R.drawable.btn_default;
            for (int id : buttonIds) {
                View button = id != 0 ? root.findViewById(id) : null;
                if (button != null) button.setBackgroundResource(focusBackground);
            }
            View progress = progressId != 0 ? root.findViewById(progressId) : null;
            if (progress != null) progress.setFocusable(false);
        }

        @Override
        public void show() {
            show(AUTO_HIDE_MS);
        }

        @Override
        public void show(int timeout) {
            if (!inlineShowing) {
                inlineShowing = true;
                setVisibility(VISIBLE);
                if (osdTitle != null) {
                    osdTitle.setVisibility(VISIBLE);
                }
                // 平台 show() 在悬浮模式下才刷新进度与图标；内嵌模式在这里补齐数据。
                setMediaPlayer(mediaControl);
                refreshProgress();
                focusPauseButton();
                removeCallbacks(progressTick);
                postDelayed(progressTick, PROGRESS_TICK_MS);
            }
            removeCallbacks(autoHide);
            if (timeout > 0) postDelayed(autoHide, timeout);
        }

        @Override
        public void hide() {
            inlineShowing = false;
            removeCallbacks(autoHide);
            removeCallbacks(progressTick);
            setVisibility(GONE);
            if (osdTitle != null) {
                osdTitle.setVisibility(GONE);
            }
            if (surface != null) surface.requestFocus();
        }

        @Override
        public boolean isShowing() {
            return inlineShowing;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (inlineShowing && event.getAction() == KeyEvent.ACTION_DOWN) {
                show(AUTO_HIDE_MS);
            }
            return super.dispatchKeyEvent(event);
        }

        private void focusPauseButton() {
            View root = getChildAt(0);
            if (root != null) {
                if (pauseButtonId != 0) {
                    View pause = root.findViewById(pauseButtonId);
                    if (pause != null && pause.requestFocus()) return;
                }
                // 暂停键不可用时（例如缓冲未就绪被禁用）改聚焦邻近按钮，焦点保持在可见控件上。
                for (int id : buttonIds) {
                    if (id == 0 || id == pauseButtonId) continue;
                    View button = root.findViewById(id);
                    if (button != null && button.requestFocus()) return;
                }
            }
            requestFocus();
        }

        private void refreshProgress() {
            View root = getChildAt(0);
            if (root == null) return;
            if (progressBar == null && progressId != 0) {
                progressBar = (SeekBar) root.findViewById(progressId);
            }
            if (endTime == null && endTimeId != 0) {
                endTime = (TextView) root.findViewById(endTimeId);
            }
            if (currentTime == null && currentTimeId != 0) {
                currentTime = (TextView) root.findViewById(currentTimeId);
            }
            int position = (int) Math.min(Integer.MAX_VALUE,
                    mediaControlBridge.getCurrentPosition());
            int duration = (int) Math.min(Integer.MAX_VALUE, mediaControlBridge.getDuration());
            if (progressBar != null) {
                progressBar.setProgress(duration > 0
                        ? (int) (1000L * position / duration) : 0);
            }
            if (endTime != null) {
                endTime.setText(DateUtils.formatElapsedTime(duration / 1000L));
            }
            if (currentTime != null) {
                currentTime.setText(DateUtils.formatElapsedTime(position / 1000L));
            }
        }
    }

    /** 多集片源的兄弟集，起播后异步加载一次；≤1 集时选集相关入口整体隐藏。 */
    private final List<MediaItem> siblingEpisodes = new ArrayList<MediaItem>();
    /** 兄弟集是否已成功读取（失败时按单集处理，不显示选集入口）。 */
    private boolean episodesLoaded = false;
    /** 当前播放的是兄弟集里的第几个（-1 表示没对上）。 */
    private int episodeAt = -1;
    /** 影视 / 直播各自唯一允许聚焦的 OSD 控件，按遥控器循环顺序排列。 */
    /** 官方 tab_page_view：焦点落到标签行时展开的内容区与列表（音频/倍速）。 */
    /** 选集页：官方是「共 N」+ 数字格（不是纵向列表），单独一组视图。 */
    /** 设置页两列：左列参数组、右列子项（204 实测）。 */
    /** 左列固定裁切区（400×364）：5 组共 440px，聚焦低处行时整体上移。 */
    /** 右列固定裁切区（1320×364），内容上移时由它保留可视边界。 */
    /** 高级页中间列（图像显示/声道/音频直通）的行，用于三列焦点导航。 */
    /** 高级页右列容器（说明 + 当前副项选项）。 */
    /** 高级页当前副项：0 图像显示 / 1 声道 / 2 音频直通。 */
    /** 片头已跳过一次 / 片尾已触发，避免 500ms tick 重复执行。 */
    private boolean introSkipped = false;
    private boolean outroTriggered = false;
    /** 设置项持久化（与官方一致：改完立即生效并记住）。 */
    private android.content.SharedPreferences playerPrefs;
    /** 重建设置右列后要把焦点放回的子项文字。 */
    /** 上次停留的设置选项（中列/右列），对应官方原生焦点记忆：标签↓、左列→会回到它。 */
    /** 焦点记忆的列与列内下标；右列重建后仍能恢复（官方标签↓回到中列/右列上次项）。 */
    /** 字幕标签内容区缓存的 NAS 轨道（首次展开时异步读取）。 */
    /** 上一次字幕轨道读取失败的原因，空态直接上屏，方便电视上排查。 */
    /** 起播阶段已经读过一次轨道，字幕页直接用缓存，避免再次请求（老机型偶发请求挂死）。 */
    /** 本次播放是否已提示过直连缺失内置字幕（官方 dialog_directlink_tip 只弹一次）。 */
    /** 每次加载的令牌，超时/新请求会让旧回调失效。 */
    /** 当前展开内容对应的标签 id；0 表示未展开。 */
    /** 选择后重建列表时要把焦点放回的行下标，-1 表示不指定。 */
    /** 标签列表重建中：期间焦点被移除，禁止「焦点离开标签」检查误收起面板。 */
    /** 标签列表项的 id 号段（避开 XML 里已有的 id）。 */
    /** 标签行左右顺序（官方 tab_view：选集/画质/字幕/音频/倍速/设置）。 */
    /** 上次停留的标签：OSD 收起后按 ↓ 回到它（官方会直接展开该标签的列表）。 */
    /** OSD 当前是否展开；收起时所有 OSD 控件 GONE，焦点只留在画面上。 */
    /** 收起前的有效焦点，唤醒时恢复。 */
    /** 菜单弹窗打开期间不收起 OSD，关闭后再重新计时。 */
    /** 直播场景：OSD 只保留线路选择。 */
    private boolean liveMode = false;
    /** NAS 可用画质挡位与直播线路挡位（全部动态，无本地枚举表）。 */
    private final List<QualityLevel> nasQualities = new ArrayList<QualityLevel>();
    private final List<RouteOption> nasRoutes = new ArrayList<RouteOption>();
    private String qualitySignature = "";
    private String routesSyncedSignature = null;
    private String activeQualityValue = "";
    private String routeLabel = "";
    private String currentRouteGuid = "";
    private MediaUseCases api;
    private long lastReportAt = 0L;
    /** 上一帧播放位置，用于捕捉「播放中突然往回跳」这类会话/授权引发的回退。 */
    private long lastTickPosMs = -1L;
    private boolean exitReported = false;
    /** 播放页改写过后端进度：返回首页时需要重拉「继续观看」数据。 */
    public static volatile boolean playbackChanged = false;
    /** 外部直播 HLS 已交给系统播放器时，内部 MediaPlayer 的超时不应再弹失败框。 */
    private boolean externalLaunched = false;
    /** 官方播放信息浮层（view_play_info）：开启后覆盖画面上，只保留「关闭」可聚焦。 */
    /** 官方字幕页左列（选择字幕 / 调整字幕）与右列表缩进。 */
    /** 字幕子菜单：0 = 选择字幕，1 = 调整字幕。 */
    /** 官方字幕调整弹窗（偏移/大小/位置）与参数。 */
    private long subOffsetMs = 0L;
    private float subScale = 1f;
    private int subYOffset = 0;
    /** libass 无新帧时沿用上一帧位图，但仍需按新参数重排字幕区域。 */
    private final Rect lastSubtitleRect = new Rect();
    private boolean hasLastSubtitleRect = false;
    /** 大小列表中与当前档位对应的行，打开面板时把焦点放上去。 */
    private static final int ADJ_OFFSET = 0;
    private static final int ADJ_SIZE = 1;
    private static final int ADJ_POSITION = 2;
    /** 同一时刻只允许一个阻塞式错误弹窗，避免连续失败时反复抢走遥控器焦点。 */
    private Runnable retryOnError = null;
    /** NAS 繁忙等持续性故障时只打断用户一次，后续自动重试不再弹窗。 */
    private boolean fatalShown = false;
    /** 只在用户主动打开顶栏「信息」时展示，绝不写到画面上的字幕层。 */
    private String subtitleStatus = "字幕：关闭";
    /** libass 是否已加载字幕并启用渲染。 */
    private boolean subtitlesEnabled = false;
    /** 首个播放方案是否已预解析过上次字幕（避免起播时两次建会话）。 */
    private boolean subtitlePlanSeeded = false;
    /** 字幕层启用后是否已成功出过一帧；用于首次绘制日志。 */
    private boolean subtitleDrawn = false;
    /** 上一帧渲染用的播放位置；暂停时用它判断是否需要因 seek 重绘。 */
    private long lastSubtitlePosMs = -1L;
    /** seek 后新字幕帧到达前的宽限期，避免短暂空白被误清成永久消失。 */
    private long subtitleSeekGraceUntilMs = 0L;
    /** HLS 播放列表时间轴与分片真实 PTS 的偏差测量（字幕时间基准修正）。 */
    private final HlsClock hlsClock = new HlsClock();
    /** 当前 HLS 播放列表地址，供分片 PTS 采样使用；空表示不是 HLS。 */
    private String currentPlaylistUrl = "";
    /** 已发送 PlaybackStart 的播放列表地址；URL 变化（续期/切集）时补发一次。 */
    private String reportedStartUrl = "";
    /** 字幕事件开始时间表，仅用于同步诊断日志（cue=... delta=...）。 */
    private long[] subCueStarts = null;
    private int lastLoggedCue = -2;
    private long lastSyncLogAt = 0L;
    /** 字幕窗口变空（画面上没有字幕）的起点；用于测量「字幕消失」持续多久。 */
    private long subtitleBlankSinceMs = -1L;
    /** 上一帧非空字幕对应的播放位置；用于量化「渲染层恢复」的间隔。 */
    private long lastFrameNonEmptyPosMs = -1L;
    /** libass 不可用日志的节流时间（连续 tick 时避免刷屏）。 */
    private long lastLibassWarnAt = 0L;
    /** 视频原始分辨率，作为 libass 的 storage size 以正确映射 ASS PlayRes 坐标。 */
    private int subtitleStorageW = 1920;
    private int subtitleStorageH = 1080;
    /** null = 字幕已关闭。内嵌字幕由 NAS 转码烧录，客户端不持有 cue。 */
    private SubtitleTrack activeSubtitle = null;
    private String subtitleFormat = "";
    /** 当前播放会话创建时携带的 subtitle_guid；内嵌轨要靠它让 NAS 生成 VTT rendition。 */
    private volatile String sessionSubtitleGuid = "";
    /** 内嵌轨（NAS 无独立字幕文件）走会话里的 WebVTT rendition 逐段渲染。 */
    private HlsVtt hlsVtt = null;
    /** 上一次交给 libass 的 VTT 窗口文本，避免每 100ms 重载。 */
    private String hlsDoc = "";
    private String qualityLabel = "自动";
    private String currentPositionText = "00:00 / 00:00";

    private final Handler ui = new Handler();
    private SurfaceHolder holder;
    private boolean surfaceReady = false;
    private PlayerEngine player;
    /** 每次 startPlayback 递增：旧内核的异步结果据此丢弃。 */
    private volatile int prepareGeneration = 0;
    private final JellyfinDirectRoute jellyfinRoute = new JellyfinDirectRoute();
    private final Map<String, Integer> directFailures = new HashMap<String, Integer>();
    private long prepareStartedAt = 0L;
    /** 当前本地鉴权代理，供 prepare 看门狗读取「NAS 是否还在出片」。 */
    private AuthProxy authProxy;
    private boolean prepared = false;
    private volatile boolean planReady = false;
    private boolean startRequested = false;
    private volatile int planGeneration = 0;
    private boolean destroyed = false;
    private boolean backgroundStopped = false;
    private int subtitleRestoreWaits = 0;
    private Runnable releaseUnusedSessionsTask;
    /** 直播已尝试的线路数：换线时给厂商播放器一点销毁缓冲时间（否则会 [AVP] no input）。 */
    private int livePlayAttempts = 0;
    /**
     * 换线时释放旧内核后、创建新 MediaPlayer 前的等待。
     * 真机实测：Java 层 reset() 返回后 mstplayer 仍在清理 DM/STM 线程，
     * 0.4 秒后就 new MediaPlayer() 会直接 initCheck FAIL（prepareAsync 0.5 秒失败）。
     */
    private static final long LIVE_SWITCH_SETTLE_MS = 2500L;
    /** 直播线路「拿到 playlist 后多久没有任何分片字节」判定线路不可用。 */
    private static final long LIVE_PREPARE_IDLE_MS = 15000L;
    /** 直播 playlist 预热最长等待（500ms 一次）：慢线路实测首次要 30 秒以上。 */
    private static final int LIVE_PLAYLIST_WAIT_TICKS = 60;
    /** 非 EO 线路起播前等待首分片预取完成的上限（500ms 一次）：整段在内存才能瞬时出画。 */
    private static final int LIVE_FIRST_SEG_WAIT_TICKS = 24;
    /** 直播换线令牌：旧的等待链/超时回调据此作废，避免一次失败被重复上报烧掉候选。 */
    private int liveAttemptToken = 0;
    /** 已经上报过错误的 prepareGeneration：同一台内核的后续错误回调一律忽略。 */
    private int failedGeneration = -1;

    private MediaItem item;
    private ServerConfig cfg;
    private Capability cap;
    private PlaybackPlan plan;
    private FallbackPlayback fallback;
    private StreamCandidate pendingCandidate;
    private String planNote = "";
    /**
     * 播放内核释放后，SurfaceView 的 Surface 必须整体重建才能再挂新实例。
     * MStar 4.2.1：旧实例 setDisplay(null)+release 后，同一个 Surface 再被
     * 新 MediaPlayer setDisplay 时，硬件视频层初始化会 4 秒超时
     * （mstplayer "flip first frame timeout" → -5003），表现为有声无画。
     */
    private boolean surfaceDirty = false;
    /** 播放会话续期器；不持有 Activity，外部播放期间也能继续续期。 */
    private PlaySessionKeeper sessionKeeper;

    /** 解码停滞自愈状态。真机 API 17 上 OMX 输出缓冲长期不归还时会静默卡死。 */
    private int degradeLevel = 0;
    private BitrateController bitrateController;
    private int stallRecoveries = 0;
    /** 当前档位因解码错误原档重建的次数：只为拦住 -5003 级联，稳定播放后自动归零。 */
    private int sameLevelRetries = 0;
    private boolean userPaused = false;
    private boolean recovering = false;
    private long lastPrematureCompletionMs;
    private int playlistWindow;
    private long playlistOffsetMs;
    private boolean fnosLongSegments = true;
    private String clockPlaylistUrl = "";
    private long lastProgressMs = -1L;
    private boolean seekPending;
    private boolean seekApplyScheduled;
    private long pendingSeekPositionMs = -1L;
    private long seekStartedAtMs;
    private long seekWatchdogGraceUntilMs;
    private boolean engineBuffering;
    private long bufferingSinceMs;
    private long bufferUiStalledSinceMs;
    private long stalledSinceMs;
    private long resumeAtMs = 0L;
    private int stalledTicks = 0;
    /** 解码类硬失败（非卡顿）最多再降几档画质/音轨后重建会话。 */
    private static final int MAX_DEGRADE_LEVEL = 3;
    private static final long SEEK_PENDING_TIMEOUT_MS = 60000L;
    private static final long SEEK_COMPLETE_GRACE_MS = 30000L;
    private static final long SEEK_APPLY_DEBOUNCE_MS = 160L;
    private static final long MEDIA_ACTIVE_STALL_GRACE_MS = 60000L;
    private static final long BUFFER_UI_STALL_MS = 3000L;
    private static final long BUFFER_UI_REQUEST_MS = 1000L;
    private static final long FNOS_PLAYLIST_WINDOW_MS = 4000000L;
    /** 上一次进入 prepared 的时刻，用来区分「连续卡顿」和「长片中途偶发卡顿」。 */
    private long healthySinceMs = 0L;
    /** 本片是否已经用到「厂商内核错误 → 回落 ExoPlayer」的名额（每部片只用一次）。 */
    private boolean engineFallbackUsed = false;
    /** 下一次 startPlayback 是否强制用平台 MediaPlayer（回落时置位，用后立即清除）。 */
    private boolean forcePlatformEngine = false;
    /** 下一次 startPlayback 是否强制用 ExoPlayer（厂商内核失败时的回落，用后立即清除）。 */
    private boolean forceExoEngine = false;
    /** 最近一次真正打开的候选流：回落时沿用同一条流，不重新建选流计划。 */
    private StreamCandidate lastCandidate = null;
    /** 最近一次 open() 请求的起播位置：内核还没出画就失败时，回落从这里续播。 */
    private long lastStartPositionMs = 0L;
    /** open() 时的代理请求计数基准：用来判定内核是否连一次取流都没发出来。 */
    private int mediaRequestsAtOpen = 0;
    /** 内核启动宽限：超过这个时长仍没有任何取流请求，判定为内核初始化失败。 */
    private static final long ENGINE_START_GRACE_MS = 20000L;

    @Override
    protected void applyContentTheme() {
        // onCreate() 和 Manifest 已固定播放器主题；禁止 PlatformActivity 默认内容主题覆盖它。
    }

    @Override
    protected boolean usesActionBar() {
        return false;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        setTheme(HoloTheme.PLAYER_STYLE);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.activity_player_native);

        surface = (SurfaceView) findViewById(R.id.player_surface);
        extendSurfaceForDecoderPadding();
        holder = surface.getHolder();
        holder.addCallback(this);

        String itemJson = getIntent().getStringExtra("item");
        L.i("Player", "intent=" + getIntent().toUri(Intent.URI_INTENT_SCHEME));
        if (itemJson == null || itemJson.length() == 0) {
            itemJson = App.from(this).config().loadLastItem();
        }
        item = MediaItem.fromJson(Json.parse(itemJson == null || itemJson.length() == 0 ? "{}" : itemJson));
        if (item.subtitleSelectionExplicit) {
            saveSubtitleGuid(item.subtitleGuid);
        }
        // 必须用副本：ConfigStore.load() 返回进程级缓存实例，切档/降级对
        // transcodeResolution / forceTranscode 的改写只能作用于本次播放，
        // 不能泄漏到退出后的下一次播放（否则「自动」会沿用上次失败的低档）。
        cfg = App.from(this).config().load().server.copy();
        // 起播顺手后台回读一次账号偏好：网页端改了首选语言/卡片显示，不必先进设置页。
        // 只更新本地缓存供随后的选轨读取，失败静默，不占用起播时序。
        syncUserPrefsFromServer();
        Capability saved = App.from(this).config().load().capability;
        cap = saved == null ? Capability.baseline() : saved;

        sessionKeeper = new PlaySessionKeeper(cfg, item, App.from(this).useCases(cfg));
        sessionKeeper.setExpiredHook(new Runnable() {
            public void run() {
                ui.post(new Runnable() {
                    public void run() {
                        long pos = 0L;
                        try {
                            if (player != null) {
                                pos = toAbsolutePositionMs(player.getPositionMs());
                            }
                        } catch (Throwable ignored) {
                        }
                        // 会话过期不算解码能力失败：不降画质、不累计停滞次数，
                        // 直接重建 play_link 并续播到当前进度。
                        recoverFromStall(pos, true);
                    }
                });
            }
        });
        sessionKeeper.setRenewedHook(new Runnable() {
            public void run() {
                ui.post(new Runnable() {
                    public void run() {
                        hlsClock.invalidateSegment();
                        if (hlsVtt != null) {
                            hlsVtt.onSessionRenewed();
                        }
                        requestSubtitleFrame();
                    }
                });
            }
        });

        api = App.from(PlayerActivity.this).useCases(cfg);
        bindPlayerChrome();
        // 多集片源：异步读兄弟集，读到后选集菜单可用
        loadEpisodeContext();
        showNotice(osdTitleText());
        clearSubtitleLayer();
        loading.setText("正在准备播放方案…");
        showLoading();
        buildPlan();
        ui.post(progressTicker);
        // play/info 会记住上次选中的字幕；若是外挂字幕则自动加载并按进度渲染
        String localSub = getIntent().getStringExtra("subtitlePath");
        if (localSub != null && localSub.length() > 0) {
            // 指定了本地字幕文件（SRT/VTT/ASS）时优先用它，不再自动恢复 NAS 字幕
            loadLocalSubtitle(localSub);
        } else {
            restoreSavedSubtitle();
        }
    }

    // ------------------------------------------------------------------
    // 选流计划：取流 -> 能力匹配 -> 原始流优先/NAS 解码流回退 -> 解析转码地址
    // ------------------------------------------------------------------

    private void buildPlan() {
        planReady = false;
        final int generation = ++planGeneration;
        jellyfinRoute.reset();
        directFailures.clear();
        final PlaybackPlan previous = plan;
        new Thread(new Runnable() {
            public void run() {
                if (!isCurrentPlan(generation)) {
                    return;
                }
                try {
                    // 切档/降级会重建会话：先结束上一个会话（停心跳 + 通知 NAS 回收），
                    // 否则旧会话继续占着同片转码槽，新会话建得出但不产片（黑屏有声）。
                    if (sessionKeeper != null) {
                        if (authProxy != null) {
                            authProxy.detachSession();
                        }
                        String current = sessionKeeper.currentPlayLink();
                        sessionKeeper.quitSession();
                        endPlanSessions(previous, current);
                    }
                    if (!isCurrentPlan(generation)) {
                        return;
                    }
                    final MediaUseCases api = App.from(PlayerActivity.this).useCases(cfg);
                    // 入口页传入的 item 是打开页面时的旧快照；服务端进度可能已前进，
                    // 先刷新再计算起播位置，避免从旧位置甚至 0 重新播放。
                    final boolean firstPlan = plan == null;
                    if (firstPlan) {
                        PlaybackCoordinator.refreshStartSnapshot(api, cfg, item, resumeAtMs,
                                liveMode);
                    }
                    final List<QualityLevel> levels = new ArrayList<QualityLevel>();
                    final List<RouteOption> routes = new ArrayList<RouteOption>();
                    try {
                        levels.addAll(api.qualityLevels(cfg, item));
                    } catch (Throwable t) {
                        L.w("Player", "画质挡位读取失败：" + t);
                    }
                    if (liveMode) {
                        try {
                            routes.addAll(api.liveRoutes(cfg, item));
                        } catch (Throwable t) {
                            L.w("Player", "线路挡位读取失败：" + t);
                        }
                    }
                    if (!subtitlePlanSeeded && !liveMode
                            && !item.subtitleSelectionExplicit
                            && (item.subtitleGuid == null || item.subtitleGuid.length() == 0)) {
                        subtitlePlanSeeded = true;
                        String wanted = savedSubtitleGuid();
                        if (wanted == null || wanted.length() > 0) {
                            try {
                                List<SubtitleTrack> tracks = api.listSubtitles(cfg, item);
                                SubtitleTrack chosen = null;
                                if (wanted != null && wanted.length() > 0) {
                                    for (int i = 0; i < tracks.size(); i++) {
                                        SubtitleTrack t = tracks.get(i);
                                        if (wanted.equals(t.guid)) {
                                            chosen = t;
                                            break;
                                        }
                                    }
                                } else {
                                    chosen = matchSubtitleLanguage(tracks,
                                            prefLanguage(KEY_SUBTITLE_LANG));
                                    if (chosen == null) {
                                        for (int i = 0; i < tracks.size(); i++) {
                                            if (tracks.get(i).isDefault) {
                                                chosen = tracks.get(i);
                                                break;
                                            }
                                        }
                                    }
                                }
                                if (chosen != null && chosen.isBurnedIn()) {
                                    item.subtitleGuid = chosen.guid;
                                    L.i("Osd", "字幕预解析：内嵌轨 " + chosen.displayName()
                                            + " 随首个会话一起建");
                                }
                            } catch (Throwable t) {
                                L.w("Osd", "字幕预解析失败（不阻塞起播）：" + t);
                            }
                        }
                    }
                    sessionSubtitleGuid = item.subtitleGuid == null ? "" : item.subtitleGuid;
                    long windowStartMs = resumeAtMs > 0L
                            ? resumeAtMs : item.resumeSeconds * 1000L;
                    if (!liveMode && !fnosLongSegments && "FNOS".equalsIgnoreCase(cfg.apiMode)) {
                        playlistWindow = (int) (windowStartMs / FNOS_PLAYLIST_WINDOW_MS);
                        playlistOffsetMs = (long) playlistWindow * FNOS_PLAYLIST_WINDOW_MS;
                    } else {
                        playlistWindow = 0;
                        playlistOffsetMs = 0L;
                    }
                    if (!isCurrentPlan(generation)) {
                        return;
                    }
                    PlaybackCoordinator.Result built = PlaybackCoordinator.build(
                            api, cfg, item, cap, supportedQualities(levels), degradeLevel,
                            bitrateController, resumeAtMs, playlistWindow, fnosLongSegments,
                            extraAudioCodecs(), forceAudioPassthrough());
                    if (!isCurrentPlan(generation)) {
                        endPlanSessions(built.plan, null);
                        return;
                    }
                    bitrateController = built.controller;
                    final PlaybackPlan p = built.plan;
                    final PlaybackRequest playbackRequest = built.request;
                    cfg.transcodeResolution = playbackRequest.resolution();
                    cfg.transcodeBitrateBps = playbackRequest.bitrateBps;
                    cfg.transcodeVideoEncoder = playbackRequest.videoCodec;
                    cfg.transcodeAudioEncoder = playbackRequest.transcodeAudio
                            ? playbackRequest.audioCodec : "";
                    cfg.transcodeAudioChannels = playbackRequest.audioChannels;
                    if (sessionKeeper != null) {
                        sessionKeeper.setPlaybackRequest(playbackRequest);
                    }
                    planNote = built.note;
                    if (built.directFallback) {
                        L.i("Player", "NAS 转码服务不可用，已切换直连原始流");
                    }
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (!isCurrentPlan(generation)) {
                                endPlanSessions(p, null);
                                return;
                            }
                            boolean jellyfin = "JELLYFIN".equalsIgnoreCase(cfg.apiMode);
                            for (int i = 0; i < p.candidates.size(); i++) {
                                StreamCandidate c = p.candidates.get(i);
                                if (jellyfin) {
                                    String authorization = api.authorizationHeader(cfg);
                                    if (authorization.length() > 0) {
                                        c.requestHeaders.put("Authorization", authorization);
                                    }
                                    c.directPlayback = true;
                                } else {
                                    AuthProxy fnProxy = App.from(PlayerActivity.this).proxy(
                                            cfg.baseUrl, api.authorizationHeader(cfg),
                                            java.util.Collections.<String, String>emptyMap());
                                    if (fnProxy != null) {
                                        authProxy = fnProxy;
                                        fnProxy.setCacheNamespace(item.guid);
                                        fnProxy.setStartPositionMs(toPlayerPositionMs(playbackRequest.startPositionMs));
                                        fnProxy.setSessionKeeper(sessionKeeper);
                                        fnProxy.setTokenSource(sessionKeeper);
                                        c.url = fnProxy.rewrite(c.url);
                                    }
                                }
                            }
                            // 直播直链是第三方 https CDN（入口无 .m3u8 后缀、需 302 跳转）。
                            // API<21 的系统 TLS 只有 CBC/3DES/RC4，无法与 CDN 握手，
                            // 厂商播放器走 https 还会在 libmmp 里 native 崩溃；
                            // 统一改走本机回环 HTTP 代理，由代理完成 TLS 与 302、拍平 master 列表。
                            if (liveMode) {
                                for (int i = 0; i < p.candidates.size(); i++) {
                                    StreamCandidate c = p.candidates.get(i);
                                    // 回退状态机按候选 id 前缀识别直播计划：直播没有 NAS
                                    // 解码流，一条线路失败只说明这个源不可用，必须换下一条，
                                    // 而不是拉黑编码后跳到不存在的转码流（否则第一台就 ABORT）。
                                    if (c.id == null || !c.id.startsWith("live:")) {
                                        c.id = "live:" + (c.id == null ? i : c.id);
                                    }
                                    if (liveMode && "FNOS".equalsIgnoreCase(cfg.apiMode)
                                            && android.os.Build.VERSION.SDK_INT < 21) {
                                        c.url = LiveProxy.get().localize(c.url);
                                    }
                                }
                            }
                            applyNasLevels(levels, routes);
                            plan = p;
                            fallback = new FallbackPlayback(plan, host);
                            planReady = true;
                            loading.setText("准备就绪 · " + p.note);
                            if (planNote.length() > 0) {
                                L.i("Player", "播放方案：" + planNote);
                            }
                            if (surfaceReady) {
                                startFallback();
                            }
                        }
                    });
                } catch (final FnException ex) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (!isCurrentPlan(generation)) {
                                return;
                            }
                            hideLoading();
                            if (shouldShowFatal(ex.detail)) {
                                showErrorPanel(FailureReason.CONNECTION_FAILED, ex.detail, new Runnable() {
                                    public void run() {
                                        buildPlan();
                                    }
                                });
                            }
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (!isCurrentPlan(generation)) {
                                return;
                            }
                            loading.setText("准备失败");
                            if (shouldShowFatal(t.toString())) {
                                showErrorPanel(FailureReason.UNKNOWN, t.toString(), new Runnable() {
                                    public void run() {
                                        buildPlan();
                                    }
                                });
                            }
                        }
                    });
                }
            }
        }, "fntv-plan").start();
    }

    private boolean isCurrentPlan(int generation) {
        return !destroyed && generation == planGeneration;
    }

    private static String sessionKey(String url) {
        if (url == null) {
            return "";
        }
        String dir = SessionPolicy.mediaDirOf(url);
        return dir.length() > 0 ? dir : url;
    }

    private void endPlanSessions(PlaybackPlan source, String keepUrl) {
        // Jellyfin 的 quit 会发 Stopped；对未实际播放的候选误发会抹掉该条目的进度。
        if (source == null || sessionKeeper == null
                || "JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
            return;
        }
        String keep = sessionKey(keepUrl);
        HashSet<String> ended = new HashSet<String>();
        for (int i = 0; i < source.candidates.size(); i++) {
            PlaybackSession session = source.candidates.get(i).session;
            if (session == null || session.isEmpty() || session.url.length() == 0) {
                continue;
            }
            String key = sessionKey(session.url);
            if (key.equals(keep) || !ended.add(key)) {
                continue;
            }
            sessionKeeper.endSessionAsync(session.url);
        }
    }

    private void bindCandidateSession(StreamCandidate candidate) {
        if (candidate == null || candidate.session == null || candidate.session.isEmpty()
                || sessionKeeper == null) {
            return;
        }
        String url = candidate.session.url;
        if (authProxy != null && SessionPolicy.mediaDirOf(url).length() > 0) {
            authProxy.bindSession(url);
        } else {
            sessionKeeper.onSessionBound(url);
        }
    }

    private void releaseUnusedPlanSessions(StreamCandidate selected) {
        if (sessionKeeper == null || !"FNOS".equalsIgnoreCase(cfg.apiMode)) {
            return;
        }
        String keep = selected != null && selected.session != null && !selected.session.isEmpty()
                ? selected.session.url : "";
        if (keep.length() == 0) {
            sessionKeeper.endSessionAsync();
        }
        endPlanSessions(plan, keep);
    }

    private void scheduleUnusedSessionCleanup(final StreamCandidate selected) {
        if (releaseUnusedSessionsTask != null) {
            ui.removeCallbacks(releaseUnusedSessionsTask);
        }
        releaseUnusedSessionsTask = new Runnable() {
            public void run() {
                releaseUnusedSessionsTask = null;
                if (prepared && player != null && lastCandidate == selected && !recovering) {
                    releaseUnusedPlanSessions(selected);
                }
            }
        };
        ui.postDelayed(releaseUnusedSessionsTask, 15000L);
    }

    private void stopSubtitleWork() {
        if (hlsVtt != null) {
            hlsVtt.stop();
            hlsVtt = null;
        }
        hlsDoc = "";
        hlsClock.invalidateSegment();
    }

    private void detachPlaybackSession() {
        if (authProxy != null) {
            authProxy.detachSession();
            authProxy.clearSegmentCache();
        }
    }

    private void startFallback() {
        if (startRequested || fallback == null) {
            return;
        }
        startRequested = true;
        // 直播要走本机代理回源，厂商 M3U8 解析器只等 2~4 秒就报错；
        // 首条线路的 playlist 没预热好就交给它，只会立刻失败。先等预热完成再起播。
        if (liveMode && "FNOS".equalsIgnoreCase(cfg.apiMode)
                && android.os.Build.VERSION.SDK_INT < 21) {
            awaitLivePlaylist();
            return;
        }
        fallback.start();
    }

    /**
     * 直播起播前先预热首条（以及第二条）线路的 playlist，再交给回退链。
     * 直播一个频道有 8 条候选，全部并发预热会把 CDN 打到 429，
     * 其余线路在切换时由 {@link #host}.play 按需预热。
     * 等待逻辑统一放在 awaitCandidateWarm 里，避免两处各等一遍把起播拖长。
     */
    private void awaitLivePlaylist() {
        if (fallback == null || plan == null || plan.candidates.isEmpty()) {
            return;
        }
        LiveProxy lp = LiveProxy.get();
        lp.warm(plan.candidates.get(0).url);
        if (plan.candidates.size() > 1) {
            lp.warm(plan.candidates.get(1).url);
        }
        showLoading();
        loading.setText("正在连接直播线路…");
        fallback.start();
    }

    private final FallbackPlayback.Host host = new FallbackPlayback.Host() {
        public void play(final StreamCandidate c) {
            final int token = ++liveAttemptToken;
            ui.post(new Runnable() {
                public void run() {
                    notice("正在尝试 " + c.source.label() + "：" + c.label);
                    if (liveMode && "FNOS".equalsIgnoreCase(cfg.apiMode)
                            && android.os.Build.VERSION.SDK_INT < 21) {
                        // 直播线路必须先有 playlist 再交给厂商播放器：
                        // 它连上后 0.5 秒没数据就 prepareAsync 失败。
                        awaitCandidateWarm(c, 0, token);
                        return;
                    }
                    playNow(c);
                }
            });
        }

        /** 该线路的本地 playlist 就绪后（或确认拿不到）再真正起播。 */
        private void awaitCandidateWarm(final StreamCandidate c, final int attempt, final int token) {
            // 状态机已经换到别的线路了：这条迟到的等待链必须作废，
            // 否则一次失败会被两个回调/两处超时重复上报，白白烧掉候选。
            if (token != liveAttemptToken) {
                return;
            }
            LiveProxy lp = LiveProxy.get();
            lp.warm(c.url);
            if (attempt == 0) {
                prewarmNext(c);
            }
            boolean ready = lp.isPlaylistReady(c.url);
            if (ready) {
                // playlist 就绪后，非 EO 线路再等首分片预取完成：整段在内存才能瞬时出画，
                // 否则 MStar 4 秒首帧窗口内下不完 4.6MB 分片，必报 flip first frame timeout / -5003。
                if (!lp.isEdgeOneLine(c.url) && !lp.isFirstSegmentReady(c.url)) {
                    awaitFirstSegment(c, token, 0);
                    return;
                }
                startAfterWarm(c, token);
                return;
            }
            if (lp.hasPlaylistFailed(c.url)) {
                // 连续多次回源失败（实测 EO 线路基本必失败）：别再干等，直接换下一条
                L.w("Player", "线路 playlist 连续回源失败，换下一条 " + c.label);
                if (fallback != null) {
                    fallback.onFailure(FailureReason.PLAYBACK_FAILED, "线路 playlist 回源失败");
                }
                return;
            }
            if (attempt >= LIVE_PLAYLIST_WAIT_TICKS) {
                // 关键：playlist 没就绪绝不能交给厂商播放器——它 0.5 秒就会 [AVP] no input，
                // 白白占掉一次尝试。这里直接算这条线路失败，让状态机往下走。
                L.w("Player", "线路 playlist " + (attempt / 2) + " 秒未就绪，换下一条 " + c.label);
                if (fallback != null) {
                    fallback.onFailure(FailureReason.PLAYBACK_FAILED,
                            "线路 playlist " + (attempt / 2) + " 秒未就绪");
                }
                return;
            }
            // 换线等待期间旧线路可能还在正常出画，别用整屏「正在连接」盖住画面
            if (!prepared) {
                showLoading();
                loading.setText("正在连接直播线路…");
            }
            ui.postDelayed(new Runnable() {
                public void run() {
                    awaitCandidateWarm(c, attempt + 1, token);
                }
            }, 500L);
        }

        /** playlist 就绪后，等首分片预取完成再起播（非 EO）；超时则 best-effort 起播。 */
        private void awaitFirstSegment(final StreamCandidate c, final int token, final int segAttempt) {
            if (token != liveAttemptToken) {
                return;
            }
            LiveProxy lp = LiveProxy.get();
            if (lp.isEdgeOneLine(c.url) || lp.isFirstSegmentReady(c.url)
                    || segAttempt >= LIVE_FIRST_SEG_WAIT_TICKS) {
                startAfterWarm(c, token);
                return;
            }
            showLoading();
            loading.setText("正在缓冲直播首帧…");
            ui.postDelayed(new Runnable() {
                public void run() {
                    awaitFirstSegment(c, token, segAttempt + 1);
                }
            }, 500L);
        }

        /** 预热（含首分片预取）完成后真正起播；换线时先释放旧内核并留足 settle 时间。 */
        private void startAfterWarm(final StreamCandidate c, final int token) {
            if (token != liveAttemptToken) {
                return;
            }
            if (livePlayAttempts++ > 0) {
                // 先释放旧内核，再留出 mstplayer 清理 DM/STM 的时间；
                // 紧接着 new MediaPlayer() 会 initCheck FAIL（0.5 秒 prepareAsync 失败）。
                releasePlayer();
                showLoading();
                loading.setText("正在切换直播线路…");
                ui.postDelayed(new Runnable() {
                    public void run() {
                        if (token == liveAttemptToken) {
                            playNow(c);
                        }
                    }
                }, LIVE_SWITCH_SETTLE_MS);
            } else {
                playNow(c);
            }
        }

        /** 提前预热紧邻的两条线路（只在起播该线路时触发一次）。 */
        private void prewarmNext(StreamCandidate c) {
            if (plan == null) {
                return;
            }
            for (int i = 0; i < plan.candidates.size() - 1; i++) {
                if (plan.candidates.get(i) == c) {
                    // 入口 302 常被 CDN 反爬拖到 6~33 秒（实测），多预热一条，
                    // 换线时就不必再干等一次「冷启动」。并发控制在 3 条以内，避免 429。
                    LiveProxy.get().warm(plan.candidates.get(i + 1).url);
                    if (i + 2 < plan.candidates.size()) {
                        LiveProxy.get().warm(plan.candidates.get(i + 2).url);
                    }
                    return;
                }
            }
        }

        private void playNow(final StreamCandidate c) {
            if (surfaceReady && surfaceDirty) {
                // 旧实例已经解绑过这个 Surface：先换一块全新的 SurfaceView，
                // 否则新 MediaPlayer 的视频层初始化会超时报 -5003（有声无画）。
                surfaceDirty = false;
                surfaceReady = false;
                pendingCandidate = c;
                replaceSurfaceView();
                return;
            }
            if (surfaceReady) {
                startPlayback(c);
            } else {
                pendingCandidate = c;
            }
        }

        public void launchExternal(final StreamCandidate c) {
            ui.post(new Runnable() {
                public void run() {
                    launchExternalWithFreshSession(c);
                }
            });
        }

        public void notice(final String text) {
            ui.post(new Runnable() {
                public void run() {
                    showNotice(text);
                }
            });
        }

        public void fatal(final FailureReason reason, final String detail) {
            if (externalLaunched) {
                L.w("Player", "已交给系统播放器，忽略内部解码失败：" + detail);
                return;
            }
            ui.post(new Runnable() {
                public void run() {
                    hideLoading();
                    // 4K/10bit 等编码只在真正 prepare/解码时才暴露能力不足：
                    // 此时按 NAS 挡位再降一档重建，而不是直接把失败甩给用户。
                    if (tryDegradeAfterFailure(reason, detail)) {
                        return;
                    }
                    // 降档用尽仍失败，且是明确的解码/渲染类错误：一次性换内核再试。
                    if (tryAlternateEngineFallback(reason, detail)) {
                        return;
                    }
                    releasePlayer();
                    if (!shouldShowFatal(detail)) {
                        return;
                    }
                    showErrorPanel(reason, detail, new Runnable() {
                        public void run() {
                            releasePlayer();
                            startRequested = false;
                            buildPlan();
                        }
                    });
                }
            });
        }
    };


    /** 官方 181 错误面板：全屏覆盖视频层，固定「未知错误」文案 + 重试/退出按钮。
     *  不同失败原因只影响内部日志，面板 UI 本身不随错误类型变化（和官方一致）。 */





    /** 网络类失败走官方 dialog_net_unavailable（650 宽、图标 + 网络异常 + 重试），
     *  其余失败仍走全屏错误面板。 */


    /** 官方 dialog_directlink_tip：504 宽、标题 32 + 说明 24 + 「知道了」。 */

    private void retryError() {
        hideErrorPanel();
        if (retryOnError != null) {
            Runnable r = retryOnError;
            retryOnError = null;
            r.run();
        }
    }

    private boolean shouldShowFatal(String detail) {
        if (fatalShown) {
            L.w("Player", "失败已提示，自动重试不再打断遥控器：" + detail);
            return false;
        }
        fatalShown = true;
        return true;
    }

    /**
     * 交给系统播放器前必须先拿到新的 play_link。
     *
     * 真机 60 秒干净观察：停滞恢复直接把旧 preset.m3u8 交给
     * com.tcl.common.mediaplayer，上游已经 410 Gone，结果 MediaPlayer error(1,0)。
     * 外部播放器既不能附加 Authorization 头，也不会自己换 URL，所以这里在启动前
     * 重新创建会话，并把续期器/会话目录绑定到代理（外部播放期间本地代理仍在续期）。
     */
    private void launchExternalWithFreshSession(final StreamCandidate c) {
        final int generation = planGeneration;
        new Thread(new Runnable() {
            public void run() {
                String freshTmp = "";
                try {
                    MediaUseCases api = App.from(PlayerActivity.this).useCases(cfg);
                    freshTmp = api.refreshPlayLink(cfg, item);
                } catch (Throwable t) {
                    L.w("Player", "外部播放前重建会话失败，沿用原候选：" + t);
                }
                // Java 6 目标兼容：匿名内部类里引用的局部变量必须是 final。
                final String fresh = freshTmp;
                final String target = fresh.length() > 0 ? fresh : c.url;
                ui.post(new Runnable() {
                    public void run() {
                        if (!isCurrentPlan(generation)) {
                            if (fresh.length() > 0) {
                                sessionKeeper.endSessionAsync(fresh);
                            }
                            return;
                        }
                        boolean jellyfin = "JELLYFIN".equalsIgnoreCase(cfg.apiMode);
                        boolean jellyfinExternalProxy = jellyfin
                                && jellyfinRoute.requiresProxyForExternal(c, cfg.baseUrl);
                        AuthProxy px = !jellyfin || jellyfinExternalProxy
                                ? App.from(PlayerActivity.this).proxy(cfg.baseUrl,
                                        api.authorizationHeader(cfg),
                                        jellyfin ? c.requestHeaders
                                                : java.util.Collections.<String, String>emptyMap())
                                : null;
                        String playUrl = target;
                        if (px != null) {
                            px.setSessionKeeper(sessionKeeper);
                            px.setTokenSource(sessionKeeper);
                            if (fresh.length() > 0) {
                                sessionKeeper.endSessionAsync();
                            }
                            if (SessionPolicy.mediaDirOf(target).length() > 0) {
                                px.bindSession(target);
                            } else {
                                sessionKeeper.onSessionBound(target);
                            }
                            playUrl = px.rewrite(target);
                        } else {
                            sessionKeeper.onSessionBound(target);
                        }
                        L.i("Player", "外部播放器使用" + (fresh.length() > 0 ? "新" : "原")
                                + "会话地址 " + android.net.Uri.parse(playUrl).getPath());
                        externalLaunched = true;
                        try {
                            if (player != null && prepared) {
                                lastProgressMs = toAbsolutePositionMs(player.getPositionMs());
                                item.playbackPositionSec = (int) (lastProgressMs / 1000L);
                            }
                        } catch (Throwable ignored) {
                        }
                        releasePlayer();
                        stopSubtitleWork();
                        ui.removeCallbacks(prepareWatchdog);
                        ui.removeCallbacks(progressWatchdog);
                        ui.removeCallbacks(progressTicker);
                        ui.removeCallbacks(subtitleTicker);
                        hideLoading();
                        try {
                            startActivity(systemPlayerIntent(playUrl));
                            Ui.toast(PlayerActivity.this, "已交给系统播放器");
                        } catch (Throwable t) {
                            externalLaunched = false;
                            L.e("Player", "系统播放器启动失败", t);
                            detachPlaybackSession();
                            sessionKeeper.endSessionAsync();
                            host.fatal(FailureReason.PLAYBACK_FAILED, "系统播放器启动失败");
                        }
                    }
                });
            }
        }, "fntv-external-refresh").start();
    }

    // ------------------------------------------------------------------
    // MediaPlayer 生命周期
    // ------------------------------------------------------------------

    /**
     * 外部播放时优先锁定设备自带的系统播放器，不依赖 VLC 之类第三方应用。
     * queryIntentActivities 的结果已按 priority 排序，取第一个带 FLAG_SYSTEM 的
     * 候选即可；找不到（例如某些定制 ROM 把播放器做成非系统应用）就退回默认解析。
     */
    private Intent systemPlayerIntent(String url) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        if (url != null && url.indexOf("m3u8") >= 0) {
            // 直播 HLS 直链：不带 video/* MIME，否则系统播放器会被
            // queryIntentActivities 过滤掉，最终报「系统播放器启动失败」。
            i.setData(Uri.parse(url));
        } else {
            i.setDataAndType(Uri.parse(url), "video/*");
        }
        try {
            PackageManager pm = getPackageManager();
            List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
            for (int k = 0; k < list.size(); k++) {
                ResolveInfo ri = list.get(k);
                if (ri.activityInfo == null || ri.activityInfo.applicationInfo == null) {
                    continue;
                }
                ApplicationInfo ai = ri.activityInfo.applicationInfo;
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                    continue; // 跳过用户安装的第三方播放器
                }
                i.setComponent(new ComponentName(ai.packageName, ri.activityInfo.name));
                L.i("Player", "使用系统自带播放器 " + ai.packageName + "/" + ri.activityInfo.name);
                break;
            }
        } catch (Throwable t) {
            L.w("Player", "未能锁定系统播放器，使用默认解析：" + t);
        }
        return i;
    }

    private void startPlayback(final StreamCandidate c) {
        if (c == null || c.url == null || c.url.length() == 0) {
            if (fallback != null) {
                fallback.onFailure(FailureReason.PLAYBACK_FAILED, "候选流地址为空");
            }
            return;
        }
        bindCandidateSession(c);
        releasePlayer();
        prepared = false;
        seekPending = false;
        seekApplyScheduled = false;
        pendingSeekPositionMs = -1L;
        seekWatchdogGraceUntilMs = 0L;
        engineBuffering = false;
        bufferingSinceMs = 0L;
        bufferUiStalledSinceMs = 0L;
        stalledSinceMs = 0L;
        currentPlaylistUrl = c.url;
        clockPlaylistUrl = withoutLocalPlaylistQueries(c.url);
        lastCandidate = c;
        showLoading();
        loading.setText("正在打开 " + c.source.label() + "…");
        try {
            // 回落标记只对「下一次打开」生效，用掉就清掉；
            // 默认使用启动探测选出的内核（MediaCodec 可用时优先 ExoPlayer）。
            final PlayerEngine engine;
            boolean jellyfinHls = "JELLYFIN".equalsIgnoreCase(cfg.apiMode)
                    && "hls".equalsIgnoreCase(c.protocol);
            if (forceExoEngine || (jellyfinHls && android.os.Build.VERSION.SDK_INT >= 21)) {
                forceExoEngine = false;
                engine = new Exo2Engine(PlayerActivity.this);
            } else if (forcePlatformEngine || jellyfinHls) {
                forcePlatformEngine = false;
                engine = new MediaPlayerEngine(PlayerActivity.this);
            } else {
                engine = EngineFactory.create(PlayerActivity.this);
            }
            player = engine;
            engine.setSoftwareDecode(prefersSoftwareDecode() && engine.supportsSoftwareDecode());
            boolean segmentHeaders = player.supportsHeadersOnSegments();
            if (jellyfinRoute.requiresProxy(c, cfg.baseUrl, false, segmentHeaders)) {
                AuthProxy px = App.from(PlayerActivity.this).proxy(cfg.baseUrl,
                        api.authorizationHeader(cfg), c.requestHeaders);
                if (px != null) {
                    authProxy = px;
                    px.setTokenSource(sessionKeeper);
                    String rewritten = px.rewrite(c.url);
                    if (!rewritten.equals(c.url)) {
                        c.url = rewritten;
                        currentPlaylistUrl = c.url;
                        clockPlaylistUrl = withoutLocalPlaylistQueries(c.url);
                        showNotice("播放器无法为子分片携带鉴权头，已使用本地鉴权代理");
                        L.i("Player", "Jellyfin HLS 主动使用 AuthProxy");
                    }
                }
            }
            final int gen = ++prepareGeneration;
            prepareStartedAt = System.currentTimeMillis();
            L.i("Player", "播放内核=" + engine.name() + " sdk=" + android.os.Build.VERSION.SDK_INT
                    + " gen=" + gen);

            Map<String, String> localHeaders = PlaybackHeaders.forLocalProxy(authProxy, c.url);
            final Map<String, String> headers = localHeaders != null
                    ? localHeaders : PlaybackHeaders.merge(api.authorizationHeader(cfg), c.requestHeaders);
            engine.setListener(new PlayerEngine.Listener() {
                public void onEnginePrepared() {
                    if (player != engine) {
                        return;
                    }
                    ui.removeCallbacks(prepareWatchdog);
                    prepared = true;
                    if (c.session == null || c.session.isEmpty()) {
                        scheduleUnusedSessionCleanup(c);
                    }
                    // 播放已恢复：清掉「只提示一次」的故障标记 + 隐藏错误面板
                    fatalShown = false;
                    hideErrorPanel();
                    recovering = false;
                    if (userPaused) {
                        try {
                            player.pause();
                        } catch (Throwable ignored) {
                        }
                    }
                    lastProgressMs = -1L;
                    stalledTicks = 0;
                    stalledSinceMs = 0L;
                    bufferUiStalledSinceMs = 0L;
                    healthySinceMs = System.currentTimeMillis();
                    // 起播定位由内核在 open() 内完成，这里清空续播锚点
                    resumeAtMs = 0L;
                    hideLoading();
                    // 转码方案说明只在起播阶段有意义
                    noticeClear.run();
                    if (fallback != null) {
                        fallback.onPlaybackStarted();
                    }
                    scheduleProgressCheck();
                    // 官方「在屏幕上显示播放信息」开启时，起播后自动展示浮层
                    if (playerPrefs.getBoolean("info_overlay", false)) {
                        ui.postDelayed(new Runnable() {
                            public void run() {
                                showPlayInfo();
                            }
                        }, 300);
                    }
                    // 起播后 5 秒内字幕对时器不拉播放列表/探测分片：
                    // 这段时间带宽只留给视频分片，避免 115KB m3u8 与首段争抢。
                    if (engine.needsHlsClockCorrection()) {
                        hlsClock.holdOff(5000L);
                    }
                    // 起播（可能带续播 seek）后按真实位置立即定位字幕
                    requestSubtitleFrame();
                    // 首选音频语言需要等内核把音轨填好再匹配
                    ui.postDelayed(new Runnable() {
                        public void run() {
                            applyPreferredAudio();
                        }
                    }, 1200L);
                }

                public void onEngineSeekComplete() {
                    if (player == engine) {
                        long pos = toAbsolutePositionMs(player.getPositionMs());
                        if (SeekSettlePolicy.pendingSeekLanded(seekPending, pos, pendingSeekPositionMs)) {
                            seekPending = false;
                            seekWatchdogGraceUntilMs = SystemClock.elapsedRealtime()
                                    + SEEK_COMPLETE_GRACE_MS;
                        }
                        lastProgressMs = pos;
                        stalledTicks = 0;
                        requestSubtitleFrame();
                    }
                }

                public void onEngineError(FailureReason reason, int what, int extra, String detail) {
                    L.w("Player", "内核错误 " + reason + " what=" + what + " extra=" + extra
                            + " " + detail);
                    // 已释放的旧内核仍可能投递排队中的错误回调，不能算到新方案头上。
                    if (player != engine) {
                        L.i("Player", "忽略已释放内核的错误回调");
                        return;
                    }
                    // 会话过期续期失败时，代理会如实回 410；此刻 onError 与
                    // sessionKeeper 的过期回调可能同时到达。若已经在重建方案，
                    // 这里直接吞掉，避免一边重建一边又切到外部播放器。
                    if (recovering) {
                        L.i("Player", "正在重建播放方案，忽略本次重复错误回调");
                        return;
                    }
                    if (fnosLongSegments && authProxy != null && authProxy.virtualModeFailed()) {
                        long pos = 0L;
                        try {
                            pos = toAbsolutePositionMs(player.getPositionMs());
                        } catch (Throwable ignored) {
                        }
                        usePlaylistWindowFallback(pos);
                        return;
                    }
                    // 同一台内核在释放过程中还会再抛一次 what=-38（实测紧跟在 -5003 后 16ms），
                    // 不拦住会被状态机当成第二次失败，白白烧掉下一条候选。
                    if (failedGeneration == prepareGeneration) {
                        L.i("Player", "同一内核重复错误回调，忽略 " + reason);
                        return;
                    }
                    failedGeneration = prepareGeneration;
                    int failures = directFailureCount(lastCandidate);
                    if (jellyfinRoute.fallbackOnce(lastCandidate, cfg.baseUrl, failures)
                            && startJellyfinProxyFallback("what=" + what + " extra=" + extra)) {
                        return;
                    }
                    if (fallback != null) {
                        fallback.onFailure(reason, "what=" + what + " extra=" + extra);
                    }
                }

                public void onEngineCompletion() {
                    if (player != engine) {
                        return;
                    }
                    long pos = toAbsolutePositionMs(player.getPositionMs());
                    long expected = resolveDurationMs();
                    L.i("Player", "播放结束 pos=" + pos + "ms dur="
                            + expected + "ms autoplay="
                            + playerPrefs.getBoolean("autoplay", true));
                    // MStar 的 HLS 解析器在 2048 个 URL 处会提前回调 completion，
                    // 但底层分片仍可能继续下载。未到服务端总时长时不能清进度、
                    // 连播或弹出结束页，否则长片会在约 68 分钟被提前结束。
                    if (expected > 0L && pos + 10000L < expected) {
                        if (fnosLongSegments && authProxy != null && authProxy.virtualModeFailed()) {
                            usePlaylistWindowFallback(pos);
                            return;
                        }
                        long windowEnd = playlistOffsetMs + FNOS_PLAYLIST_WINDOW_MS;
                        if (!fnosLongSegments && isWindowedFnosPlaylist()
                                && pos >= windowEnd - 15000L
                                && expected > windowEnd + 10000L) {
                            advancePlaylistWindow(pos);
                            return;
                        }
                        long now = SystemClock.elapsedRealtime();
                        if (now - lastPrematureCompletionMs >= 5000L) {
                            lastPrematureCompletionMs = now;
                            L.w("Player", "忽略内核提前结束回调，继续播放 @" + pos
                                    + "ms（总时长 " + expected + "ms）");
                            if (!player.isPlaying()) {
                                player.play();
                            }
                            scheduleProgressCheck();
                        }
                        return;
                    }
                    // 网页端：播放结束向 NAS 回传 ts=0，清除继续观看记录
                    reportOnExit(true);
                    // 自动连播在真实播完时也必须生效：未设片尾时长时片尾跳过不会触发
                    if (!liveMode && playerPrefs.getBoolean("autoplay", true)
                            && autoplayNextEpisode()) {
                        return;
                    }
                    showPlaybackEndedDialog();
                }

                public void onEngineVideoSize(int width, int height) {
                    if (width > 0 && height > 0) {
                        subtitleStorageW = width;
                        subtitleStorageH = height;
                        L.i("Player", "视频分辨率 " + width + "x" + height
                                + "（字幕画布基准，字幕 scale=1）");
                    }
                }

                public void onEngineBuffering(boolean buffering) {
                    if (player != engine) {
                        return;
                    }
                    if (buffering) {
                        if (!engineBuffering) {
                            bufferingSinceMs = SystemClock.elapsedRealtime();
                        }
                        engineBuffering = true;
                        showLoading();
                    } else {
                        engineBuffering = false;
                        bufferingSinceMs = 0L;
                        bufferUiStalledSinceMs = 0L;
                        lastProgressMs = toAbsolutePositionMs(player.getPositionMs());
                        lastTickPosMs = lastProgressMs;
                        stalledTicks = 0;
                        stalledSinceMs = 0L;
                        hideLoading();
                    }
                }
            });
            // 直播没有可续播的位置：给 0 即可，避免厂商播放器把上次进度当成 seek 目标。
            long startPosition = liveMode ? 0L
                    : (resumeAtMs > 0 ? resumeAtMs : item.resumeSeconds * 1000L);
            lastStartPositionMs = startPosition;
            long playerStartPosition = toPlayerPositionMs(startPosition);
            AuthProxy pxOpen = authProxy;
            mediaRequestsAtOpen = pxOpen == null ? 0 : pxOpen.mediaStatus().requests;
            engine.setVideoSurfaceHolder(holder);
            if (liveMode) {
                // 这条线路从现在开始被播放器使用，空闲计时从这里起算
                LiveProxy.get().markPlaying(c.url);
            }
            engine.open(c.url, headers, playerStartPosition);
            ui.removeCallbacks(prepareWatchdog);
            // 直播的失败判据在 LiveProxy 侧（分片连续失败/长时间无字节），
            // 每 1 秒查一次即可快速换线；点播首片本来就慢，沿用 8 秒首查。
            ui.postDelayed(prepareWatchdog, liveMode ? 1000L : PREPARE_FIRST_CHECK_MS);
        } catch (Throwable t) {
            L.e("Player", "打开流失败", t);
            if (fallback != null) {
                fallback.onFailure(FailureReason.PLAYBACK_FAILED, t.toString());
            }
        }
    }

    private boolean startJellyfinProxyFallback(String detail) {
        AuthProxy px = App.from(PlayerActivity.this).proxy(cfg.baseUrl,
                App.from(PlayerActivity.this).useCases(cfg).authorizationHeader(cfg),
                lastCandidate.requestHeaders);
        if (px == null) {
            return false;
        }
        String rewritten = px.rewrite(lastCandidate.url);
        if (rewritten.equals(lastCandidate.url)) {
            return false;
        }
        authProxy = px;
        px.setTokenSource(sessionKeeper);
        lastCandidate.url = rewritten;
        currentPlaylistUrl = rewritten;
        clockPlaylistUrl = withoutLocalPlaylistQueries(rewritten);
        showNotice("直连播放失败，已回退本地鉴权代理");
        L.i("Player", "Jellyfin 直连失败，AuthProxy 回退次数="
                + jellyfinRoute.proxyFallbackCount() + " " + detail);
        startPlayback(lastCandidate);
        return true;
    }

    private int directFailureCount(StreamCandidate candidate) {
        if (candidate == null || (authProxy != null && authProxy.ownsUrl(candidate.url))) return 0;
        String key = candidate.id;
        int count = directFailures.containsKey(key) ? directFailures.get(key) : 0;
        count++;
        directFailures.put(key, Integer.valueOf(count));
        return count;
    }

    private void releasePlayer() {
        ui.removeCallbacks(prepareWatchdog);
        ui.removeCallbacks(progressWatchdog);
        ui.removeCallbacks(applyPendingSeek);
        if (releaseUnusedSessionsTask != null) {
            ui.removeCallbacks(releaseUnusedSessionsTask);
            releaseUnusedSessionsTask = null;
        }
        seekApplyScheduled = false;
        prepareGeneration++;
        // 内核自己按代际丢弃迟到回调；这里只需要通知它停止并释放解码器
        PlayerEngine p = player;
        player = null;
        if (p != null) {
            StackTraceElement[] st = new Throwable().getStackTrace();
            StringBuilder sb = new StringBuilder("releasePlayer(" + p.name() + ") <- ");
            for (int i = 1; i < Math.min(st.length, 7); i++) {
                sb.append(st[i].getMethodName()).append(' ');
            }
            L.d("Player", sb.toString());
            try {
                p.release();
            } catch (Throwable ignored) {
            }
            // 这块 Surface 已经被旧内核解绑过，下一次起播前要整体换 SurfaceView，
            // 否则 MStar 的视频层初始化会 4 秒超时并报 -5003（有声无画）。
            surfaceDirty = true;
        }
        prepared = false;
        // 新会话的分片时间基准可能不同：作废分片定位并立刻重测，但保留上次 skew，
        // 避免每次续期/降档后字幕先错 1~2 秒再跳回来。
        hlsClock.invalidateSegment();
    }

    // ------------------------------------------------------------------
    // Surface + OSD + 遥控器
    // ------------------------------------------------------------------

    public void surfaceCreated(SurfaceHolder h) {
        // 重建 SurfaceView 时旧 Holder 的回调可能迟到，直接丢弃
        if (h != holder) {
            return;
        }
        surfaceReady = true;
        surfaceDirty = false;
        if (player != null) {
            player.setVideoSurfaceHolder(h);
        }
        if (pendingCandidate != null) {
            StreamCandidate c = pendingCandidate;
            pendingCandidate = null;
            startPlayback(c);
        }
        if (planReady) {
            startFallback();
        }
    }

    public void surfaceChanged(SurfaceHolder h, int format, int width, int height) {
        if (h != holder) {
            return;
        }
        // 真机（MStar 4.2.1）：surfaceCreated 时 Surface 可能还没完成 layout，
        // 此时挂视频层会被 setVideoSurfaceTexture 拒绝（-22），解码继续但画面全黑。
        // layout 完成后这里再挂一次；准备阶段由内核自己推迟到 onPrepared。
        if (player != null && h != null
                && h.getSurface() != null && h.getSurface().isValid()) {
            player.setVideoSurfaceHolder(h);
        }
    }

    public void surfaceDestroyed(SurfaceHolder h) {
        if (h != holder) {
            return;
        }
        surfaceReady = false;
        releasePlayer();
    }

    /**
     * 换一块全新的 SurfaceView（同为根 FrameLayout 的第一个子 View，z 序不变）。
     *
     * MStar 4.2.1 实测：旧 MediaPlayer 走 setDisplay(null)+release 之后，
     * 同一个 Surface 交给新实例 setDisplay 时，硬件视频层初始化会等 4 秒后超时，
     * mstplayer 打 "flip first frame timeout" 并抛 -5003；音频照常解码，于是
     * 用户看到「黑屏但有声音」。全新 Surface 上没有这个残留状态，可正常出画。
     */
    private void replaceSurfaceView() {
        ViewGroup parent = surface == null ? null : (ViewGroup) surface.getParent();
        if (parent == null) {
            // 视图已脱离窗口（几乎只在尾帧销毁竞态里出现）：按原 Holder 继续起播
            surfaceReady = true;
            StreamCandidate c = pendingCandidate;
            pendingCandidate = null;
            if (c != null) {
                startPlayback(c);
            }
            return;
        }
        int index = parent.indexOfChild(surface);
        ViewGroup.LayoutParams oldLp = surface.getLayoutParams();
        boolean hadFocus = surface.isFocused();
        parent.removeView(surface);
        SurfaceView fresh = new SurfaceView(this);
        fresh.setId(R.id.player_surface);
        FrameLayout.LayoutParams lp;
        if (oldLp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams old = (FrameLayout.LayoutParams) oldLp;
            lp = new FrameLayout.LayoutParams(old.width, old.height);
            lp.gravity = old.gravity;
            lp.leftMargin = old.leftMargin;
            lp.topMargin = old.topMargin;
            lp.rightMargin = old.rightMargin;
            lp.bottomMargin = old.bottomMargin;
        } else {
            lp = new FrameLayout.LayoutParams(
                    oldLp == null ? ViewGroup.LayoutParams.MATCH_PARENT : oldLp.width,
                    oldLp == null ? ViewGroup.LayoutParams.MATCH_PARENT : oldLp.height);
        }
        fresh.setLayoutParams(lp);
        fresh.setFocusable(true);
        fresh.setFocusableInTouchMode(true);
        parent.addView(fresh, Math.max(0, Math.min(index, parent.getChildCount())));
        surface = fresh;
        holder = fresh.getHolder();
        holder.addCallback(this);
        if (hadFocus) {
            fresh.requestFocus();
        }
        L.i("Player", "已重建 SurfaceView（复用旧 Surface 会导致视频层初始化超时 -5003）");
        // surfaceCreated 会带着 pendingCandidate 起播；2 秒兜底只用于定位问题
        ui.postDelayed(new Runnable() {
            public void run() {
                if (!surfaceReady && pendingCandidate != null) {
                    L.w("Player", "新 SurfaceView 2 秒内未回调 surfaceCreated，继续等待");
                }
            }
        }, 2000L);
    }

    private void showLoading() {
        if (loadingIndicator != null) {
            loadingIndicator.setVisibility(View.VISIBLE);
            loadingIndicator.bringToFront();
        }
        if (loading != null) {
            loading.setVisibility(View.VISIBLE);
            loading.bringToFront();
        }
    }

    private void hideLoading() {
        if (loadingIndicator != null) {
            loadingIndicator.setVisibility(View.GONE);
        }
        if (loading != null) {
            loading.setVisibility(View.GONE);
        }
    }


    private final Runnable seekIndicatorClear = new Runnable() {
        public void run() {
            if (seekIndicator != null) {
                seekIndicator.setVisibility(View.GONE);
            }
        }
    };

    private final Runnable seekHoldStop = new Runnable() {
        public void run() {
            stopSeekHold();
        }
    };

    private final Runnable applyPendingSeek = new Runnable() {
        public void run() {
            seekApplyScheduled = false;
            if (player == null || !prepared || pendingSeekPositionMs < 0L) {
                seekPending = false;
                pendingSeekPositionMs = -1L;
                return;
            }
            long target = pendingSeekPositionMs;
            long playerTarget = toPlayerPositionMs(target);
            if (authProxy != null) {
                authProxy.warmSeek(playerTarget);
            }
            showLoading();
            player.seekTo(playerTarget);
            subtitleSeekGraceUntilMs = SystemClock.elapsedRealtime()
                    + (hlsVtt != null ? 4000L : 800L);
            resetSubtitleTimeline();
            requestSubtitleFrame();
            L.i("Osd", "seek-applied-target=" + target + "ms");
        }
    };

    private void stopSeekHold() {
        seekHeld = false;
        seekDirection = 0;
        seekHoldSeconds = 0;
        lastSeekDownAt = 0L;
        ui.removeCallbacks(seekHoldStop);
        ui.removeCallbacks(applyPendingSeek);
        seekApplyScheduled = false;
    }


    private final Runnable noticeClear = new Runnable() {
        public void run() {
            if (osdNotice != null) {
                osdNotice.setVisibility(View.GONE);
            }
        }
    };

    // ------------------------------------------------------------------
    // 网页端播放器同款 UI：顶栏 / 字幕状态 / 进度条 / 控制栏
    // ------------------------------------------------------------------

    private void bindPlayerChrome() {
        loadingIndicator = findViewById(R.id.player_loading_indicator);
        loading = (TextView) findViewById(R.id.player_loading);
        seekIndicator = findViewById(R.id.player_seek_indicator);
        seekText = (TextView) findViewById(R.id.player_seek_indicator);
        osdNotice = (TextView) findViewById(R.id.osd_notice);
        osdTitle = (TextView) findViewById(R.id.player_osd_title);
        osdTitle.setText(osdTitleText());
        playerSubtitle = (FrameLayout) findViewById(R.id.player_subtitle);
        subtitleImage = new ImageView(this);
        playerSubtitle.addView(subtitleImage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        subtitleImage.setScaleType(ImageView.ScaleType.FIT_XY);
        subtitleImage.setFocusable(false);
        subtitleImage.setClickable(false);

        controllerHost = (FrameLayout) findViewById(R.id.player_controller_host);
        mediaController = new InlineMediaController(this);
        mediaController.setMediaPlayer(mediaControl);
        mediaController.setAnchorView(controllerHost);
        ViewGroup floatingParent = (ViewGroup) mediaController.getParent();
        if (floatingParent != null) floatingParent.removeView(mediaController);
        controllerHost.addView(mediaController, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM));
        mediaController.setPrevNextListeners(new View.OnClickListener() {
            public void onClick(View v) { switchEpisode(-1); }
        }, new View.OnClickListener() {
            public void onClick(View v) { switchEpisode(1); }
        });

        playerPrefs = getSharedPreferences("player_settings", MODE_PRIVATE);
        subOffsetMs = Math.max(-30000L, Math.min(30000L,
                playerPrefs.getLong("subtitle_offset_ms", 0L)));
        subScale = Math.max(0.5f, Math.min(2f,
                playerPrefs.getFloat("subtitle_scale", 1f)));
        subYOffset = Math.max(-400, Math.min(400,
                playerPrefs.getInt("subtitle_y_offset", 0)));
        applySurfaceAspect(playerPrefs.getString("aspect", "默认"));
        surface.setFocusable(true);
        surface.setFocusableInTouchMode(true);
        surface.requestFocus();
    }

    /** 影视 OSD 显示全部可用控件；直播仅保留播放/暂停与画质/线路。 */

    /** 兜底焦点链：只在当前显示、可聚焦且可用的控件之间循环。 */

    /** 展开标签内容区（官方 tab_page_view）：选集 / 画质 / 字幕 / 音频 / 倍速。 */

    /** 焦点离开标签行与列表就收起（从标签移到列表项时不会收起）。 */



    /** OSD 标题上一行：优先显示分集信息，没有时显示当前候选流的分辨率与编码。 */

    /** 当前实际候选流的分辨率与视频编码；不再回退展示原片规格。 */
    private String currentTechnicalLine() {
        int w = 0;
        int h = 0;
        String codec = "";
        if (player != null) {
            w = player.getVideoWidth();
            h = player.getVideoHeight();
        }
        if ((w <= 0 || h <= 0) && lastCandidate != null) {
            w = lastCandidate.width;
            h = lastCandidate.height;
        }
        if (lastCandidate != null) {
            codec = lastCandidate.videoCodec;
        }
        AuthProxy.TsMetadata actual = authProxy == null ? null : authProxy.mediaMetadata();
        if (actual != null) {
            if (!actual.videoPresent) return "无视频轨";
            if (actual.videoCodec.length() > 0) codec = actual.videoCodec;
        }
        String resolution = w > 0 && h > 0 ? w + "×" + h : "未知分辨率";
        String encoding = codec != null && codec.length() > 0 ? prettyCodec(codec) : "未知编码";
        int bitrateKbps = lastCandidate != null && lastCandidate.bitrateKbps > 0
                ? lastCandidate.bitrateKbps : (item == null ? 0 : item.bitrateKbps);
        if (lastCandidate != null
                && lastCandidate.source == StreamSource.NAS_TRANSCODE
                && cfg.transcodeBitrateBps > 0) {
            bitrateKbps = cfg.transcodeBitrateBps / 1000;
        }
        return resolution + " / " + encoding
                + (bitrateKbps > 0 ? " / " + fmtBitrate(bitrateKbps) : "");
    }

    /** 选集页：每行 15 集、每页最多两行，当前集用选中态标记。 */



    /** 设置页：左列参数组（40px 图标槽 + 文字，行距 88），右列按选中组渲染子项。 */


    /** 选中态与焦点色由主题 selector 管理，焦点描边不改变行几何。 */




    /** 片头/片尾时长行：右侧显示「未设置」或「X 分 Y 秒 ›」，点击打开官方几何对话框。 */

    /** 官方按「剧名」记忆片头/片尾时长（对话框里的生效范围即当前剧集）。 */
    private String trailerScope() {
        String t = item == null ? "" : item.title;
        if (t == null || t.length() == 0) {
            t = item == null ? "unknown" : item.guid;
        }
        return t;
    }

    private String trailerKey(boolean outro) {
        return (outro ? "trailer_outro_" : "trailer_intro_") + trailerScope();
    }

    private int trailerSeconds(boolean outro) {
        return playerPrefs.getInt(trailerKey(outro), 0);
    }

    private void setTrailerSeconds(boolean outro, int seconds) {
        playerPrefs.edit().putInt(trailerKey(outro), Math.max(0, seconds)).commit();
    }

    private static String durationText(int seconds) {
        int s = Math.max(0, seconds);
        return (s / 60) + " 分 " + (s % 60) + " 秒";
    }

    private String trailerText(boolean outro) {
        int s = trailerSeconds(outro);
        return (s <= 0 ? "未设置" : durationText(s)) + " ›";
    }

    private int playedSeconds() {
        try {
            return player != null && prepared
                    ? (int) (toAbsolutePositionMs(player.getPositionMs()) / 1000L) : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private int remainingSeconds() {
        try {
            if (player == null || !prepared) {
                return 0;
            }
            return (int) Math.max(0L,
                    (resolveDurationMs() - toAbsolutePositionMs(player.getPositionMs())) / 1000L);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 片头/片尾时长设置：按官方 204 对话框几何（800×579，居中）还原。 */






    // ------------------------------------------------------------------
    // 官方播放信息浮层（play_info_view / view_play_info）
    // ------------------------------------------------------------------

    /** 显示浮层：收起 OSD，焦点落在「关闭」（官方面板唯一可聚焦控件）。 */

    /** 关闭浮层并把焦点还给画面，遥控器不会丢焦点。 */

    /** 按官方 view_play_info 的列宽与行序填充：左侧播放/视频/音频、第二列解码、分隔线、
     *  媒体源信息、视频块、音频块。取不到的运行期指标（缓冲/丢帧/文件大小）不显示行。 */

    /** 转码原因：走 NAS 代理播放时按官方文案给出（能力探测选档触发转码）。 */
    private String transcodeReason() {
        return activeQualityValue.length() > 0 && !"auto".equalsIgnoreCase(activeQualityValue)
                ? "根据视频质量设置降低码率" : "视频格式转换";
    }


    /** 官方小标题（媒体源信息 / 视频 / 音频）：28px 粗体白色。 */

    /** 官方 item_player_info：键 24px #CCFFFFFF，值粗体白色；行间距 12px。 */

    private static String fmtBitrate(int kbps) {
        if (kbps >= 1000) {
            return String.format(java.util.Locale.US, "%.1f Mbps", kbps / 1000f);
        }
        return kbps + " Kbps";
    }

    private static String trimFloat(float f) {
        return String.format(java.util.Locale.US, f == Math.round(f) ? "%.0f" : "%.2f", f);
    }

    private static String prettyCodec(String codec) {
        if (codec == null) {
            return "";
        }
        String c = codec.toLowerCase(java.util.Locale.US);
        if (c.indexOf("hevc") >= 0 || c.indexOf("h265") >= 0 || c.indexOf("265") >= 0) {
            return "HEVC";
        }
        if (c.indexOf("avc") >= 0 || c.indexOf("h264") >= 0 || c.indexOf("264") >= 0) {
            return "H.264";
        }
        if (c.indexOf("av1") >= 0) {
            return "AV1";
        }
        if (c.indexOf("vp9") >= 0) {
            return "VP9";
        }
        if (c.indexOf("aac") >= 0) {
            return "AAC";
        }
        if (c.indexOf("eac3") >= 0 || c.indexOf("e-ac-3") >= 0) {
            return "E-AC-3";
        }
        if (c.indexOf("ac3") >= 0 || c.indexOf("ac-3") >= 0) {
            return "AC3";
        }
        if (c.indexOf("flac") >= 0) {
            return "FLAC";
        }
        if (c.indexOf("opus") >= 0) {
            return "Opus";
        }
        if (c.indexOf("mp3") >= 0) {
            return "MP3";
        }
        return codec.toUpperCase(java.util.Locale.US);
    }


    /** 高级页三列（204 实测）：副项列 x=520（行 676/764/852），右列 x=1200 宽 640；
     *  图像显示先显示提示文案（高 122）再列选项，声道/音频直通直接从列顶排。 */

    /** 按当前副项重建右列：图像显示带三行提示（结束后选项从 y=798 起）。 */


    /** 左右列内容超过 364 高时，按焦点行整体上移（官方 ScrollView 滚动行为）。 */

    /**
     * 把 row 滚动到 clip 的 364px 可视区内：
     * 内容不超出时保持自然位置（官方画面比例等四行正好放下，不滚动）；
     * 内容超出时把焦点行垂直居中（官方连播列实测：开启 745 / 关闭 818 /
     * 片头 872 / 片尾 960），再钳制到 [最大上滚量, 0]，避免回退时卡在负偏移。
     */



    /** 画面比例：重设 SurfaceView 的实际画布并居中，硬件视频层按完整缓冲缩放。 */
    private void applySurfaceAspect(String value) {
        if (surface == null) {
            return;
        }
        ViewGroup parent = (ViewGroup) surface.getParent();
        int pw = parent == null ? 0 : parent.getWidth();
        int ph = parent == null ? 0 : parent.getHeight();
        if (pw <= 0 || ph <= 0) {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            pw = dm.widthPixels;
            ph = dm.heightPixels;
        }
        float target = 0f;
        if ("4:3".equals(value)) {
            target = 4f / 3f;
        } else if ("16:9".equals(value)) {
            target = 16f / 9f;
        } else if ("21:9".equals(value)) {
            target = 21f / 9f;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surface.getLayoutParams();
        lp.gravity = android.view.Gravity.CENTER;
        if (target <= 0f) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.leftMargin = 0;
            lp.topMargin = 0;
            lp.rightMargin = 0;
            lp.bottomMargin = 0;
        } else {
            int w;
            int h;
            if ((float) pw / ph > target) {
                h = ph;
                w = Math.round(h * target);
            } else {
                w = pw;
                h = Math.round(w / target);
            }
            lp.width = w;
            lp.height = h;
            lp.leftMargin = (pw - w) / 2;
            lp.topMargin = (ph - h) / 2;
            lp.rightMargin = pw - w - lp.leftMargin;
            lp.bottomMargin = ph - h - lp.topMargin;
        }
        surface.setScaleX(1f);
        surface.setScaleY(1f);
        surface.setLayoutParams(lp);
        L.i("Player", "aspect=" + value + " surface=" + lp.width + "x" + lp.height
                + " margin=" + lp.leftMargin + "," + lp.topMargin);
    }




    /** 设置页列号：0 左组列 / 1 高级副项列 / 2 选项列。 */

    /** 设置页 ←/→：左组 → 高级副项（无副项则选项）→ 选项；反向逐级回退。 */


    /** 某一列的可见行（按 tabListItems 顺序），用于设置页上下移动。 */

    /**
     * 上次停留的设置项（官方焦点记忆）。右列会随高级副项重建，
     * 视图引用可能已失效，因此再按「列 + 列内下标」从当前列表里取。
     */

    /** 画质列表：自动 + NAS 挡位，当前选择打勾；应用后重建会话并保留焦点。 */

    /** 字幕页：官方左列「选择字幕 / 调整字幕」+ 右侧列表（轨道、调整项、添加字幕）。 */

    /** 字幕页左列与右列表缩进：字幕页左列 400、右列表 x=520 宽 1320；其他标签恢复 385/1150。 */


    /** 官方「调整字幕」子菜单：调整位置 / 调整大小 / 调整偏移 / 重置。 */

    // ------------------------------------------------------------------
    // 官方字幕调整弹窗（dialog_subtitle_adjust_offset / size / position）
    // ------------------------------------------------------------------


    /** 偏移/位置：60px 数字 + 左右（上下）箭头 + 32px 操作提示，官方右下 437×300 面板。 */

    /** 大小：官方右侧 260×520 列表，90%/100%/125%/150%/200%。 */




    private void saveSubtitleAdjust() {
        if (playerPrefs == null) {
            return;
        }
        playerPrefs.edit()
                .putLong("subtitle_offset_ms", subOffsetMs)
                .putFloat("subtitle_scale", subScale)
                .putInt("subtitle_y_offset", subYOffset)
                .apply();
    }

    private void refreshSubtitleGeometry() {
        if (!hasLastSubtitleRect || subtitleImage == null || playerSubtitle == null
                || subtitleImage.getDrawable() == null) {
            return;
        }
        int w = playerSubtitle.getWidth();
        int h = playerSubtitle.getHeight();
        if (w <= 0 || h <= 0) {
            w = surface != null ? surface.getWidth() : 0;
            h = surface != null ? surface.getHeight() : 0;
        }
        applySubtitleGeometry(w, h);
    }

    private void applySubtitleGeometry(int w, int h) {
        if (!hasLastSubtitleRect || subtitleImage == null || lastSubtitleRect.isEmpty()) {
            return;
        }
        int rw = Math.max(1, Math.round(lastSubtitleRect.width() * subScale));
        int rh = Math.max(1, Math.round(lastSubtitleRect.height() * subScale));
        int rl = lastSubtitleRect.left + (lastSubtitleRect.width() - rw) / 2;
        int rt = lastSubtitleRect.top + (lastSubtitleRect.height() - rh) + subYOffset;
        if (rt < 0) {
            rt = 0;
        }
        if (w > 0 && rt + rh > h) {
            rt = Math.max(0, h - rh);
        }
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) subtitleImage.getLayoutParams();
        if (lp.width != rw || lp.height != rh || lp.leftMargin != rl || lp.topMargin != rt) {
            lp.width = rw;
            lp.height = rh;
            lp.leftMargin = rl;
            lp.topMargin = rt;
            subtitleImage.setLayoutParams(lp);
        }
    }


    // ------------------------------------------------------------------
    // 官方字幕弹窗：添加字幕 / 搜索字幕 / 添加 NAS 字幕文件 / 删除字幕
    // 官方客户端在本机把设计稿 1920 宽当作 density=1，因此布局 dp 值与字号 sp
    // 都直接当 px 用；这里统一用 COMPLEX_UNIT_PX，避免 240dpi 下被放大 1.5 倍。
    // ------------------------------------------------------------------

    private String subtitleSearchLan = "zh";




    /** 官方 dp/sp 数值在本机当作 px 用；统一入口避免再写出 SP 缩放。 */



    /** 弹窗按钮统一使用 Holo Button，并在动作前关闭当前弹窗。 */

    /** 官方 dialog_add_subtitle_action：504 宽、标题 32、三个 66 高按钮。 */

    /** 字幕操作按钮统一使用 Holo Button。 */

    /** 官方 dialog_search_subtitle：1260×940、语言按钮 + 结果列表。 */

    /** 官方 dialog_subtitle_language：392 宽下拉列表，勾选当前语言。 */

    private String subtitleLanLabel() {
        return "zh".equals(subtitleSearchLan) ? "简体中文" : "English";
    }

    /** 异步请求在线字幕并填充结果列表。 */

    /** Holo 空态：图标 + 24sp 说明；搜索中只显示文案。 */

    /** 官方 item_search_subtitle：92 高、左右 40、底部 12。 */



    /** 官方「添加 NAS 字幕文件」：浏览授权目录，选中字幕后 PUT /subtitle/mark。 */

    /** 当前浏览的 NAS 目录；null 表示还在授权根目录（可能展示多个根）。 */
    /** 授权根目录：返回到根之上会触发 Permission Error，直接关闭弹窗。 */
    /** NAS 浏览弹窗的关闭按钮，出错时把焦点放到这里，避免焦点丢失。 */

    /** 载入目录：path 为空时先取授权根目录。 */




    /** 官方 item_nas_file：92 高、padding 16、60×60 图标、28 粗体文件名。 */

    private static String joinPath(String dir, String name) {
        if (dir == null || dir.length() == 0) {
            return "/" + name;
        }
        return dir.endsWith("/") ? dir + name : dir + "/" + name;
    }

    private static String parentPath(String dir) {
        if (dir == null || dir.length() == 0 || "/".equals(dir)) {
            return null;
        }
        String p = dir.endsWith("/") ? dir.substring(0, dir.length() - 1) : dir;
        int at = p.lastIndexOf('/');
        return at <= 0 ? "/" : p.substring(0, at);
    }

    /** 是否仍在授权根目录之下（含根目录本身）。 */

    private void markNasSubtitle(final String filepath) {
        dismissPlayerDialog();
        Ui.toast(this, "正在添加字幕…");
        new Thread(new Runnable() {
            public void run() {
                String err = null;
                try {
                    List<String> paths = new ArrayList<String>();
                    paths.add(filepath);
                    api.markSubtitles(cfg, item.mediaGuid, paths);
                } catch (Throwable t) {
                    err = t.getMessage();
                    L.w("Player", "NAS 字幕标记失败：" + t);
                }
                final String error = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (error != null) {
                            Ui.toast(PlayerActivity.this, "添加字幕失败：" + error);
                        } else {
                            Ui.toast(PlayerActivity.this, "字幕已添加");
                            showNotice("字幕已添加");
                        }
                    }
                });
            }
        }, "fntv-sub-mark").start();
    }

    /** 重新拉取 subtitle_streams 并刷新当前字幕页。 */

    /** 官方 dialog_subtitle_delete：标题 + 文件名 + 删除/取消。 */

    private void deleteSubtitleTrack(final SubtitleTrack track) {
        dismissPlayerDialog();
        new Thread(new Runnable() {
            public void run() {
                String err = null;
                try {
                    api.deleteSubtitle(cfg, track.guid);
                } catch (Throwable t) {
                    err = t.getMessage();
                    L.w("Player", "删除字幕失败：" + t);
                }
                final String error = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (error != null) {
                            Ui.toast(PlayerActivity.this, "删除字幕失败：" + error);
                            return;
                        }
                        if (activeSubtitle != null && track.guid.equals(activeSubtitle.guid)) {
                            disableSubtitles();
                        }
                        Ui.toast(PlayerActivity.this, "字幕已删除");
                        showNotice("字幕已删除");
                    }
                });
            }
        }, "fntv-sub-del").start();
    }

    /** 音频列表：来自内核暴露的音轨，默认勾选当前音轨。 */

    /** 倍速列表：官方 0.5 / 0.75 / 1.0 / 1.25 / 1.5x。 */

    private static String formatSpeed(float speed) {
        if (Math.abs(speed - Math.round(speed)) < 0.01f) {
            return ((int) Math.round(speed)) + ".0x";
        }
        return speed + "x";
    }

    /** 官方倍速标签直接显示当前倍速（1.0x 时仍显示「倍速」，204 实测）。 */


    /** 列表重建会移除当时聚焦的行；这里把焦点放回左列、标签或新列表首行，避免焦点丢失。 */

    /** 统一 Holo 菜单行：选中勾选与焦点描边互不改变几何。 */





    /** Keep the transport icon aligned with startup, resume and engine-driven changes. */

    private void togglePlay() {
        L.i("Osd", "togglePlay requested prepared=" + (player != null && prepared));
        if (player == null || !prepared) {
            return;
        }
        if (player.isPlaying()) {
            player.pause();
            userPaused = true;
            bufferUiStalledSinceMs = 0L;
            hideLoading();
        } else {
            player.play();
            userPaused = false;
            lastProgressMs = -1L;
            stalledTicks = 0;
            scheduleProgressCheck();
        }
        // 暂停/继续后按当前位置立即重绘，避免画面恢复而字幕仍停在上一帧
        requestSubtitleFrame();
    }

    /** 左右键：单击 ±10 秒，长按重复事件累计显示总时长；只亮页面内提示，不唤出 OSD。 */
    private void seekBy(int seconds, int displaySeconds) {
        L.i("Osd", "seek-key=" + seconds
                + " prepared=" + (player != null && prepared) + " live=" + liveMode);
        if (player == null || !prepared || liveMode) {
            return; // 直播流没有时长，左右键不做无效 seek
        }
        long currentPos = toAbsolutePositionMs(player.getPositionMs());
        long basePos = seekPending && pendingSeekPositionMs >= 0L
                ? pendingSeekPositionMs : currentPos;
        long pos = basePos + seconds * 1000L;
        long dur = resolveDurationMs();
        long target = Math.max(0L, Math.min(pos, dur > 0 ? dur : pos));
        if (!fnosLongSegments && isWindowedFnosPlaylist()) {
            int targetWindow = (int) (target / FNOS_PLAYLIST_WINDOW_MS);
            if (targetWindow != playlistWindow) {
                switchPlaylistWindow(targetWindow, target);
                showSeekIndicator(displaySeconds);
                return;
            }
        }
        seekPending = true;
        pendingSeekPositionMs = target;
        seekStartedAtMs = SystemClock.elapsedRealtime();
        seekWatchdogGraceUntilMs = seekStartedAtMs + SEEK_COMPLETE_GRACE_MS;
        lastProgressMs = -1L;
        stalledTicks = 0;
        stalledSinceMs = 0L;
        if (sessionKeeper != null) {
            sessionKeeper.updatePosition(target);
        }
        if (authProxy != null) {
            authProxy.setStartPositionMs(toPlayerPositionMs(target));
        }
        subtitleSeekGraceUntilMs = SystemClock.elapsedRealtime()
                + (hlsVtt != null ? 4000L : 800L);
        // 记录跳转前的基准：新位置首句字幕的延迟要跟这里对齐排查
        // （旧 skew 是否被保留、跳转前预取到哪一段）。
        L.i("SubSync", "seek→" + seconds + "s 起点=" + currentPos
                + "ms 目标=" + target + "ms 旧skew=" + hlsClock.skewMs() + "ms " + hlsClock.describe()
                + (hlsVtt != null ? " " + hlsVtt.stats() : ""));
        ui.removeCallbacks(applyPendingSeek);
        seekApplyScheduled = true;
        ui.postDelayed(applyPendingSeek, SEEK_APPLY_DEBOUNCE_MS);
        showSeekIndicator(displaySeconds);
    }

    // ------------------------------------------------------------------
    // OSD 状态机：仅上/下键唤出，焦点落在暂停键；3 秒无操作或返回键收起。左右键只做页面内 seek 提示。
    // ------------------------------------------------------------------



    /** 唤出平台 MediaController。 */
    private void showOsd() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            ui.post(new Runnable() {
                public void run() { showOsd(); }
            });
            return;
        }
        if (mediaController != null) mediaController.show();
    }


    /** 收起控制器：焦点交回画面，但不改动播放状态。 */
    private void collapseOsd() {
        if (mediaController != null && mediaController.isShowing()) {
            mediaController.hide();
        }
        if (surface != null) surface.requestFocus();
    }

    /** 返回控件的简短名称，用于 OSD 焦点诊断日志。 */

    /** 当前「仍存在且可见」的 OSD 控件清单，用于验证焦点链没有残留项。 */

    /** 控件是否仍在焦点表内、且当前可见可聚焦。 */


    /** OSD 唤出后优先聚焦播放/暂停，直播隐藏进度条时也有有效落点。 */

    // ------------------------------------------------------------------
    // 原生播放器菜单与对话框：全部由系统 AlertDialog 承载。
    // ------------------------------------------------------------------

    private void dismissPlayerDialog() {
        if (activeDialog != null && activeDialog.isShowing()) activeDialog.dismiss();
        activeDialog = null;
    }

    private void showMenu(AlertDialog.Builder builder) {
        dismissPlayerDialog();
        activeDialog = builder.create();
        activeDialog.show();
    }

    /** 功能菜单：所有播放器入口都从这里进入。 */
    private void showOptions() {
        if (activeDialog != null && activeDialog.isShowing()) return;
        String[] options = {"选集", "画质", "字幕", "音轨", "倍速", "设置", "播放信息",
                "切换为 NAS 解码流", "重新加载播放方案", "重新检测设备能力", "返回片库"};
        showMenu(new AlertDialog.Builder(this)
                .setTitle("播放器功能")
                .setItems(options, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) showEpisodesMenu();
                        else if (which == 1) showQualityMenu();
                        else if (which == 2) showSubtitleMenu();
                        else if (which == 3) showAudioMenu();
                        else if (which == 4) showSpeedMenu();
                        else if (which == 5) showSettingsMenu();
                        else if (which == 6) showPlayInfo();
                        else if (which == 7) {
                            if (fallback == null) return;
                            fallback.onFailure(FailureReason.DECODER_ERROR, "用户在菜单里手动切换");
                        } else if (which == 8) {
                            releasePlayer();
                            stallRecoveries = 0;
                            degradeLevel = 0;
                            resumeAtMs = 0L;
                            playlistWindow = 0;
                            playlistOffsetMs = 0L;
                            userPaused = false;
                            startRequested = false;
                            buildPlan();
                        } else if (which == 9) {
                            App.from(PlayerActivity.this).config().invalidateCapability();
                            Intent intent = new Intent(PlayerActivity.this, BootstrapActivity.class);
                            intent.putExtra("redetect", true);
                            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                            startActivity(intent);
                            finish();
                        } else if (which == 10) {
                            finish();
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showAudioMenu() {
        final List<String> labels = player == null
                ? new ArrayList<String>() : player.audioTrackLabels();
        if (labels.isEmpty()) labels.add("默认音轨");
        final int current = player == null ? 0 : player.currentAudioTrack();
        showMenu(new AlertDialog.Builder(this)
                .setTitle(R.string.audio)
                .setSingleChoiceItems(labels.toArray(new String[labels.size()]), current,
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                if (player != null) player.selectAudioTrack(which);
                                showNotice("音轨：" + labels.get(which));
                                dialog.dismiss();
                            }
                        })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showSpeedMenu() {
        final float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f};
        String[] labels = new String[speeds.length];
        int selected = 2;
        float current = player == null ? 1f : player.getSpeed();
        for (int i = 0; i < speeds.length; i++) {
            labels[i] = formatSpeed(speeds[i]);
            if (Math.abs(current - speeds[i]) < 0.01f) selected = i;
        }
        showMenu(new AlertDialog.Builder(this)
                .setTitle(R.string.speed)
                .setSingleChoiceItems(labels, selected, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (player != null && player.supportsSpeed()) {
                            player.setSpeed(speeds[which]);
                            showNotice("倍速：" + formatSpeed(speeds[which]));
                        } else {
                            Ui.toast(PlayerActivity.this, "当前内核不支持倍速");
                        }
                        dialog.dismiss();
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showSettingsMenu() {
        String[] items = {"自动连播", "片头时长", "片尾时长", "画面比例", "播放信息", "解码方式", "高级"};
        showMenu(new AlertDialog.Builder(this)
                .setTitle(R.string.title_settings)
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) showAutoplayDialog();
                        else if (which == 1) showTrailerDialog(false);
                        else if (which == 2) showTrailerDialog(true);
                        else if (which == 3) showAspectDialog();
                        else if (which == 4) showPlayInfo();
                        else if (which == 5) showDecodeDialog();
                        else showAdvancedDialog();
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showAutoplayDialog() {
        final boolean current = playerPrefs.getBoolean("autoplay", true);
        showMenu(new AlertDialog.Builder(this)
                .setTitle("自动连播")
                .setSingleChoiceItems(new String[] {"开启", "关闭"}, current ? 0 : 1,
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                playerPrefs.edit().putBoolean("autoplay", which == 0).commit();
                                dialog.dismiss();
                            }
                        })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showAspectDialog() {
        final String[] values = {"默认", "4:3", "16:9", "21:9"};
        String current = playerPrefs.getString("aspect", "默认");
        int selected = 0;
        for (int i = 0; i < values.length; i++) if (values[i].equals(current)) selected = i;
        showMenu(new AlertDialog.Builder(this)
                .setTitle("画面比例")
                .setSingleChoiceItems(values, selected, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        playerPrefs.edit().putString("aspect", values[which]).commit();
                        applySurfaceAspect(values[which]);
                        dialog.dismiss();
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private boolean prefersSoftwareDecode() {
        return playerPrefs != null && "软解".equals(playerPrefs.getString("decode", "硬解"));
    }

    private boolean exoEngineUsable() {
        if (EngineFactory.isEngineBroken(EngineSelector.EXO_PLAYER2)) {
            return false;
        }
        return forceExoEngine || EngineSelector.EXO_PLAYER2.equals(EngineSelector.engine());
    }

    private boolean softwareDecodeSelectable() {
        if (player != null) {
            return player.supportsSoftwareDecode();
        }
        return Exo2Engine.isFfmpegAvailable() && exoEngineUsable();
    }

    private boolean forceAudioPassthrough() {
        return playerPrefs != null
                && "强制开启".equals(playerPrefs.getString("audio_passthrough", "自动"));
    }

    private Set<String> extraAudioCodecs() {
        Set<String> codecs = new LinkedHashSet<String>();
        if (prefersSoftwareDecode() && exoEngineUsable() && Exo2Engine.isFfmpegAvailable()) {
            codecs.addAll(Exo2Engine.ffmpegAudioCodecs());
        }
        if (forceAudioPassthrough()) {
            codecs.add("ac3");
            codecs.add("eac3");
        }
        return codecs;
    }

    private void showDecodeDialog() {
        final boolean softOk = softwareDecodeSelectable();
        final String[] values = softOk ? new String[] {"硬解", "软解"} : new String[] {"硬解"};
        String current = softOk ? playerPrefs.getString("decode", "硬解") : "硬解";
        int selected = 0;
        for (int i = 0; i < values.length; i++) if (values[i].equals(current)) selected = i;
        showMenu(new AlertDialog.Builder(this)
                .setTitle("解码方式")
                .setSingleChoiceItems(values, selected, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        playerPrefs.edit().putString("decode", values[which]).commit();
                        dialog.dismiss();
                        rebuildPlayback("解码方式：" + values[which]);
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showAdvancedDialog() {
        showMenu(new AlertDialog.Builder(this)
                .setTitle("高级")
                .setItems(new String[] {"图像显示", "声道", "音频直通"},
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) showAdvancedValueDialog("image_mode",
                                        new String[] {"自动", "SDR", "HDR"});
                                else if (which == 1) showAdvancedValueDialog("audio_channel",
                                        new String[] {"立体声", "环绕声"});
                                else showAdvancedValueDialog("audio_passthrough",
                                        new String[] {"自动", "强制开启", "关闭"});
                            }
                        })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showAdvancedValueDialog(final String key, final String[] values) {
        String current = playerPrefs.getString(key, values[0]);
        int selected = 0;
        for (int i = 0; i < values.length; i++) if (values[i].equals(current)) selected = i;
        showMenu(new AlertDialog.Builder(this)
                .setTitle(key)
                .setSingleChoiceItems(values, selected, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        playerPrefs.edit().putString(key, values[which]).commit();
                        dialog.dismiss();
                        if ("audio_passthrough".equals(key)) {
                            if ("强制开启".equals(values[which])) {
                                Ui.toast(PlayerActivity.this, "已强制音频直通；若无声请切回自动");
                            } else if ("关闭".equals(values[which])) {
                                Ui.toast(PlayerActivity.this, "已关闭强制直通，恢复设备能力自动判定");
                            }
                        }
                        rebuildPlayback("高级设置已更新");
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showTrailerDialog(final boolean outro) {
        final SeekBar seek = new SeekBar(this);
        seek.setMax(720);
        seek.setProgress(trailerSeconds(outro) / 5);
        final TextView value = new TextView(this);
        value.setText(durationText(seek.getProgress() * 5));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding),
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_top),
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding),
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_none));
        content.addView(value);
        content.addView(seek, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                value.setText(durationText(progress * 5));
            }

            public void onStartTrackingTouch(SeekBar bar) {
            }

            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        showMenu(new AlertDialog.Builder(this)
                .setTitle(outro ? "片尾时长" : "片头时长")
                .setView(content)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        setTrailerSeconds(outro, seek.getProgress() * 5);
                    }
                })
                .setNeutralButton("设为当前" + (outro ? "剩余" : "播放") + "时间",
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                setTrailerSeconds(outro, outro ? remainingSeconds() : playedSeconds());
                            }
                        })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showPlayInfo() {
        showMenu(new AlertDialog.Builder(this)
                .setTitle(R.string.play_info)
                .setView(buildPlayInfoView())
                .setPositiveButton(R.string.close, null));
    }

    private View buildPlayInfoView() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding),
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_vertical),
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding),
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_vertical));
        scroll.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        String decode = player != null && player.isAudioSoftwareDecode() ? "软解" : "硬解";
        addInfoLine(column, "播放类型", currentTechnicalLine());
        addInfoLine(column, "解码方式", decode);
        addInfoLine(column, "转码原因", transcodeReason());
        addInfoLine(column, "码率", lastCandidate == null ? "" : fmtBitrate(lastCandidate.bitrateKbps));
        addInfoLine(column, "视频编码", lastCandidate == null ? "" : prettyCodec(lastCandidate.videoCodec));
        addInfoLine(column, "音频编码", lastCandidate == null ? "" : prettyCodec(lastCandidate.audioCodec));
        addInfoLine(column, "分辨率", lastCandidate == null ? ""
                : lastCandidate.width + "×" + lastCandidate.height);
        return scroll;
    }

    private void addInfoLine(LinearLayout parent, String key, String value) {
        TextView line = new TextView(this);
        line.setText(key + "：" + (value == null ? "" : value));
        line.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        line.setPadding(
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_none),
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_vertical),
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_none),
                getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_vertical));
        parent.addView(line, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void showEpisodesMenu() {
        if (!episodesLoaded) {
            showNotice("正在读取剧集…");
            return;
        }
        if (siblingEpisodes.size() <= 1) {
            Ui.toast(this, "当前条目没有选集");
            return;
        }
        String[] labels = new String[siblingEpisodes.size()];
        for (int i = 0; i < siblingEpisodes.size(); i++) {
            MediaItem ep = siblingEpisodes.get(i);
            labels[i] = episodeTitleText(ep, i + 1);
        }
        showMenu(new AlertDialog.Builder(this)
                .setTitle("选集")
                .setSingleChoiceItems(labels, episodeAt, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        if (which == episodeAt) return;
                        openEpisode(siblingEpisodes.get(which));
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showQualityMenu() {
        if (nasQualities.isEmpty()) {
            Ui.toast(this, "当前设备无可用的清晰度挡位");
            loadNasLevels();
            return;
        }
        final List<String> values = new ArrayList<String>();
        final List<String> labels = new ArrayList<String>();
        values.add("");
        labels.add("自动（原画优先）");
        for (int i = 0; i < nasQualities.size(); i++) {
            QualityLevel q = nasQualities.get(i);
            values.add(q.value);
            labels.add(q.label);
        }
        L.i("Player", "quality-menu usable=" + nasQualities.size()
                + " items=" + labels.size() + " values=" + joinCsv(values));
        showMenu(new AlertDialog.Builder(this)
                .setTitle("清晰度 · 当前 " + qualityLabel + " · 本机可选 " + nasQualities.size() + " 档")
                .setItems(labels.toArray(new String[labels.size()]),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                String v = values.get(which);
                                activeQualityValue = v;
                                qualityLabel = v.length() == 0 ? "自动" : labels.get(which);
                                // 画质变化 → 线路挡位随 NAS 重新同步
                                routesSyncedSignature = null;
                                selectQuality(v);
                            }
                        })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showRouteMenu() {
        new Thread(new Runnable() {
            public void run() {
                final List<RouteOption> fresh = new ArrayList<RouteOption>();
                try {
                    fresh.addAll(api.liveRoutes(cfg, item));
                } catch (Throwable t) {
                    L.w("Player", "线路挡位刷新失败：" + t);
                }
                ui.post(new Runnable() {
                    public void run() {
                        if (destroyed) return;
                        if (!fresh.isEmpty()) {
                            syncRoutesFromNas(fresh);
                            routesSyncedSignature = qualitySignature;
                        }
                        openRouteDialog();
                    }
                });
            }
        }, "fntv-routes").start();
    }

    private void openRouteDialog() {
        if (nasRoutes.isEmpty()) {
            Ui.toast(this, "暂无可切换线路");
            return;
        }
        String[] labels = new String[nasRoutes.size()];
        for (int i = 0; i < nasRoutes.size(); i++) {
            RouteOption r = nasRoutes.get(i);
            labels[i] = r.displayName() + (r.guid.equals(currentRouteGuid) ? " ✓" : "");
        }
        showMenu(new AlertDialog.Builder(this)
                .setTitle("线路选择 · 当前 " + (routeLabel.length() > 0 ? routeLabel : "自动")
                        + " · NAS 共 " + nasRoutes.size() + " 条")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        switchLiveRoute(nasRoutes.get(which));
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showSubtitleMenu() {
        new Thread(new Runnable() {
            public void run() {
                final List<SubtitleTrack> tracks = new ArrayList<SubtitleTrack>();
                try {
                    tracks.addAll(api.listSubtitles(cfg, item));
                } catch (Throwable t) {
                    L.w("Player", "字幕列表读取失败：" + t);
                }
                ui.post(new Runnable() {
                    public void run() {
                        if (destroyed) return;
                        String current = activeSubtitle == null ? "" : activeSubtitle.guid;
                        final List<String> labels = new ArrayList<String>();
                        int selected = 0;
                        labels.add("关闭字幕" + (current.length() == 0 ? " ✓" : ""));
                        for (int i = 0; i < tracks.size(); i++) {
                            SubtitleTrack track = tracks.get(i);
                            if (track.guid.equals(current)) selected = i + 1;
                            labels.add(track.displayName() + (track.guid.equals(current) ? " ✓" : ""));
                        }
                        L.i("Player", "subtitle-menu nas=" + tracks.size()
                                + " current=" + (current.length() == 0 ? "off" : "on"));
                        AlertDialog.Builder builder = new AlertDialog.Builder(PlayerActivity.this)
                                .setTitle("字幕 · 来自 NAS" + (tracks.isEmpty() ? "（暂无轨道）" : ""))
                                .setSingleChoiceItems(labels.toArray(new String[labels.size()]),
                                        selected, new DialogInterface.OnClickListener() {
                                            public void onClick(DialogInterface dialog, int which) {
                                                dialog.dismiss();
                                                if (which == 0) {
                                                    disableSubtitles();
                                                } else {
                                                    selectSubtitle(tracks.get(which - 1));
                                                }
                                            }
                                        })
                                .setNeutralButton("调整字幕", new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface dialog, int which) {
                                        showSubtitleAdjustMenu();
                                    }
                                })
                                .setNegativeButton("添加字幕", new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface dialog, int which) {
                                        showAddSubtitleActions();
                                    }
                                });
                        if (activeSubtitle != null) {
                            builder.setPositiveButton("删除当前", new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface dialog, int which) {
                                    showDeleteSubtitleDialog(activeSubtitle);
                                }
                            });
                        }
                        showMenu(builder);
                    }
                });
            }
        }, "fntv-subtitles").start();
    }

    private void showSubtitleAdjustMenu() {
        final List<String> labels = new ArrayList<String>();
        final List<Integer> kinds = new ArrayList<Integer>();
        if (SubtitlePolicy.supportsPositionAdjustment(subtitleFormat)) {
            labels.add("调整位置");
            kinds.add(ADJ_POSITION);
        }
        labels.add("调整大小");
        kinds.add(ADJ_SIZE);
        labels.add("调整偏移");
        kinds.add(ADJ_OFFSET);
        labels.add("重置");
        showMenu(new AlertDialog.Builder(this)
                .setTitle("调整字幕")
                .setItems(labels.toArray(new String[labels.size()]),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                if (which >= kinds.size()) {
                                    subOffsetMs = 0L;
                                    subScale = 1f;
                                    subYOffset = 0;
                                    saveSubtitleAdjust();
                                    requestSubtitleFrame();
                                    refreshSubtitleGeometry();
                                    Ui.toast(PlayerActivity.this, "字幕设置已重置");
                                } else {
                                    showSubtitleAdjustDialog(kinds.get(which));
                                }
                            }
                        })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showSubtitleAdjustDialog(final int kind) {
        final String[] labels;
        if (kind == ADJ_SIZE) {
            labels = new String[] {"0.6x", "0.8x", "1.0x", "1.2x", "1.5x", "2.0x"};
        } else if (kind == ADJ_POSITION) {
            labels = new String[] {"-400", "-300", "-200", "-100", "0", "100", "200", "300", "400"};
        } else {
            labels = new String[] {"-30s", "-20s", "-10s", "-5s", "0", "+5s", "+10s", "+20s", "+30s"};
        }
        showMenu(new AlertDialog.Builder(this)
                .setTitle(kind == ADJ_SIZE ? "字幕大小" : kind == ADJ_POSITION ? "字幕位置" : "时间偏移")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (kind == ADJ_SIZE) {
                            float[] values = {0.6f, 0.8f, 1f, 1.2f, 1.5f, 2f};
                            subScale = values[which];
                        } else if (kind == ADJ_POSITION) {
                            int[] values = {-400, -300, -200, -100, 0, 100, 200, 300, 400};
                            subYOffset = values[which];
                        } else {
                            long[] values = {-30000L, -20000L, -10000L, -5000L, 0L,
                                    5000L, 10000L, 20000L, 30000L};
                            subOffsetMs = values[which];
                        }
                        saveSubtitleAdjust();
                        refreshSubtitleGeometry();
                        requestSubtitleFrame();
                        dialog.dismiss();
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showAddSubtitleActions() {
        showMenu(new AlertDialog.Builder(this)
                .setTitle("添加字幕")
                .setItems(new String[] {"在线搜索", "NAS 文件", "关闭字幕"},
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) showSearchSubtitleDialog();
                                else if (which == 1) showNasSubtitleBrowser();
                                else disableSubtitles();
                            }
                        })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showSearchSubtitleDialog() {
        if (item.mediaGuid == null || item.mediaGuid.length() == 0) {
            Ui.toast(this, "当前媒体缺少 media_guid，无法搜索字幕");
            return;
        }
        showMenu(new AlertDialog.Builder(this)
                .setTitle("搜索字幕 · 选择语言")
                .setSingleChoiceItems(new String[] {"简体中文", "English"},
                        "zh".equals(subtitleSearchLan) ? 0 : 1,
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                subtitleSearchLan = which == 0 ? "zh" : "en";
                                dialog.dismiss();
                                searchOnlineSubtitles();
                            }
                        })
                .setNegativeButton(R.string.cancel, null));
    }

    private void searchOnlineSubtitles() {
        final String lan = subtitleSearchLan;
        Ui.toast(this, "正在搜索字幕…");
        new Thread(new Runnable() {
            public void run() {
                final List<SubtitleSearchItem> results = new ArrayList<SubtitleSearchItem>();
                String err = null;
                try {
                    results.addAll(api.searchSubtitles(cfg, item.mediaGuid, lan));
                } catch (Throwable t) {
                    err = t.getMessage();
                    L.w("Player", "在线字幕搜索失败：" + t);
                }
                final String error = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (destroyed || !lan.equals(subtitleSearchLan)) return;
                        if (error != null) {
                            Ui.toast(PlayerActivity.this, "搜索失败：" + error);
                            return;
                        }
                        if (results.isEmpty()) {
                            Ui.toast(PlayerActivity.this, "当前没有字幕可设置");
                            return;
                        }
                        String[] labels = new String[results.size()];
                        for (int i = 0; i < results.size(); i++) {
                            SubtitleSearchItem s = results.get(i);
                            labels[i] = s.displayName() + " · " + s.detail();
                        }
                        showMenu(new AlertDialog.Builder(PlayerActivity.this)
                                .setTitle("搜索字幕 · " + subtitleLanLabel())
                                .setItems(labels, new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface dialog, int which) {
                                        downloadOnlineSubtitle(results.get(which));
                                    }
                                })
                                .setPositiveButton("更换语言", new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface dialog, int which) {
                                        showSearchSubtitleDialog();
                                    }
                                })
                                .setNegativeButton(R.string.cancel, null));
                    }
                });
            }
        }, "fntv-sub-search").start();
    }

    private void downloadOnlineSubtitle(final SubtitleSearchItem s) {
        Ui.toast(this, "正在下载字幕…");
        new Thread(new Runnable() {
            public void run() {
                String err = null;
                try {
                    api.downloadOnlineSubtitle(cfg, item.mediaGuid, s.trimId);
                } catch (Throwable t) {
                    err = t.getMessage();
                    L.w("Player", "字幕下载失败：" + t);
                }
                final String error = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (destroyed) return;
                        if (error != null) {
                            Ui.toast(PlayerActivity.this, "字幕下载失败：" + error);
                        } else {
                            showNotice("字幕已下载：" + s.displayName());
                            Ui.toast(PlayerActivity.this, "字幕已下载");
                        }
                    }
                });
            }
        }, "fntv-sub-download").start();
    }

    /** NAS 授权根：目录浏览只在这些根之下导航。 */
    private final List<String> nasBrowseRoots = new ArrayList<String>();
    private int nasBrowseToken = 0;

    private void showNasSubtitleBrowser() {
        if (item.mediaGuid == null || item.mediaGuid.length() == 0) {
            Ui.toast(this, "当前媒体缺少 media_guid，无法添加 NAS 字幕");
            return;
        }
        nasBrowseRoots.clear();
        loadNasDirectory(null);
    }

    private void loadNasDirectory(final String path) {
        final int token = ++nasBrowseToken;
        new Thread(new Runnable() {
            public void run() {
                final List<FsEntry> entries = new ArrayList<FsEntry>();
                final List<String> roots = new ArrayList<String>();
                String err = null;
                try {
                    if (path == null) {
                        roots.addAll(api.authorizedDirs(cfg));
                    } else {
                        entries.addAll(api.listDirectory(cfg, path));
                    }
                } catch (Throwable t) {
                    err = t.getMessage();
                    L.w("Player", "NAS 目录读取失败：" + t);
                }
                final String error = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (destroyed || token != nasBrowseToken) return;
                        if (error != null) {
                            Ui.toast(PlayerActivity.this, "读取失败：" + error);
                            return;
                        }
                        if (path == null) {
                            nasBrowseRoots.clear();
                            nasBrowseRoots.addAll(roots);
                            if (roots.isEmpty()) {
                                Ui.toast(PlayerActivity.this, "没有可浏览的目录");
                                return;
                            }
                            if (roots.size() == 1) {
                                loadNasDirectory(roots.get(0));
                                return;
                            }
                            showNasRootChoice(roots);
                            return;
                        }
                        showNasDirectory(path, entries);
                    }
                });
            }
        }, "fntv-nas-browse").start();
    }

    private void showNasRootChoice(List<String> roots) {
        final List<String> labels = new ArrayList<String>();
        addBrowserRoots(labels, roots);
        showMenu(new AlertDialog.Builder(this)
                .setTitle("添加 NAS 字幕文件")
                .setItems(labels.toArray(new String[labels.size()]),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                loadNasDirectory(roots.get(which));
                            }
                        })
                .setNegativeButton(R.string.cancel, null));
    }

    private void addBrowserRoots(List<String> labels, List<String> roots) {
        for (int i = 0; i < roots.size(); i++) {
            labels.add(roots.get(i));
        }
    }

    private void showNasDirectory(final String dir, List<FsEntry> entries) {
        final List<String> labels = new ArrayList<String>();
        final List<String> dirs = new ArrayList<String>();
        final List<String> files = new ArrayList<String>();
        addBrowserEntries(labels, dirs, files, dir, entries);
        if (labels.isEmpty()) {
            Ui.toast(this, "该目录下没有字幕文件");
            return;
        }
        final String parent = parentPath(dir);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(dir)
                .setItems(labels.toArray(new String[labels.size()]),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                if (which < dirs.size()) {
                                    loadNasDirectory(dirs.get(which));
                                } else {
                                    markNasSubtitle(files.get(which - dirs.size()));
                                }
                            }
                        })
                .setNegativeButton(R.string.cancel, null);
        if (parent != null && underNasRoot(parent)) {
            builder.setNeutralButton("上级目录", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    loadNasDirectory(parent);
                }
            });
        }
        showMenu(builder);
    }

    private void addBrowserEntries(List<String> labels, List<String> dirs, List<String> files,
                                   String dir, List<FsEntry> entries) {
        for (int i = 0; i < entries.size(); i++) {
            FsEntry e = entries.get(i);
            if (!e.isDir && !e.isSubtitleFile()) continue;
            String full = joinPath(dir, e.filename);
            if (e.isDir) {
                dirs.add(full);
                labels.add(e.filename + "/");
            } else {
                files.add(full);
                labels.add(e.filename);
            }
        }
    }

    private boolean underNasRoot(String path) {
        for (int i = 0; i < nasBrowseRoots.size(); i++) {
            String r = nasBrowseRoots.get(i);
            if (r == null || r.length() == 0) continue;
            if (path.equals(r) || path.startsWith(r.endsWith("/") ? r : r + "/")) {
                return true;
            }
        }
        return false;
    }

    private void showDeleteSubtitleDialog(final SubtitleTrack track) {
        if (track == null || track.guid.length() == 0) return;
        showMenu(new AlertDialog.Builder(this)
                .setTitle("删除字幕")
                .setMessage(track.displayName())
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        deleteSubtitleTrack(track);
                    }
                })
                .setNegativeButton(R.string.cancel, null));
    }

    private void showPlaybackEndedDialog() {
        if (activeDialog != null && activeDialog.isShowing()) return;
        boolean hasNext = !liveMode && episodesLoaded && episodeAt >= 0
                && episodeAt + 1 < siblingEpisodes.size();
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("播放结束")
                .setMessage(hasNext ? "即将播放：" + siblingEpisodes.get(episodeAt + 1).displayTitle()
                        : item.displayTitle())
                .setPositiveButton("重新播放", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (player != null) {
                            player.seekTo(0L);
                            player.play();
                        }
                    }
                })
                .setNegativeButton("退出播放", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        exitPlayer();
                    }
                });
        if (hasNext) {
            builder.setNeutralButton("下个视频", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    openEpisode(siblingEpisodes.get(episodeAt + 1));
                }
            });
        }
        activeDialog = builder.show();
    }

    private void showErrorPanel(FailureReason reason, String detail, final Runnable retry) {
        retryOnError = retry;
        hideLoading();
        dismissPlayerDialog();
        activeDialog = new AlertDialog.Builder(this)
                .setTitle(reason.title())
                .setMessage(reason.friendly(detail))
                .setPositiveButton(R.string.retry, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        retryError();
                    }
                })
                .setNegativeButton(R.string.exit, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        exitPlayer();
                    }
                })
                .show();
    }

    private void showNetworkUnavailable(final Runnable retry) {
        showErrorPanel(FailureReason.NETWORK_INTERRUPTED, "", retry);
    }

    private void showDirectLinkTip() {
        activeDialog = new AlertDialog.Builder(this)
                .setTitle("字幕提示")
                .setMessage("当前直连流不包含客户端可读取的字幕轨，可尝试 NAS 解码流。")
                .setPositiveButton(R.string.dialog_known, null)
                .show();
    }

    private void hideErrorPanel() {
        dismissPlayerDialog();
        if (surface != null) surface.requestFocus();
    }

    private void showNotice(String text) {
        if (osdNotice == null) return;
        osdNotice.setText(text);
        osdNotice.setVisibility(View.VISIBLE);
        osdNotice.bringToFront();
        ui.removeCallbacks(noticeClear);
        ui.postDelayed(noticeClear, 2500L);
    }

    /** OSD 左上标题：集有编号时用「第N集:集标题」，电影等回退完整标题。 */
    private String osdTitleText() {
        if (item == null) {
            return "";
        }
        if (item.episodeCount > 0) {
            return episodeTitleText(item, item.episodeCount);
        }
        return item.displayTitle();
    }

    /** 选集条目与 OSD 共用的集标题格式；集标题为空时只显示集号。 */
    private String episodeTitleText(MediaItem ep, int fallbackNumber) {
        int number = ep.episodeCount > 0 ? ep.episodeCount : fallbackNumber;
        String title = ep.title == null ? "" : ep.title;
        if (title.length() > 0) {
            return getString(R.string.episode_title_label, number, title);
        }
        return number > 0 ? getString(R.string.episode_label, number) : ep.displayTitle();
    }

    private void showSeekIndicator(final int seconds) {
        if (seekText == null) return;
        seekText.setText((seconds > 0 ? "+" : "") + seconds + " 秒");
        seekText.setVisibility(View.VISIBLE);
        seekText.bringToFront();
        ui.removeCallbacks(seekIndicatorClear);
        ui.postDelayed(seekIndicatorClear, 900L);
    }

    private long clampPosition(long ms) {
        long dur = 0L;
        try {
            dur = resolveDurationMs();
        } catch (Throwable ignored) {
        }
        if (ms < 0L) {
            ms = 0L;
        }
        if (dur > 0L && ms > dur - 500L) {
            ms = Math.max(0L, dur - 500L);
        }
        return ms;
    }

    private void exitPlayer() {
        reportOnExit(false);
        releasePlayer();
        finish();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_BACK && down && event.getRepeatCount() == 0) {
            if (mediaController != null && mediaController.isShowing()) {
                mediaController.hide();
                return true;
            }
            exitPlayer();
            return true;
        }
        if (down && event.getRepeatCount() == 0 && TvKeys.isMenu(code)) {
            showOptions();
            return true;
        }
        if (down && event.getRepeatCount() == 0
                && (mediaController == null || !mediaController.isShowing())) {
            if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                showOsd();
                return true;
            }
            int delta = TvKeys.seekDelta(code);
            if (delta != 0 && prepared && !liveMode) {
                seekBy(delta, delta);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || TvKeys.isPlayPause(code)) {
                togglePlay();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }







    /** ↓：进度条 → 上次停留的标签（焦点监听会自动展开列表）；标签 → 列表首行；列表 → 下一行。 */

    /** ↑：列表 → 所在标签；标签 → 进度条并收起面板；进度条上官方无响应。 */

    /** ←/→ 在标签行内移动；焦点监听会把内容区切到新标签。 */

    /** 菜单统一入口：打开期间返回键交给弹窗处理。 */

    // ------------------------------------------------------------------
    // NAS 挡位：画质来自 tag/list + stream/list，线路来自 play/info.live_channels。
    // 客户端不写死任何画质 / 线路档位；画质挡位变化会触发线路重同步。
    // ------------------------------------------------------------------

    /** 画质切换 / 菜单刷新时异步重新读取 NAS 挡位。 */
    private void loadNasLevels() {
        new Thread(new Runnable() {
            public void run() {
                final MediaUseCases source = App.from(PlayerActivity.this).useCases(cfg);
                final List<QualityLevel> qualities = new ArrayList<QualityLevel>();
                final List<RouteOption> routes = new ArrayList<RouteOption>();
                try {
                    qualities.addAll(source.qualityLevels(cfg, item));
                } catch (Throwable t) {
                    L.w("Player", "NAS 画质挡位读取失败：" + t);
                }
                if (liveMode) {
                    try {
                        routes.addAll(source.liveRoutes(cfg, item));
                    } catch (Throwable t) {
                        L.w("Player", "NAS 线路挡位读取失败：" + t);
                    }
                }
                ui.post(new Runnable() {
                    public void run() { applyNasLevels(qualities, routes); }
                });
            }
        }, "fntv-levels").start();
    }

    /**
     * 按本机实际解码能力过滤 NAS 画质挡位。
     * cap.maxHeight 有解码器报告时就是报告值；没有报告时是 DeviceProbe 按系统版本
     * 给出的保守上限（API<21 为 1080）。两者都已落在 cap 上，这里不再另设档位表。
     */
    private List<QualityLevel> supportedQualities(List<QualityLevel> levels) {
        int maxH = cap == null ? 0 : cap.maxHeight;
        List<QualityLevel> out = NasLevels.supported(levels, maxH);
        if (levels != null && out.size() != levels.size()) {
            StringBuilder hidden = new StringBuilder();
            for (int i = 0; i < levels.size(); i++) {
                if (!out.contains(levels.get(i))) {
                    if (hidden.length() > 0) {
                        hidden.append(',');
                    }
                    hidden.append(levels.get(i).value);
                }
            }
            L.i("Player", "画质挡位按设备上限 " + maxH + " 过滤，隐藏 " + hidden);
        }
        return out;
    }

    /** 统一落盘：画质挡位变化会触发线路挡位按 NAS 当前返回重同步。 */
    private void applyNasLevels(List<QualityLevel> qualities, List<RouteOption> routes) {
        // 先按本机解码上限过滤：151 只有 1080P 解码能力，NAS 的 4K 档必须从菜单消失，
        // 否则用户选中它只会被请求侧夹回 1080（选中值≠实际请求），留下无效选项。
        List<QualityLevel> playable = supportedQualities(qualities);
        String sig = NasLevels.signature(playable);
        boolean changed = NasLevels.needsRouteSync(qualitySignature, sig);
        qualitySignature = sig;
        nasQualities.clear();
        nasQualities.addAll(playable);
        L.i("Player", "画质挡位 raw=" + (qualities == null ? -1 : qualities.size())
                + " usable=" + nasQualities.size() + " signature=" + sig);
        if (activeQualityValue.length() > 0) {
            boolean stillThere = false;
            for (int i = 0; i < nasQualities.size(); i++) {
                if (activeQualityValue.equals(nasQualities.get(i).value)) {
                    stillThere = true;
                    break;
                }
            }
            if (!stillThere) {
                // NAS 已下架该挡位：回到自动，不保留失效的选择
                activeQualityValue = "";
                cfg.transcodeResolution = "";
                cfg.forceTranscode = false;
                qualityLabel = "自动";
            }
        }
        if (liveMode && (changed || routesSyncedSignature == null)) {
            syncRoutesFromNas(routes);
            routesSyncedSignature = sig;
            L.i("Player", "画质挡位 " + sig + "，线路挡位已同步 " + nasRoutes.size() + " 条");
        }
    }

    private void syncRoutesFromNas(List<RouteOption> fresh) {
        nasRoutes.clear();
        nasRoutes.addAll(NasLevels.syncRoutes(fresh, nasQualities, activeQualityValue));
        int at = NasLevels.activeRouteIndex(nasRoutes, item.mediaGuid);
        if (at >= 0) {
            currentRouteGuid = nasRoutes.get(at).guid;
            routeLabel = nasRoutes.get(at).name;
        }
    }


    /**
     * 画质菜单选择入口：所有档位都交 NAS 转码，客户端不再做本地显示缩放。
     * 选中档位后重建会话；「自动」不下发 resolution，由能力探测选设备最高可解档位。
     */
    private void selectQuality(String value) {
        cfg.transcodeResolution = value;
        cfg.forceTranscode = value.length() > 0;
        bitrateController = null;
        showNotice("清晰度：" + qualityLabel);
        loadNasLevels();
        rebuildPlayback("清晰度：" + qualityLabel);
    }

    /**
     * 解码器把 1080p 按 16 行对齐成 1088 输出，最后 8 行是填充（实测未写入的 YUV=全 0，
     * 转成 RGB 后是暗绿色）。视频层若只有屏幕高度 1080，整块 1088 缓冲会被压进 1080，
     * 填充行被缩到屏幕最底部形成一条绿线（全屏播放、各档位都会出现）。
     * 把视频层向下多留 8px（超出屏幕底边，窗口为全屏主题，多出部分被显示端裁掉），
     * 1088 缓冲与视频层保持 1:1，填充行落到屏幕外。
     */
    private void extendSurfaceForDecoderPadding() {
        if (surface == null) {
            return;
        }
        ViewGroup.LayoutParams lp = surface.getLayoutParams();
        if (lp == null) {
            return;
        }
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        getWindowManager().getDefaultDisplay().getMetrics(dm);
        if (dm.heightPixels <= 0) {
            return;
        }
        lp.height = dm.heightPixels + DECODER_PAD_ROWS;
        surface.setLayoutParams(lp);
    }

    /** 清晰度菜单：挡位项完全来自 NAS，只有「自动」是一个开关而非固定挡位。 */

    /** 线路菜单：每次打开都重新从 NAS 拉取，保证挡位与服务端同步。 */


    private void switchLiveRoute(final RouteOption r) {
        currentRouteGuid = r.guid;
        routeLabel = r.name;
        item.mediaGuid = r.guid;
        showNotice("切换线路至 " + labelOfRoute(r));
        showOsd();
        releasePlayer();
        prepared = false;
        startRequested = false;
        externalLaunched = false;
        loading.setText("正在切换线路…");
        showLoading();
        // 线路地址本身来自 NAS，构造候选交给系统播放器（老 TV 内部 MediaPlayer 解不了外部 HLS）
        final StreamCandidate c = StreamCandidate.original(r.path, item);
        c.id = "live:" + r.guid;
        c.label = "直播直链 · " + r.name;
        ui.post(new Runnable() {
            public void run() { launchExternalWithFreshSession(c); }
        });
    }

    private String labelOfRoute(RouteOption r) {
        return r.quality.length() > 0 ? r.name + " · " + NasLevels.labelOf(r.quality) : r.name;
    }

    private String joinCsv(List<String> vals) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < vals.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vals.get(i));
        }
        return sb.toString();
    }

    /** 每 500ms 刷新进度条与时间，每 10 秒向 NAS 上报一次播放进度。 */
    private final Runnable progressTicker = new Runnable() {
        public void run() {
            if (player != null && prepared) {
                try {
                    long pos = toAbsolutePositionMs(player.getPositionMs());
                    long dur = resolveDurationMs();
                    long sessionPos = seekPending && pendingSeekPositionMs >= 0L
                            ? pendingSeekPositionMs : pos;
                    if (sessionKeeper != null) {
                        sessionKeeper.updatePosition(sessionPos);
                    }
                    if (authProxy != null) {
                        authProxy.setStartPositionMs(toPlayerPositionMs(sessionPos));
                    }
                    // 网页端重建会话时传 startTimestamp = Math.floor(currentTime)，
                    // 让 NAS 从当前位置生成新 HLS，避免按滞后 ts 回退
                    item.playbackPositionSec = Math.max(0, (int) (sessionPos / 1000L));
                    long uiNow = SystemClock.elapsedRealtime();
                    if (lastTickPosMs >= 0L && pos + 300 < lastTickPosMs) {
                        L.w("Player", "播放位置回退 " + lastTickPosMs + "ms -> " + pos
                                + "ms（会话/授权续期或 seek 触发）");
                        bufferUiStalledSinceMs = 0L;
                        showLoading();
                    } else if (lastTickPosMs < 0L || pos > lastTickPosMs + 100L) {
                        bufferUiStalledSinceMs = 0L;
                        if (!engineBuffering && !seekPending) {
                            hideLoading();
                        }
                    } else if (!userPaused && !recovering) {
                        if (bufferUiStalledSinceMs <= 0L) {
                            bufferUiStalledSinceMs = uiNow;
                        }
                        if (uiNow - bufferUiStalledSinceMs >= BUFFER_UI_STALL_MS
                                && isPlayerWaiting()) {
                            showLoading();
                        }
                    }
                    lastTickPosMs = pos;
                    if (pos < 2000) {
                        introSkipped = false;
                        outroTriggered = false;
                    }
                    applyTrailerSkip(pos, dur);
                    currentPositionText = clock(pos) + " / " + clock(dur);
                    // 官方客户端起播先发 PlaybackStart，服务端才会持续采纳后续 Progress。
                    if (player.isPlaying() && currentPlaylistUrl != null
                            && !currentPlaylistUrl.equals(reportedStartUrl)) {
                        reportedStartUrl = currentPlaylistUrl;
                        reportPlaybackStartAsync();
                    }
                    if (System.currentTimeMillis() - lastReportAt >= 10000L) {
                        lastReportAt = System.currentTimeMillis();
                        reportProgressAsync((int) (pos / 1000L), false);
                    }
                } catch (Throwable ignored) {
                }
            }
            ui.postDelayed(this, 500L);
        }
    };

    /** 片头/片尾时长生效：播到片头结束自动跳过；到片尾按自动连播设置切集或暂停。 */
    private void applyTrailerSkip(long pos, long dur) {
        if (liveMode || player == null || pos < 0 || dur <= 0) {
            return;
        }
        int introMs = trailerSeconds(false) * 1000;
        if (introMs > 0 && !introSkipped && pos < introMs) {
            introSkipped = true;
            try {
                player.seekTo(toPlayerPositionMs(introMs));
            } catch (Throwable ignored) {
            }
        }
        int outroMs = trailerSeconds(true) * 1000;
        if (outroMs > 0 && !outroTriggered && outroMs < dur && pos >= dur - outroMs) {
            outroTriggered = true;
            if (playerPrefs.getBoolean("autoplay", true)) {
                switchEpisode(1);
            } else {
                try {
                    player.pause();
                } catch (Throwable ignored) {
                }
                userPaused = true;
                showNotice("片尾已跳过");
            }
        }
    }

    private long toAbsolutePositionMs(long playerPositionMs) {
        return liveMode ? playerPositionMs : playerPositionMs + playlistOffsetMs;
    }

    private long toPlayerPositionMs(long absolutePositionMs) {
        return liveMode ? absolutePositionMs : Math.max(0L, absolutePositionMs - playlistOffsetMs);
    }

    private boolean isWindowedFnosPlaylist() {
        return !liveMode && "FNOS".equalsIgnoreCase(cfg.apiMode)
                && currentPlaylistUrl != null && currentPlaylistUrl.indexOf("window=") >= 0;
    }

    private static String withoutLocalPlaylistQueries(String url) {
        if (url == null) {
            return "";
        }
        int query = url.indexOf('?');
        if (query < 0) {
            return url;
        }
        String[] pairs = url.substring(query + 1).split("&");
        StringBuilder out = new StringBuilder(url.length());
        out.append(url, 0, query);
        boolean first = true;
        for (int i = 0; i < pairs.length; i++) {
            if (pairs[i].startsWith("window=") || pairs[i].startsWith("long=")) {
                continue;
            }
            out.append(first ? '?' : '&').append(pairs[i]);
            first = false;
        }
        return out.toString();
    }

    private long resolveDurationMs() {
        if (item != null && item.durationSeconds > 0L) {
            return item.durationSeconds * 1000L;
        }
        if (player != null) {
            long duration = player.getDurationMs();
            if (duration > 0L) {
                return duration + (isWindowedFnosPlaylist() ? playlistOffsetMs : 0L);
            }
        }
        return item != null && item.runtimeMinutes > 0
                ? item.runtimeMinutes * 60000L : 0L;
    }

    private static String clock(long ms) {
        int s = Math.max(0, (int) (ms / 1000L));
        return String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    private void reportProgressAsync(final int seconds, final boolean ended) {
        playbackChanged = true;
        new Thread(new Runnable() {
            public void run() {
                if (api != null && item != null) {
                    api.reportProgress(cfg, item, seconds, ended, currentPlaylistUrl);
                }
            }
        }, "fntv-play-record").start();
    }

    private void reportPlaybackStartAsync() {
        final String link = currentPlaylistUrl;
        new Thread(new Runnable() {
            public void run() {
                if (api != null && item != null) {
                    api.reportPlaybackStart(cfg, item, link);
                }
            }
        }, "fntv-play-start").start();
    }

    /** 退出 / 播放完成时上报：网页端播放结束回传 ts=0。 */
    private void reportOnExit(boolean ended) {
        if (exitReported) {
            return;
        }
        exitReported = true;
        int pos = 0;
        try {
            if (player != null && prepared) {
                pos = (int) (toAbsolutePositionMs(player.getPositionMs()) / 1000L);
            } else if (lastProgressMs > 0L) {
                pos = (int) (lastProgressMs / 1000L);
            }
        } catch (Throwable ignored) {
        }
        reportProgressAsync(pos, ended);
    }

    // ------------------------------------------------------------------
    // 字幕：状态与「画面字幕层」彻底分离
    //   * 外挂字幕（extra_file=1）：从 NAS /subtitle/dl 取 WebVTT/SRT 原文，按进度渲染
    //   * 内嵌字幕（extra_file=0）：/subtitle/dl 一律 404，改为读取会话里的
    //     WebVTT rendition（subtitle.m3u8），按播放进度逐段交给 libass
    //   * 关闭字幕：清 guid、清 cue、隐藏字幕层、停掉定时器 —— 真正删除字幕，
    //     不再往画面上写「字幕：关闭」之类常驻提示文字。
    // ------------------------------------------------------------------

    private void clearSubtitleFrame() {
        subtitleDrawn = false;
        lastFrameNonEmptyPosMs = -1L;
        if (subtitleImage != null) {
            subtitleImage.setImageBitmap(null);
        }
        hasLastSubtitleRect = false;
        lastSubtitleRect.setEmpty();
        if (playerSubtitle != null) {
            playerSubtitle.setVisibility(View.GONE);
        }
    }

    /** 把字幕层恢复成「无字幕」：清 libass track、隐藏容器、停定时器。 */
    private void clearSubtitleLayer() {
        ui.removeCallbacks(subtitleTicker);
        subtitlesEnabled = false;
        subtitleDrawn = false;
        subCueStarts = null;
        lastLoggedCue = -2;
        subtitleBlankSinceMs = -1L;
        lastFrameNonEmptyPosMs = -1L;
        hlsDoc = "";
        if (hlsVtt != null) {
            hlsVtt.stop();
            hlsVtt = null;
        }
        if (libass != null) {
            libass.clear();
        }
        if (subtitleImage != null) {
            subtitleImage.setImageBitmap(null);
        }
        hasLastSubtitleRect = false;
        lastSubtitleRect.setEmpty();
        if (playerSubtitle != null) {
            playerSubtitle.setVisibility(View.GONE);
        }
    }

    /**
     * 每 100ms 让 libass 按「播放器真实位置」渲染一帧。
     *
     * 时间基准只有一个：player.getCurrentPosition()。绝不用自增 ticker 或墙钟推算，
     * 否则一旦暂停/缓冲/seek/降档重建，累计误差就会越来越大（以前「越放越对不上」
     * 的根因就在这类隐式时间源上）。返回 null 表示无变化，跳过重绘。
     */
    private final Runnable subtitleTicker = new Runnable() {
        public void run() {
            if (subtitlesEnabled && player != null && prepared
                    && libass != null && playerSubtitle != null) {
                if (seekPending || engineBuffering) {
                    ui.postDelayed(this, 100L);
                    return;
                }
                try {
                    int pos = (int) toAbsolutePositionMs(player.getPositionMs());
                    // seek/续播造成的跳变要单独记一笔：字幕「落后于画面」时，
                    // 先看跳变后第一次出字要多久、这段时间里是否缺分片。
                    if (lastSubtitlePosMs >= 0 && Math.abs(pos - lastSubtitlePosMs) > 3000) {
                        L.i("SubSync", "seek 跳变 " + lastSubtitlePosMs + "ms -> " + pos
                                + "ms 旧skew=" + hlsClock.skewMs() + "ms " + hlsClock.describe()
                                + (hlsVtt != null ? " " + hlsVtt.stats() : ""));
                    }
                    // 暂停时位置不变：只有 seek 之后才需要重绘一次
                    if (!userPaused || pos != lastSubtitlePosMs) {
                        lastSubtitlePosMs = pos;
                        // 只有系统 MediaPlayer 的 HLS 位置按播放列表时间推进，
                        // 分片真实 PTS 与它差 1~2 秒，需要 pos - skew 回到画面时间；
                        // ExoPlayer 的位置本身就是媒体时间轴，再叠加校正
                        // 反而会把字幕整体推前 1~2 秒，所以这里按内核区分。
                        long skew = 0L;
                        if (player.needsHlsClockCorrection()
                                && currentPlaylistUrl != null
                                && currentPlaylistUrl.toLowerCase(java.util.Locale.US).contains(".m3u8")) {
                            hlsClock.sampleAsync(clockPlaylistUrl, pos);
                            skew = hlsClock.skewMs();
                        }
                        // 字幕调整的「偏移」直接作用在字幕时间轴上（正数=字幕延后）
                        long subTime = pos - skew + subOffsetMs;
                        updateHlsVtt(subTime);
                        logSubtitleSync(pos, subTime);
                        renderLibassFrame(subTime);
                    }
                } catch (Throwable ignored) {
                }
            }
            ui.postDelayed(this, 100L);
        }
    };

    /**
     * 同步诊断：打印「当前字幕事件时间戳 / 播放器位置 / 分片 PTS 基准 / 偏差」。
     * 事件切换或每 10 秒输出一次，用来区分固定偏移与累计漂移。
     */
    private void logSubtitleSync(int pos, long subTime) {
        long[] starts = subCueStarts;
        int cue = -2;
        if (starts != null && starts.length > 0) {
            int lo = 0;
            int hi = starts.length - 1;
            if (subTime < starts[0]) {
                cue = -1;
            } else {
                while (lo < hi) {
                    int mid = (lo + hi + 1) >>> 1;
                    if (starts[mid] <= subTime) {
                        lo = mid;
                    } else {
                        hi = mid - 1;
                    }
                }
                cue = lo;
            }
        }
        long now = System.currentTimeMillis();
        if (cue == lastLoggedCue && now - lastSyncLogAt < 10000L) {
            return;
        }
        lastLoggedCue = cue;
        lastSyncLogAt = now;
        L.i("SubSync", "pos=" + pos + "ms sub=" + subTime + "ms skew="
                + hlsClock.skewMs() + "ms cue=" + (cue >= 0 ? starts[cue] : -1)
                + (cue >= 0 ? " delta=" + (subTime - starts[cue]) + "ms" : "")
                + " " + hlsClock.describe()
                + (hlsVtt != null ? " " + hlsVtt.stats() : ""));
    }

    private void resetSubtitleTimeline() {
        hlsClock.invalidateSegment();
        if (hlsVtt != null) {
            hlsVtt.onSeek();
        }
        // 整篇外挂文本字幕：文档本身与位置无关，保留后 ticker 直接在新位置重绘；
        // 清掉文档会让 Jellyfin/fnOS 外挂字幕在首次 seek 后永久消失。
        if (!SubtitleTimelinePolicy.keepDocumentOnReset(subtitlesEnabled, hlsVtt != null)) {
            if (libass != null) {
                libass.clear();
            }
            subCueStarts = null;
            hlsDoc = "";
        }
        clearSubtitleFrame();
        lastLoggedCue = -2;
        lastSubtitlePosMs = -1;
        subtitleBlankSinceMs = -1L;
    }

    /** 立即用当前位置重绘一帧：seek / 起播 / 暂停 / 降档重建后都要调用。 */
    private void requestSubtitleFrame() {
        lastSubtitlePosMs = -1;
        if (!subtitlesEnabled || player == null || !prepared || libass == null
                || playerSubtitle == null) {
            return;
        }
        ui.removeCallbacks(subtitleTicker);
        ui.post(subtitleTicker);
    }

    /**
     * 把 libass 渲染的位图画到覆盖层。所有时间轴/定位/样式/双语都在 C 层完成，
     * Java 侧没有解析任何 cue；字幕间隙 libass 返回 empty，立即清空。
     *
     * 性能：只把「字幕脏区」上传成小位图，覆盖层也只占这一块区域。
     * 过去每次把 1920x1080 全屏位图 setPixels + 全屏贴图，老 TV 上会把
     * UI/GPU 压满，字幕追不上画面。
     */
    private void renderLibassFrame(long posMs) {
        if (libass == null) {
            return;
        }
        // 先保证覆盖层可见：ticker 只在字幕启用时运行，容器被别处隐藏后
        // 若等「有变化」的帧才恢复，正好遇到静止画面就会一直看不见字幕。
        if (playerSubtitle.getVisibility() != View.VISIBLE) {
            playerSubtitle.setVisibility(View.VISIBLE);
        }
        int w = playerSubtitle.getWidth();
        int h = playerSubtitle.getHeight();
        if (w <= 0 || h <= 0) {
            // 字幕容器初始是 GONE（无字幕时不占位），GONE 视图 getWidth()==0，
            // 若只依赖它，setSize 永远不会执行、bitmap 永远为 null、render 永远
            // 返回 null，而容器又要等 render 成功才 VISIBLE —— 死循环导致字幕永不显示。
            w = surface.getWidth();
            h = surface.getHeight();
        }
        if (w > 0 && h > 0) {
            // 尺寸变化时（横竖屏/首次布局）重设画布；storage 用视频原始分辨率。
            libass.setSize(w, h, subtitleStorageW, subtitleStorageH);
        }
        Libass.Frame frame = libass.render(posMs);
        if (frame == null) {
            // 位图未变，但大小/位置可能刚被调整，仍需重排上一帧。
            refreshSubtitleGeometry();
            return;
        }
        if (frame.empty) {
            if (SystemClock.elapsedRealtime() < subtitleSeekGraceUntilMs
                    && subtitleImage.getDrawable() != null) {
                return;
            }
            hasLastSubtitleRect = false;
            lastSubtitleRect.setEmpty();
            if (subtitleImage.getDrawable() != null) {
                subtitleImage.setImageBitmap(null);
            }
            return;
        }
        subtitleSeekGraceUntilMs = 0L;
        // 帧级证据：从「有字幕帧」到下一帧之间隔了多久。若 doc 里明明有 cue
        // 却长时间渲染不出帧，问题在渲染层；若是 doc 本身为空，问题在拉取/解析。
        long frameGap = lastFrameNonEmptyPosMs < 0 ? -1L : posMs - lastFrameNonEmptyPosMs;
        lastFrameNonEmptyPosMs = posMs;
        if (frameGap >= 4000L) {
            L.i("SubSync", "字幕帧恢复 pos=" + posMs + "ms 间隔=" + frameGap
                    + "ms rect=" + frame.rect);
        }
        // 保存未缩放的脏区，后续无新帧时也能即时应用大小/位置调整。
        lastSubtitleRect.set(frame.rect);
        hasLastSubtitleRect = true;
        applySubtitleGeometry(w, h);
        subtitleImage.setImageBitmap(frame.bitmap);
        if (!subtitleDrawn) {
            subtitleDrawn = true;
            L.i("Player", "字幕首帧出画 pos=" + posMs + "ms canvas=" + w + "x" + h
                    + " rect=" + frame.rect);
        }
    }

    /** 字幕轨道固定从 NAS 的 stream/list 读取，菜单内用 ✓ 标出当前状态。 */

    /** 关闭字幕：静默删除，不弹提示、不往画面写字；内嵌烧录字幕需重建会话去掉烧录。 */
    private void disableSubtitles() {
        boolean wasBurnedIn = activeSubtitle != null && activeSubtitle.isBurnedIn();
        item.subtitleGuid = "";
        item.subtitleSelectionExplicit = true;
        activeSubtitle = null;
        subtitleFormat = "";
        subtitleStatus = "字幕：关闭";
        saveSubtitleGuid(""); // 记住「关闭」，下次进入不再自动开字幕
        clearSubtitleLayer();
        L.i("Osd", "subtitle off layer=gone cues=0");
        if (wasBurnedIn) {
            rebuildPlayback(""); // 让 NAS 重新建会话时不再烧录字幕
        }
    }

    /** 按条目记住字幕选择（空串 = 用户主动关闭，null = 尚无记录）。 */
    private String savedSubtitleGuid() {
        return getSharedPreferences("fntv_subtitles", MODE_PRIVATE)
                .getString(item.guid, null);
    }

    private void saveSubtitleGuid(String guid) {
        getSharedPreferences("fntv_subtitles", MODE_PRIVATE).edit()
                .putString(item.guid, guid).commit();
    }

    private void selectSubtitle(final SubtitleTrack track) {
        item.subtitleGuid = track.guid;
        item.subtitleSelectionExplicit = true;
        saveSubtitleGuid(track.guid);
        activeSubtitle = track;
        subtitleFormat = track.format == null ? "" : track.format;
        subtitleStatus = "字幕：" + track.displayName();
        clearSubtitleLayer(); // 先删掉上一条字幕，避免切换瞬间残留
        // 不依赖 stream/list 的 extra_file 标注：直接实测 NAS 能否给出字幕文本。
        // 能给出就本地渲染（直连模式下也有字幕、播放不中断）；
        // 给不出（内嵌 ASS，实测 404）才退回 NAS 转码烧录。
        loadExternalSubtitle(track);
    }

    /** 从 NAS 下载外挂字幕原文并解析成时间轴；下载期间用户改选/关闭则丢弃结果。 */
    private void loadExternalSubtitle(final SubtitleTrack track) {
        if (track.isBurnedIn()) {
            // 内嵌轨（容器内 ASS，实测 /subtitle/dl 全部 404）：
            // 不浪费一次必然失败的下载，直接让会话带上 subtitle_guid，
            // 从 NAS 的 HLS WebVTT rendition 逐段读取。
            startEmbeddedSubtitle(track);
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                String content = "";
                try {
                    content = api.subtitleContent(cfg, track.guid, track.format);
                } catch (Throwable t) {
                    L.w("Player", "外挂字幕下载失败：" + t);
                }
                final String text = content;
                ui.post(new Runnable() {
                    public void run() {
                        if (activeSubtitle == null
                                || !track.guid.equals(activeSubtitle.guid)) {
                            return; // 用户在等待期间已关闭或改选
                        }
                        if (!applySubtitleText(text, "nas/"
                                + (text.indexOf("Dialogue:") >= 0 ? "ass" : "vtt/srt"))) {
                            // NAS 没给有效文本 / libass 未解析出事件：退回服务端烧录
                            Ui.toast(PlayerActivity.this, "字幕由 NAS 输出：" + track.displayName());
                            rebuildPlayback("");
                            return;
                        }
                        Ui.toast(PlayerActivity.this, "字幕：" + track.displayName());
                    }
                });
            }
        }, "fntv-subtitle-text").start();
    }

    /**
     * 内嵌字幕轨：NAS 只有「play/play 带 subtitle_guid」时才在会话目录生成
     * subtitle.m3u8（WebVTT rendition），因此先按需重建会话，再逐段读取。
     */
    private void startEmbeddedSubtitle(final SubtitleTrack track) {
        subtitleStatus = "字幕：" + track.displayName();
        boolean match = track.guid.equals(sessionSubtitleGuid);
        L.i("Osd", "subtitle embedded track=" + track.displayName()
                + " session=" + (match ? "ok" : "rebuild"));
        if (!match) {
            rebuildPlayback("");
        }
        enableHlsVtt();
    }

    /** 启用 HLS WebVTT 渲染：cue 由 ticker 按播放进度逐段补进 libass。 */
    private void enableHlsVtt() {
        if (hlsVtt != null) {
            hlsVtt.stop();
        }
        hlsVtt = new HlsVtt();
        hlsDoc = "";
        subCueStarts = null;
        lastLoggedCue = -2;
        subtitleBlankSinceMs = -1L;
        lastFrameNonEmptyPosMs = -1L;
        if (libass == null) {
            libass = new Libass();
        }
        subtitlesEnabled = true;
        playerSubtitle.setVisibility(View.VISIBLE);
        ui.removeCallbacks(subtitleTicker);
        ui.post(subtitleTicker);
        L.i("Osd", "subtitle on engine=LIBASS source=nas/hls-vtt");
    }

    /** 把播放列表地址换算成会话目录（.../v/media/&lt;hash&gt;/），代理会负责续期重映射。 */
    private String hlsBase() {
        String u = currentPlaylistUrl;
        if (u == null || u.indexOf(".m3u8") < 0) {
            return "";
        }
        int q = u.indexOf('?');
        if (q >= 0) {
            u = u.substring(0, q);
        }
        int slash = u.lastIndexOf('/');
        return slash > 0 ? u.substring(0, slash + 1) : "";
    }

    /** 按当前字幕时间更新窗口：拉取分片，必要时只重载「附近几十秒」的 cue。 */
    private void updateHlsVtt(long subTime) {
        HlsVtt v = hlsVtt;
        if (v == null) {
            return;
        }
        String base = hlsBase();
        if (base.length() == 0) {
            return;
        }
        v.setBase(base);
        v.tick(subTime);
        if (v.cueCount() == 0) {
            if (libass != null) {
                libass.clear();
            }
            clearSubtitleFrame();
            subCueStarts = null;
            hlsDoc = "";
            lastLoggedCue = -2;
            if (subtitleBlankSinceMs < 0L) {
                subtitleBlankSinceMs = subTime;
            }
            return;
        }
        String doc = v.windowVtt(subTime);
        if (doc.equals(hlsDoc)) {
            return;
        }
        hlsDoc = doc;
        if (doc.length() == 0) {
            // 记录「字幕消失」起点：窗口内已没有 cue（可能是正常对白间隙，
            // 也可能是 VTT 拉取失败）。恢复时按持续时长区分，>3 秒才可能是缺陷。
            if (subtitleBlankSinceMs < 0) {
                subtitleBlankSinceMs = subTime;
                // 空白起点就记下「这一段 VTT 是否已经拉到」：恢复时只按这个
                // 判断是缺料还是对白间隙，避免把正常静默算成字幕消失。
                if (hlsVtt != null) {
                    L.i("SubSync", "字幕空白开始 sub=" + subTime + "ms 缺分片="
                            + (!hlsVtt.hasSegmentAt(subTime)) + " " + hlsVtt.stats());
                }
            }
            // 窗口内没有 cue：清掉旧事件，否则上一句会一直挂在画面上
            if (subCueStarts != null) {
                if (libass != null) {
                    libass.clear();
                }
                clearSubtitleFrame();
                subCueStarts = null;
                lastLoggedCue = -2;
            }
            return;
        }
        if (subtitleBlankSinceMs >= 0) {
            long blank = subTime - subtitleBlankSinceMs;
            if (blank >= 3000L) {
                L.i("SubSync", "字幕恢复 sub=" + subTime + "ms 空白=" + blank
                        + "ms " + (hlsVtt != null ? hlsVtt.stats() : ""));
            }
            subtitleBlankSinceMs = -1L;
        }
        if (libass == null) {
            libass = new Libass();
        }
        if (!libass.available()) {
            // 不把 doc 记成「已加载」：引擎恢复后必须能重新装载，
            // 否则 hlsDoc 命中会让字幕永远不再出现。
            hlsDoc = "";
            long now = System.currentTimeMillis();
            if (now - lastLibassWarnAt > 10000L) {
                lastLibassWarnAt = now;
                L.w("Player", "libass engine unavailable（hls-vtt）");
            }
            return;
        }
        try {
            if (player.getVideoWidth() > 0 && player.getVideoHeight() > 0) {
                subtitleStorageW = player.getVideoWidth();
                subtitleStorageH = player.getVideoHeight();
            }
        } catch (Throwable ignored) {
        }
        if (!libass.load(doc)) {
            hlsDoc = "";
            return;
        }
        subCueStarts = Libass.cueStarts(doc);
        lastLoggedCue = -2;
    }

    /**
     * 本地字幕文件（如 /sdcard/movie.srt）：走与 NAS 字幕完全相同的
     * SRT/VTT→ASS 转换 + libass 渲染链路。
     */
    private void loadLocalSubtitle(final String path) {
        new Thread(new Runnable() {
            public void run() {
                String text = "";
                try {
                    java.io.File f = new java.io.File(path);
                    byte[] buf = new byte[(int) f.length()];
                    java.io.FileInputStream in = new java.io.FileInputStream(f);
                    int off = 0;
                    while (off < buf.length) {
                        int n = in.read(buf, off, buf.length - off);
                        if (n <= 0) {
                            break;
                        }
                        off += n;
                    }
                    in.close();
                    text = com.juying.medianest.core.util.NetUtil.decodeText(buf);
                } catch (Throwable t) {
                    L.w("Player", "本地字幕读取失败：" + t);
                }
                final String content = text;
                ui.post(new Runnable() {
                    public void run() {
                        String lower = path == null ? "" : path.toLowerCase(java.util.Locale.US);
                        subtitleFormat = lower.endsWith(".vtt") ? "vtt"
                                : (lower.endsWith(".ass") ? "ass" : "srt");
                        if (!applySubtitleText(content, "local/" + path)) {
                            Ui.toast(PlayerActivity.this, "本地字幕加载失败：" + path);
                            return;
                        }
                        Ui.toast(PlayerActivity.this, "字幕：" + path);
                    }
                });
            }
        }, "fntv-local-subtitle").start();
    }

    /** 把字幕文本交给 libass 并启动渲染；返回 false 表示无法本地渲染。 */
    private boolean applySubtitleText(String text, String sourceTag) {
        if (libass == null) {
            libass = new Libass();
        }
        if (!libass.available()) {
            Ui.toast(PlayerActivity.this, "字幕引擎不可用（libass 加载失败）");
            L.w("Player", "libass engine unavailable");
            return false;
        }
        if (!libass.load(text)) {
            L.w("Player", "libass 未解析出字幕事件：" + sourceTag);
            return false;
        }
        // storage 尺寸取视频原始分辨率，让 ASS 的 PlayRes 坐标正确映射
        try {
            if (player.getVideoWidth() > 0 && player.getVideoHeight() > 0) {
                subtitleStorageW = player.getVideoWidth();
                subtitleStorageH = player.getVideoHeight();
            }
        } catch (Throwable ignored) {
        }
        subtitlesEnabled = true;
        subCueStarts = Libass.cueStarts(text);
        lastLoggedCue = -2;
        // 先让容器可见并完成布局，renderLibassFrame 才能拿到非零尺寸；
        // 此时还没有位图，覆盖层完全透明，不会遮挡画面。
        playerSubtitle.setVisibility(View.VISIBLE);
        ui.removeCallbacks(subtitleTicker);
        ui.post(subtitleTicker);
        L.i("Osd", "subtitle on engine=LIBASS source=" + sourceTag
                + " storage=" + subtitleStorageW + "x" + subtitleStorageH
                + " bytes=" + text.length());
        return true;
    }

    /** 设置 → 播放偏好：首选字幕 / 音频语言（0 任意语言、1 简体中文、2 English）。 */
    private static final String KEY_SUBTITLE_LANG = "subtitle_lang";
    private static final String KEY_AUDIO_LANG = "audio_lang";

    /**
     * 起播回读账号偏好（后台线程，失败静默）：
     * 首选语言写回 subtitle_lang/audio_lang，卡片显示项写回 score/watched/resolution，
     * 让网页端改动在直接起播时就能影响选轨与后续列表渲染，不必先打开设置页。
     */
    private void syncUserPrefsFromServer() {
        if (cfg == null || cfg.baseUrl == null || cfg.baseUrl.length() == 0) {
            return;
        }
        if ((cfg.token == null || cfg.token.length() == 0) && !cfg.hasCredentials()) {
            return;
        }
        if ("JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
            return;
        }
        final ServerConfig target = cfg.copy();
        final SharedPreferences prefs = getSharedPreferences("official_settings", MODE_PRIVATE);
        Thread thread = new Thread(new Runnable() {
            public void run() {
                MediaUseCases nas = App.from(PlayerActivity.this).useCases(target);
                try {
                    Map<String, String> info = nas.fetchUserPrefs(target);
                    prefs.edit()
                            .putInt(KEY_SUBTITLE_LANG, prefIndex(info.get("lan")))
                            .putInt(KEY_AUDIO_LANG, prefIndex(info.get("audio_lan")))
                            .apply();
                    L.i("Player", "起播回读偏好 lan=" + info.get("lan")
                            + " audio_lan=" + info.get("audio_lan"));
                } catch (Throwable t) {
                    L.w("Player", "起播回读首选语言失败（沿用本地）：" + t);
                }
                try {
                    String card = nas.fetchUserData(target, "list:card:setting");
                    if (card != null && card.length() > 0) {
                        Map<String, Object> m = Json.parseObject(card);
                        prefs.edit()
                                .putBoolean("score",
                                        Json.bool(m, "score", prefs.getBoolean("score", true)))
                                .putBoolean("watched",
                                        Json.bool(m, "watched", prefs.getBoolean("watched", false)))
                                .putBoolean("resolution",
                                        Json.bool(m, "resolution", prefs.getBoolean("resolution", true)))
                                .apply();
                    }
                } catch (Throwable t) {
                    L.w("Player", "起播回读卡片显示配置失败（沿用本地）：" + t);
                }
            }
        }, "fntv-user-prefs");
        thread.setDaemon(true);
        thread.start();
    }

    /** 服务端语言码 → 本地索引（0 任意语言、1 简体中文、2 English）。 */
    private static int prefIndex(String code) {
        if (code == null || code.length() == 0 || "any".equalsIgnoreCase(code)) {
            return 0;
        }
        String lower = code.toLowerCase(java.util.Locale.US);
        if (lower.startsWith("zh")) {
            return 1;
        }
        if (lower.startsWith("en")) {
            return 2;
        }
        return 0;
    }

    private int prefLanguage(String key) {
        return getSharedPreferences("official_settings", MODE_PRIVATE).getInt(key, 1);
    }

    private boolean languageMatches(String text, int pref) {
        if (text == null || text.length() == 0 || pref == 0) {
            return false;
        }
        String s = text.toLowerCase(java.util.Locale.US);
        if (pref == 1) {
            return s.contains("中文") || s.contains("简体") || s.contains("chinese")
                    || s.contains("chi") || s.contains("zh") || s.contains("chs");
        }
        return s.contains("english") || s.contains("英文")
                || java.util.regex.Pattern.compile("\\beng?\\b").matcher(s).find();
    }

    private SubtitleTrack matchSubtitleLanguage(List<SubtitleTrack> tracks, int pref) {
        for (int i = 0; i < tracks.size(); i++) {
            SubtitleTrack t = tracks.get(i);
            if (languageMatches(t.language, pref) || languageMatches(t.displayName(), pref)) {
                return t;
            }
        }
        return null;
    }

    /** 起播后用首选音频语言自动选轨；用户手动切换仍优先，之后不会被再次覆盖。 */
    private void applyPreferredAudio() {
        if (player == null || !prepared) {
            return;
        }
        int pref = prefLanguage(KEY_AUDIO_LANG);
        if (pref == 0) {
            return;
        }
        List<String> labels = player.audioTrackLabels();
        int current = player.currentAudioTrack();
        for (int i = 0; i < labels.size(); i++) {
            if (!languageMatches(labels.get(i), pref)) {
                continue;
            }
            if (i != current) {
                player.selectAudioTrack(i);
                L.i("Player", "首选音频语言命中：" + labels.get(i));
            }
            return;
        }
    }

    /** play/info 记住的上次字幕：延迟等 buildPlan 补齐 subtitle_guid 后自动恢复渲染。 */
    private void restoreSavedSubtitle() {
        ui.postDelayed(new Runnable() {
            public void run() {
                restoreSavedSubtitleNow();
            }
        }, 1500L);
    }

    private void restoreSavedSubtitleNow() {
        String remembered = item.subtitleSelectionExplicit ? null : savedSubtitleGuid();
        // 非显式选择时，用户主动关闭过（记住的是空串）就保持关闭
        if (!item.subtitleSelectionExplicit && remembered != null && remembered.length() == 0) {
            return;
        }
        // 详情页的本次选择优先；普通起播才使用历史选择或 play/info。
        final String wanted = item.subtitleSelectionExplicit
                ? (item.subtitleGuid == null ? "" : item.subtitleGuid)
                : remembered != null ? remembered : item.subtitleGuid;
        if (item.subtitleSelectionExplicit && wanted.length() == 0) {
            return;
        }
        if (liveMode || activeSubtitle != null || destroyed) {
            return;
        }
        if (!planReady && !fatalShown && subtitleRestoreWaits++ < 32) {
            ui.postDelayed(new Runnable() {
                public void run() {
                    restoreSavedSubtitleNow();
                }
            }, 250L);
            return;
        }
        subtitleRestoreWaits = 0;
        item.subtitleGuid = wanted;
        new Thread(new Runnable() {
            public void run() {
                final List<SubtitleTrack> tracks = new ArrayList<SubtitleTrack>();
                try {
                    tracks.addAll(api.listSubtitles(cfg, item));
                } catch (Throwable t) {
                    L.w("Player", "字幕状态恢复失败：" + t);
                }
                SubtitleTrack hit = null;
                boolean byPref = false;
                // 设置里的「首选字幕语言」：用户没手动选过这条片源时优先匹配语言
                if (!item.subtitleSelectionExplicit && remembered == null
                        && prefLanguage(KEY_SUBTITLE_LANG) != 0) {
                    hit = matchSubtitleLanguage(tracks, prefLanguage(KEY_SUBTITLE_LANG));
                    byPref = hit != null;
                }
                if (hit == null) {
                    for (int i = 0; i < tracks.size(); i++) {
                        if (tracks.get(i).guid.equals(wanted)) {
                            hit = tracks.get(i);
                            break;
                        }
                    }
                }
                if (hit == null && wanted.length() == 0) {
                    // play/info 的 subtitle_guid 是空串（实测 4K 片源普遍如此），
                    // 而 stream/list 里标了 is_default 的字幕才是网页端自动选的轨道。
                    for (int i = 0; i < tracks.size(); i++) {
                        if (tracks.get(i).isDefault) {
                            hit = tracks.get(i);
                            break;
                        }
                    }
                }
                if (byPref) {
                    L.i("Player", "首选字幕语言命中：" + hit.displayName()
                            + " lang=" + hit.language);
                }
                final SubtitleTrack found = hit;
                ui.post(new Runnable() {
                    public void run() {
                        if (destroyed) {
                            return;
                        }
                        // 用户在等待期间已手动改选 / 关闭，就丢弃这次自动恢复
                        if (found == null || activeSubtitle != null
                                || !wanted.equals(item.subtitleGuid)) {
                            return;
                        }
                        // 内嵌轨要靠重建会话让 NAS 烧录，必须把 guid 写回去
                        item.subtitleGuid = found.guid;
                        activeSubtitle = found;
                        subtitleFormat = found.format == null ? "" : found.format;
                        subtitleStatus = "字幕：" + found.displayName();
                        L.i("Osd", "subtitle restore=" + (wanted.length() == 0 ? "default" : "saved")
                                + " track=" + found.displayName()
                                + " burned=" + found.isBurnedIn());
                        // 同样先实测文本下载：直连模式下 NAS 不烧录字幕，
                        // 只有客户端按时间轴渲染才能保证字幕真的出现。
                        loadExternalSubtitle(found);
                    }
                });
            }
        }, "fntv-subtitle-restore").start();
    }

    // ------------------------------------------------------------------
    // 选集 / 上一集 / 下一集
    // ------------------------------------------------------------------

    /**
     * 起播后异步读取同一季的兄弟集。单集 / 电影 / 直播没有 seasonGuid，
     * 直接返回 —— 此时选集入口保持隐藏，符合「单集片源不出现选集」。
     */
    private void loadEpisodeContext() {
        final String seasonGuid = item == null ? "" : item.seasonGuid;
        if (liveMode || seasonGuid == null || seasonGuid.length() == 0) {
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                final List<MediaItem> eps = new ArrayList<MediaItem>();
                try {
                    eps.addAll(api.listEpisodes(cfg, seasonGuid));
                } catch (Throwable t) {
                    L.w("Player", "兄弟集读取失败：" + t.getMessage());
                }
                ui.post(new Runnable() {
                    public void run() {
                        episodesLoaded = true;
                        siblingEpisodes.clear();
                        siblingEpisodes.addAll(eps);
                        episodeAt = -1;
                        for (int i = 0; i < siblingEpisodes.size(); i++) {
                            if (item.guid.equals(siblingEpisodes.get(i).guid)) {
                                episodeAt = i;
                                break;
                            }
                        }
                        L.i("Player", "选集加载 " + siblingEpisodes.size() + " 集，当前第 "
                                + (episodeAt + 1) + " 集");
                    }
                });
            }
        }, "fntv-siblings").start();
    }

    /** 上一集 / 下一集：按兄弟集顺序切换，边界只提示不切。 */
    private void switchEpisode(int delta) {
        if (!episodesLoaded) {
            L.w("Player", "切集失败：选集尚未加载 delta=" + delta);
            showNotice("正在读取剧集…");
            return;
        }
        if (siblingEpisodes.size() <= 1 || episodeAt < 0) {
            L.w("Player", "切集失败：兄弟集=" + siblingEpisodes.size()
                    + " 当前序号=" + episodeAt);
            showNotice("当前没有可切换的剧集");
            return;
        }
        int next = episodeAt + delta;
        if (next < 0) {
            L.i("Player", "切集忽略：已经是第一集");
            showNotice("已经是第一集");
            return;
        }
        if (next >= siblingEpisodes.size()) {
            L.i("Player", "切集忽略：已经是最后一集（共 " + siblingEpisodes.size() + " 集）");
            showNotice("已经是最后一集");
            return;
        }
        openEpisode(siblingEpisodes.get(next));
    }

    /**
     * 播完自动切下一集。返回 true 表示已发起切换；任何不可切的原因都留日志，
     * 不再像以前那样静默失败。
     */
    private boolean autoplayNextEpisode() {
        if (!episodesLoaded) {
            L.w("Player", "自动连播跳过：选集尚未加载");
            return false;
        }
        if (siblingEpisodes.size() <= 1 || episodeAt < 0) {
            L.w("Player", "自动连播跳过：兄弟集=" + siblingEpisodes.size()
                    + " 当前序号=" + episodeAt);
            return false;
        }
        int next = episodeAt + 1;
        if (next >= siblingEpisodes.size()) {
            L.i("Player", "自动连播结束：已经是最后一集（共 " + siblingEpisodes.size() + " 集）");
            return false;
        }
        MediaItem ep = siblingEpisodes.get(next);
        L.i("Player", "自动连播：切入第 " + (next + 1) + " 集 " + ep.displayTitle());
        openEpisode(ep);
        return true;
    }

    /** 官方 dialog_play_end：全屏遮罩 + 播放结束 + 490×280 封面 + 标题/副标题 + 三按钮。 */



    /** 播放结束按钮统一使用 Holo Button。 */


    /** 与详情页一致：新开一个播放器 Activity，退出前上报当前集进度。 */
    private void openEpisode(MediaItem ep) {
        L.i("Player", "切换剧集 -> " + ep.displayTitle());
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("item", Json.stringify(ep.toJson()));
        App.from(this).config().saveLastItem(Json.stringify(ep.toJson()));
        reportOnExit(false);
        startActivity(i);
        finish();
    }


    /** 字幕/清晰度切换后重建播放会话并从当前位置续播。 */
    private void rebuildPlayback(String notice) {
        int pos = 0;
        try {
            if (player != null) {
                pos = (int) toAbsolutePositionMs(player.getPositionMs());
            }
        } catch (Throwable ignored) {
        }
        resumeAtMs = pos;
        // 先停心跳：旧会话不再被续命，配合 buildPlan 里的 quitSession 释放 NAS 转码槽。
        if (sessionKeeper != null) {
            sessionKeeper.stopHeartbeat();
        }
        releasePlayer();
        stallRecoveries = 0;
        degradeLevel = 0;
        userPaused = false;
        startRequested = false;
        prepared = false;
        showNotice(notice);
        loading.setText("正在应用设置…");
        showLoading();
        showOsd();
        buildPlan();
    }

    /**
     * 起播看门狗（渐进等待）。
     *
     * 判据不再只看时间，而是问本地代理：
     *  - 有分片请求在途且已等待 >1 秒 → NAS 正在转码预热，继续等；
     *  - 距上次收到媒体字节 <16 秒 → 还在出数据，继续等；
     *  - 两者都不满足且已过 16 秒 → 真的没数据，交给回退状态机重试/换流；
     *  - 48 秒硬上限兜底。
     */
    private final Runnable prepareWatchdog = new Runnable() {
        public void run() {
            if (prepared || player == null) {
                return;
            }
            long elapsed = System.currentTimeMillis() - prepareStartedAt;
            if (liveMode && "JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
                // Jellyfin live never enters LiveProxy, so its startup must have its own
                // finite deadline even when the engine never reports prepared/error.
                long startupCap = PlaybackStartupPolicy.liveTimeoutMs(true,
                        authProxy != null && authProxy.ownsUrl(currentPlaylistUrl));
                if (elapsed < startupCap) {
                    loading.setText("正在缓冲直播画面… " + (elapsed / 1000L) + "s");
                    ui.postDelayed(this, 1000L);
                    return;
                }
                L.w("Player", "Jellyfin 直播起播超过 " + (elapsed / 1000L) + " 秒仍未 prepared");
                if (jellyfinRoute.fallbackOnce(lastCandidate, cfg.baseUrl, 2)
                        && startJellyfinProxyFallback("直播起播超时")) {
                    return;
                }
                releasePlayer();
                if (fallback != null) {
                    fallback.onFailure(FailureReason.PLAYBACK_FAILED,
                            "Jellyfin 直播起播超过 " + (elapsed / 1000L) + " 秒");
                }
                return;
            }
            if (liveMode) {
                // fnOS 直播仍由 LiveProxy 负责失败判据，保持原有语义。
                // 分片连续失败（实测 EO 线路必然 ECONNRESET）或长时间没有任何字节，
                // 就立刻判这条线路不可用，交给回退链换源，不必像点播那样等 16 秒。
                long el = System.currentTimeMillis() - prepareStartedAt;
                LiveProxy lp = LiveProxy.get();
                if (lp.isLineDead(currentPlaylistUrl)) {
                    L.w("Player", "直播线路分片连续失败，判定不可用（" + (el / 1000L) + "s）");
                    // 先释放这台内核：它随时可能迟到地报 onPrepared，会把状态机标成
                    // 「已成功」，之后同一台内核再抛的错误就会直接 ABORT 掉整个计划。
                    releasePlayer();
                    if (fallback != null) {
                        fallback.onFailure(FailureReason.PLAYBACK_FAILED, "直播线路连续取分片失败");
                    }
                    return;
                }
                long idle = lp.idleSinceLastByteMs(currentPlaylistUrl);
                if (idle >= LIVE_PREPARE_IDLE_MS) {
                    L.w("Player", "直播线路 " + (idle / 1000L) + " 秒没有分片数据，判定不可用");
                    releasePlayer();
                    if (fallback != null) {
                        fallback.onFailure(FailureReason.PLAYBACK_FAILED,
                                "直播线路 " + (idle / 1000L) + " 秒无数据");
                    }
                    return;
                }
                loading.setText("正在缓冲直播画面… " + (el / 1000L) + "s");
                ui.postDelayed(this, 1000L);
                return;
            }
            // 16s/48s 这套阈值是给 MediaPlayer 调的（它就绪后立刻持续拉流）。
            // ExoPlayer 先解析主列表、再按缓冲水位逐段请求，NAS 冷转码时
            // 代理侧的「已交付字节」会长时间不动，沿用旧阈值会把正常预热的会话误杀。
            boolean legacyPlayer = player.needsHlsClockCorrection();
            long idleLimit = legacyPlayer ? PREPARE_IDLE_LIMIT_MS : PREPARE_IDLE_LIMIT_MS * 4;
            long hardCap = legacyPlayer ? PREPARE_HARD_CAP_MS : PREPARE_HARD_CAP_MS * 3;
            AuthProxy.MediaStatus st = authProxy == null ? null : authProxy.mediaStatus();
            boolean inFlight = st != null && st.inFlight > 0;
            // idleMs 用 Long.MAX 表示「还没有任何请求」；此时按已耗时计，避免
            // 刚起播尚未发出请求的第一帧就被当成「长时间无媒体活动」误杀。
            long idle = (st == null || st.idleMs < 0L || st.idleMs == Long.MAX_VALUE)
                    ? elapsed : st.idleMs;
            // 明确的内核初始化失败：ExoPlayer 连第一次取流请求都没发出来。
            // 老平台的 codec 初始化会在 MediaCodec.start() 里卡死（例如 MStar/UMP
            // gralloc 分配失败后 ACodec 不回调也不抛错），内核不会上报任何错误。
            // 这里的判据不是「慢」而是「一条请求都没有」：只要引擎碰过 URL，
            // 代理的请求计数就会增加，正常冷转码只会慢在首片，不会零请求。
            // 老设备上 MediaCodec 能力枚举单次可达 20 秒以上（mediaserver 里逐个
            // allocateNode），这段零请求是正常的，最多宽限 45 秒；超过仍卡住才判定失败。
            if (!legacyPlayer && "exoplayer2".equals(player.name())
                    && Exo2Engine.isCodecQueryInProgress()
                    && Exo2Engine.codecQueryAgeMs() < 45000L) {
                ui.postDelayed(this, PREPARE_STAGE_MS);
                return;
            }
            if (!legacyPlayer && !"JELLYFIN".equalsIgnoreCase(cfg.apiMode)
                    && elapsed >= ENGINE_START_GRACE_MS && st != null
                    && !inFlight && st.requests - mediaRequestsAtOpen <= 0) {
                EngineFactory.markEngineBroken(player.name(),
                        "启动 " + (elapsed / 1000L) + " 秒未发出取流请求");
                L.w("Player", "内核 " + player.name() + " 启动 " + (elapsed / 1000L)
                        + " 秒未发出任何取流请求（codec/renderer 初始化失败），交回退链处理");
                if (switchToAlternateEngine("内核启动 " + (elapsed / 1000L)
                        + " 秒未发出取流请求（codec/renderer 初始化失败）")) {
                    return;
                }
                if (fallback != null) {
                    fallback.onFailure(FailureReason.DECODER_ERROR,
                            "内核启动 " + (elapsed / 1000L) + " 秒未发出取流请求"
                                    + "（codec/renderer 初始化失败）");
                }
                return;
            }
            if (elapsed >= hardCap) {
                // MStar 等老平台：mstplayer 要攒够一段才回调 prepared，而 NAS 冷转码
                // 首片实测能到 40 秒以上（回落到 MediaPlayer 时更明显）。只要代理
                // 还有在途请求或刚收到过字节，就把上限放宽到 144 秒，避免把正常
                // 预热的会话判死——这正是上一轮 19:15 误杀的直接原因。
                if (legacyPlayer && elapsed < PREPARE_HARD_CAP_MS * 3
                        && (inFlight || idle < idleLimit)) {
                    loading.setText("服务端正在转码" + (elapsed / 1000L) + "s");
                    L.i("Player", "prepare 超过 " + (elapsed / 1000L) + " 秒但 NAS 仍在出片"
                            + "（在途=" + (inFlight ? "1" : "0") + " 空闲=" + (idle / 1000L)
                            + "s），继续等待");
                    ui.postDelayed(this, PREPARE_STAGE_MS);
                    return;
                }
                L.w("Player", "prepareAsync 超过 " + (elapsed / 1000L) + " 秒仍未 prepared："
                        + "在途请求=" + (inFlight ? "1" : "0") + " 空闲=" + (idle / 1000L)
                        + "s 请求数=" + (st == null ? -1 : st.requests)
                        + " 失败=" + (st == null ? -1 : st.failures));
                if (fallback != null) {
                    fallback.onFailure(FailureReason.PLAYBACK_FAILED,
                            "prepareAsync 超过 " + (elapsed / 1000L) + " 秒无媒体数据");
                }
                return;
            }
            if (inFlight && st.waitingMs >= 1000L) {
                loading.setText("服务端正在转码" + (elapsed / 1000L) + "s");
                L.i("Player", "prepare 等待中：首片请求在途 " + (st.waitingMs / 1000L)
                        + "s，累计 " + (elapsed / 1000L) + "s（NAS 转码预热）");
                ui.postDelayed(this, PREPARE_STAGE_MS);
                return;
            }
            if (idle < idleLimit) {
                L.i("Player", "prepare 等待中：媒体流量空闲 " + (idle / 1000L)
                        + "s，累计 " + (elapsed / 1000L) + "s，继续等待");
                ui.postDelayed(this, PREPARE_STAGE_MS);
                return;
            }
            // 媒体请求已经发出，但这么久一帧都没出：老平台上是 codec 初始化卡死
            // （MStar/UMP gralloc 分配返回 -22 后 ACodec 既不回调也不抛错），
            // 与「缓冲慢」不同——慢缓冲至少会推进位置或有首帧。按解码失败处理，
            // 让回退链别再原地重试同一个内核。
            if (!legacyPlayer && lastProgressMs <= 0L) {
                EngineFactory.markEngineBroken(player.name(),
                        "首帧未出 " + (elapsed / 1000L) + " 秒");
                L.w("Player", "内核 " + player.name() + " 已取流但 " + (elapsed / 1000L)
                        + " 秒零首帧（codec/渲染初始化失败）");
                if (switchToAlternateEngine("内核 " + (elapsed / 1000L) + " 秒未出首帧（codec 初始化失败）")) {
                    return;
                }
                if (fallback != null) {
                    fallback.onFailure(FailureReason.DECODER_ERROR,
                            "内核 " + (elapsed / 1000L) + " 秒未出首帧（codec 初始化失败）");
                }
                return;
            }
            L.w("Player", "prepareAsync 无媒体活动 " + (idle / 1000L) + "s（累计 "
                    + (elapsed / 1000L) + "s），判定当前流不可用");
            if (fallback != null) {
                fallback.onFailure(FailureReason.PLAYBACK_FAILED,
                        "prepareAsync 等待 " + (elapsed / 1000L) + " 秒无媒体数据");
            }
        }
    };

    /**
     * 播放进度看门狗。真机 API 17 上出现
     * [OMX.MS.AVC.Decoder] Timed out waiting for output buffers: 0/4 时，
     * MediaPlayer 既不回调 onError 也不回调 onCompletion，画面静止、
     * getCurrentPosition() 不再推进。每 5 秒采样一次，连续 3 次（约 15 秒）
     * 无推进即判定解码停滞，自动降级重建会话，避免只能靠用户拔电源。
     */
    private final Runnable progressWatchdog = new Runnable() {
        public void run() {
            if (player == null || !prepared || userPaused || recovering) {
                scheduleProgressCheck();
                return;
            }
            long pos = -1L;
            try {
                pos = toAbsolutePositionMs(player.getPositionMs());
            } catch (Throwable ignored) {
            }
            long now = SystemClock.elapsedRealtime();
            if (engineBuffering) {
                if (bufferingSinceMs <= 0L
                        || now - bufferingSinceMs < MEDIA_ACTIVE_STALL_GRACE_MS) {
                    showLoading();
                    stalledTicks = 0;
                    stalledSinceMs = 0L;
                    scheduleProgressCheck();
                    return;
                }
                engineBuffering = false;
                bufferingSinceMs = 0L;
            }
            if (SeekSettlePolicy.pendingSeekLanded(seekPending, pos, pendingSeekPositionMs)) {
                seekPending = false;
            }
            if (seekPending && now - seekStartedAtMs >= SEEK_PENDING_TIMEOUT_MS) {
                seekPending = false;
            }
            if (seekPending || now < seekWatchdogGraceUntilMs) {
                boolean moved = pos >= 0L
                        && (lastProgressMs < 0L || Math.abs(pos - lastProgressMs) > 400L);
                if (moved) {
                    lastProgressMs = pos;
                    if (!engineBuffering) {
                        hideLoading();
                    }
                } else if (seekPending || isPlayerWaiting()) {
                    showLoading();
                }
                stalledTicks = 0;
                stalledSinceMs = 0L;
                scheduleProgressCheck();
                return;
            }
            if (pos >= 0L && lastProgressMs >= 0L && pos < lastProgressMs - 1500L) {
                lastProgressMs = pos;
                stalledTicks = 0;
                stalledSinceMs = 0L;
                showLoading();
                scheduleProgressCheck();
                return;
            }
            if (pos >= 0 && (lastProgressMs < 0 || pos > lastProgressMs + 400)) {
                lastProgressMs = pos;
                stalledTicks = 0;
                stalledSinceMs = 0L;
                if (!engineBuffering) {
                    hideLoading();
                }
                // 稳定播放超过 30 秒后，原档重建名额重新可用，避免长片只遇到一次
                // 瞬时错误后就永久失去「原档重试」保护。
                if (sameLevelRetries > 0
                        && System.currentTimeMillis() - healthySinceMs >= HEALTHY_RESET_MS) {
                    sameLevelRetries = 0;
                }
            } else {
                if (stalledSinceMs <= 0L) {
                    stalledSinceMs = now;
                }
                boolean mediaActive = isMediaActive();
                if (mediaActive && now - stalledSinceMs < MEDIA_ACTIVE_STALL_GRACE_MS) {
                    if (isPlayerWaiting()) {
                        showLoading();
                    }
                    stalledTicks = 0;
                    scheduleProgressCheck();
                    return;
                }
                stalledTicks++;
                L.w("Player", "播放进度未推进 " + stalledTicks + "/3（pos=" + pos
                        + " last=" + lastProgressMs + "）");
            }
            if (stalledTicks >= 3) {
                stalledTicks = 0;
                recoverFromStall(pos, false);
                return;
            }
            scheduleProgressCheck();
        }
    };

    private boolean isPlayerWaiting() {
        if (liveMode || authProxy == null) {
            return false;
        }
        AuthProxy.MediaStatus status = authProxy.mediaStatus();
        return status != null && status.inFlight > 0
                && status.waitingMs >= BUFFER_UI_REQUEST_MS;
    }

    private boolean isMediaActive() {
        if (liveMode) {
            return LiveProxy.get().idleSinceLastByteMs(currentPlaylistUrl) < PREPARE_IDLE_LIMIT_MS;
        }
        AuthProxy.MediaStatus status = authProxy == null ? null : authProxy.mediaStatus();
        return status != null
                && (status.inFlight > 0
                || (status.idleMs >= 0L && status.idleMs < PREPARE_IDLE_LIMIT_MS));
    }

    private void scheduleProgressCheck() {
        ui.removeCallbacks(progressWatchdog);
        ui.postDelayed(progressWatchdog, 5000L);
    }

    /**
     * 解码停滞 / 会话失效的分级自愈。
     *
     * 两类触发源：
     *  (1) progressWatchdog 连续 15 秒无进度 → OMX output buffer 超时；
     *  (2) 上游 410 Gone 如实回给播放器后触发 onError → 走回退状态机。
     *
     * 二者共同点：旧的 play_link 已经不可再用，第一动作必须是重新
     * POST /play/play 生成新会话（buildPlan 内部会做），而不是把旧 URL 直接
     * 交给外部系统播放器。真机 60 秒干净观察里，旧实现正是卡在这里：
     * 「检测到停滞 → 第 4 次 → 启动系统播放器 → preset.m3u8 410 → error(1,0)」。
     *
     * 计数按「本次连续卡顿」而不是整个 Activity 生命周期：
     * 只要中间稳定播放超过 HEALTHY_RESET_MS，就把计数归零，长片播放到第 10 分钟
     * 偶发一次过期也能重新走完整恢复链。
     *
     * @param sessionDead true 表示已确认是会话过期（不是解码能力问题），不降画质
     */
    private void recoverFromStall(long pos, boolean sessionDead) {
        if (recovering) {
            return;
        }
        // 直播没有「降画质重转码」这一说：一条线路长时间无数据就直接换下一条，
        // 全部线路都失败才由回退状态机给出最终提示。
        if (liveMode) {
            L.w("Player", "直播画面停滞，切换下一条线路");
            showNotice("信号中断，正在切换线路…");
            recovering = false;
            // 这台内核已经卡死，但可能迟到地补一个 onPrepared；那样状态机会被标成
            // 「已成功」，同一条线路随后的错误就会直接 ABORT。先释放，回调自然作废。
            releasePlayer();
            if (fallback != null) {
                fallback.onDecoderStall("直播线路长时间无数据");
            } else {
                rebuildPlanForRecovery();
            }
            return;
        }
        recovering = true;
        resumeAtMs = Math.max(0L, pos);
        long healthyMs = System.currentTimeMillis() - healthySinceMs;
        if (!sessionDead && healthyMs >= HEALTHY_RESET_MS && stallRecoveries > 0) {
            L.i("Player", "已稳定播放 " + (healthyMs / 1000L)
                    + " 秒，重置连续停滞计数（原 " + stallRecoveries + "）");
            stallRecoveries = 0;
        }
        if (sessionDead) {
            // 会话过期是可自愈的环境变化，与画质/音轨无关，不降档、不累计解码失败。
            stallRecoveries = 0;
            L.w("Player", "播放会话已失效，重建 play_link 并续播 @ " + resumeAtMs + "ms");
            showNotice("播放地址已过期，正在重新连接并续播…");
            rebuildPlanForRecovery();
            return;
        }

        stallRecoveries++;
        L.w("Player", "检测到解码停滞 @ " + resumeAtMs + "ms，第 "
                + stallRecoveries + " 次自动恢复");
        if (stallRecoveries <= MAX_STALL_RECOVERIES) {
            // 第一次卡顿先在当前画质/音轨原档重建：多数 40 秒会话重建后的卡顿只掉一帧，
            // 直接降档会让用户一次抖动就掉到 720P，观感断崖式变糊。
            boolean sameLevel = stallRecoveries == 1;
            if (!sameLevel) {
                if (bitrateController != null) {
                    cfg.transcodeBitrateBps = bitrateController.onStall(SystemClock.uptimeMillis());
                    L.i("Player", "播放卡顿，码率降至 " + cfg.transcodeBitrateBps + " bps");
                }
                degradeLevel = Math.min(3, Math.max(degradeLevel + 1, stallRecoveries - 1));
                sameLevelRetries = 0;
            }
            showNotice(sameLevel ? "播放卡顿：正在按原画质重连并续播…"
                    : "播放卡顿：正在降低画质/音轨规格并续播（第 " + stallRecoveries + " 次）");
            L.w("Player", sameLevel ? "先按原档重建一次（不降档）"
                    : "降级到第 " + degradeLevel + " 档重建");
            rebuildPlanForRecovery();
            return;
        }
        recovering = false;
        L.w("Player", "连续 " + MAX_STALL_RECOVERIES
                + " 次降级仍卡死，交给回退状态机换播放方式（外部地址会先重建会话）");
        if (fallback != null) {
            fallback.onDecoderStall("解码器长时间无响应（OMX output buffer 超时），"
                    + "已尝试 " + MAX_STALL_RECOVERIES + " 次画质/音轨降级仍无法继续");
        } else {
            host.fatal(FailureReason.DECODER_TIMEOUT, "解码器无响应，且没有可用的备选播放方式");
        }
    }

    /**
     * 解码/格式类硬失败后按 NAS 挡位再降一档重建会话。
     * 设备能力只在真正解码时才暴露不足（如 4K H.264 → error(1,-5003)），
     * 旧逻辑此时已没有静态备选候选，只能弹失败框；这里先降档重试。
     */
    private boolean tryDegradeAfterFailure(FailureReason reason, String detail) {
        if (liveMode) {
            // 直播没有 NAS 转码挡位可降：解码失败基本是线路数据残缺（实测 EO 分片
            // 经常被 CDN 重置，解复用后报 error(1,-5003)），降画质只会重建同一批线路。
            // 交给回退状态机换下一条线路。
            return false;
        }
        if (reason == null || !reason.isCodecFailure()
                || reason == FailureReason.NO_ORIGINAL_STREAM) {
            return false;
        }
        if (degradeLevel >= MAX_DEGRADE_LEVEL) {
            return false;
        }
        if (sameLevelRetries < 1) {
            // -5003 常常是会话/解码器未完全释放、或上游短暂 502 伪装成解码失败。
            // 先在同一档位完整释放后重建一次，避免 720→540→480 的连续降档级联。
            sameLevelRetries++;
            stallRecoveries = 0;
            fatalShown = false;
            userPaused = false;
            startRequested = false;
            planReady = false;
            resumeAtMs = lastProgressMs > 0 ? lastProgressMs : lastStartPositionMs;
            L.w("Player", "解码失败，先按原档重建一次（不降档）：" + detail);
            showNotice("播放异常，正在按原画质重试…");
            releasePlayer();
            buildPlan();
            return true;
        }
        sameLevelRetries = 0;
        if (bitrateController != null) {
            cfg.transcodeBitrateBps = bitrateController.onStall(SystemClock.uptimeMillis());
            cfg.forceTranscode = true;
            L.i("Player", "解码失败，码率降至 " + cfg.transcodeBitrateBps + " bps 后重建");
        }
        degradeLevel++;
        stallRecoveries = 0;
        fatalShown = false;
        userPaused = false;
        startRequested = false;
        planReady = false;
        // 还没出过画面时（内核初始化就失败）没有进度可续，沿用本次请求的起播位置，
        // 避免降档重建后从片头重放。
        resumeAtMs = lastProgressMs > 0 ? lastProgressMs : lastStartPositionMs;
        L.w("Player", "解码失败，降级到第 " + degradeLevel + " 档重建播放方案：" + detail);
        showNotice("解码失败，正在降低画质/音轨后重试（第 " + degradeLevel + " 档）");
        releasePlayer();
        buildPlan();
        return true;
    }

    /**
     * 内核级回落：厂商 MediaPlayer 在真正解码/渲染时报错（且框架 MediaCodec 可用），
     * 或 ExoPlayer 出错需要退回厂商管线时，在同一条流、同一进度上换内核再试一次。
     *
     * <p>只在明确的解码/渲染类错误上触发（不含超时、缓冲慢、网络错误），每部片只回落一次；
     * 回落沿用当前候选流与本地鉴权代理地址，不重建选流计划、不发新的 /play/play，
     * 因此字幕（HlsVtt + libass）与 OSD 状态保持不变。
     *
     * <p>151 没有 media.codec 服务，{@link EngineSelector#canFallbackToExo()} 为 false，
     * 厂商内核失败后不会切 Exo（只会卡在 MediaCodec 初始化），直接交给降档与停滞自愈。
     */
    private boolean tryAlternateEngineFallback(FailureReason reason, String detail) {
        if (engineFallbackUsed) {
            return false;
        }
        PlayerEngine cur = player;
        if (cur == null) {
            return false;
        }
        if (EngineSelector.MEDIA_PLAYER.equals(cur.name())
                && !EngineSelector.canFallbackToExo()) {
            return false;
        }
        if (lastCandidate == null || lastCandidate.url == null || lastCandidate.url.length() == 0) {
            return false;
        }
        // 排除了 DECODER_TIMEOUT：卡顿/无响应不属于「硬解不可用」，继续交给降档与停滞自愈。
        if (reason != FailureReason.DECODER_ERROR
                && reason != FailureReason.UNSUPPORTED_FORMAT
                && reason != FailureReason.AUDIO_DECODER_ERROR) {
            return false;
        }
        return switchToAlternateEngine(detail);
    }

    /**
     * 立刻换另一个内核接管当前候选流（同一条代理地址、同一进度）：
     * 厂商 MediaPlayer ↔ ExoPlayer 二选一。
     *
     * <p>用于「内核硬解不可用」这类与码率/分辨率无关的失败：原地降档只会再搭一个
     * 冷启动的 NAS 会话，既慢又不解决问题，所以这里直接换内核；降档逻辑仍然保留给
     * 真正的编码/规格不兼容（{@link #tryDegradeAfterFailure}）。
     */
    private boolean switchToAlternateEngine(String detail) {
        if (engineFallbackUsed) {
            return false;
        }
        PlayerEngine cur = player;
        if (cur == null) {
            return false;
        }
        boolean toExo = EngineSelector.MEDIA_PLAYER.equals(cur.name());
        if (toExo && !EngineSelector.canFallbackToExo()) {
            return false;
        }
        if (lastCandidate == null || lastCandidate.url == null || lastCandidate.url.length() == 0) {
            return false;
        }
        engineFallbackUsed = true;
        long pos = lastProgressMs > 0 ? lastProgressMs : lastStartPositionMs;
        L.w("Player", "内核 " + cur.name() + " 解码/渲染失败，跳过降档切换为 "
                + (toExo ? "ExoPlayer" : "平台 MediaPlayer") + " 续播 @" + pos + "ms：" + detail);
        showNotice(toExo
                ? "平台播放器无法硬解，已切换 ExoPlayer 续播"
                : "当前内核无法硬解，已切换为平台播放器续播");
        resumeAtMs = Math.max(0L, pos);
        if (toExo) {
            forceExoEngine = true;
        } else {
            forcePlatformEngine = true;
        }
        startPlayback(lastCandidate);
        return true;
    }

    private void usePlaylistWindowFallback(long absolutePositionMs) {
        if (!fnosLongSegments) {
            return;
        }
        fnosLongSegments = false;
        playlistWindow = (int) (Math.max(0L, absolutePositionMs) / FNOS_PLAYLIST_WINDOW_MS);
        playlistOffsetMs = (long) playlistWindow * FNOS_PLAYLIST_WINDOW_MS;
        resumeAtMs = Math.max(0L, absolutePositionMs);
        recovering = true;
        L.w("Player", "虚拟长分片不可用，切换窗口兼容模式 @" + resumeAtMs + "ms");
        resetSubtitleTimeline();
        releasePlayer();
        prepared = false;
        startRequested = false;
        planReady = false;
        showNotice("虚拟长分片不可用，正在切换兼容模式…");
        buildPlan();
    }

    private void advancePlaylistWindow(long absolutePositionMs) {
        switchPlaylistWindow(playlistWindow + 1,
                Math.max(playlistOffsetMs + FNOS_PLAYLIST_WINDOW_MS, absolutePositionMs));
    }

    private void switchPlaylistWindow(int window, long absolutePositionMs) {
        if (recovering) {
            return;
        }
        recovering = true;
        playlistWindow = window;
        playlistOffsetMs = (long) playlistWindow * FNOS_PLAYLIST_WINDOW_MS;
        resumeAtMs = absolutePositionMs;
        L.w("Player", "切换 MStar 分片窗口 " + playlistWindow + " @" + resumeAtMs + "ms");
        resetSubtitleTimeline();
        releasePlayer();
        prepared = false;
        startRequested = false;
        planReady = false;
        loading.setText("正在续播下一段…");
        showLoading();
        buildPlan();
    }

    /** 释放播放器并按新的转码参数重新创建播放会话，续播到 resumeAtMs。 */
    private void rebuildPlanForRecovery() {
        releasePlayer();
        startRequested = false;
        planReady = false;
        buildPlan();
    }


    protected void onPause() {
        super.onPause();
        if (seekApplyScheduled) {
            ui.removeCallbacks(applyPendingSeek);
            applyPendingSeek.run();
        }
        stopSeekHold();
        if (player != null && player.isPlaying()) {
            player.pause();
            userPaused = true; // 切后台不能算解码停滞
        }
    }

    protected void onResume() {
        super.onResume();
        if (externalLaunched) {
            externalLaunched = false;
            planGeneration++;
            detachPlaybackSession();
            sessionKeeper.endSessionAsync();
            stopSubtitleWork();
            releasePlayer();
            finish();
            return;
        }
        if (backgroundStopped) {
            backgroundStopped = false;
            userPaused = false;
            startRequested = false;
            prepared = false;
            showLoading();
            loading.setText("正在恢复播放…");
            buildPlan();
            ui.post(progressTicker);
            ui.post(subtitleTicker);
            return;
        }
        userPaused = false;
        lastProgressMs = -1L;
        stalledTicks = 0;
        stalledSinceMs = 0L;
        bufferUiStalledSinceMs = 0L;
        if (engineBuffering) {
            bufferingSinceMs = SystemClock.elapsedRealtime();
        }
        if (player != null && prepared) {
            try {
                if (!player.isPlaying()) {
                    player.play();
                }
            } catch (Throwable ignored) {
            }
            scheduleProgressCheck();
        }
    }

    protected void onStop() {
        super.onStop();
        if (externalLaunched) {
            if (authProxy != null) {
                authProxy.releaseSessionWhenIdle(60000L);
            }
            return;
        }
        if (isFinishing() || destroyed) {
            return;
        }
        backgroundStopped = true;
        try {
            if (player != null) {
                long pos = toAbsolutePositionMs(player.getPositionMs());
                if (pos > 0L) {
                    resumeAtMs = pos;
                    lastProgressMs = pos;
                }
            }
        } catch (Throwable ignored) {
        }
        planGeneration++;
        planReady = false;
        startRequested = false;
        jellyfinRoute.reset();
        directFailures.clear();
        prepared = false;
        ui.removeCallbacks(progressTicker);
        ui.removeCallbacks(subtitleTicker);
        detachPlaybackSession();
        String current = sessionKeeper == null ? "" : sessionKeeper.currentPlayLink();
        if (sessionKeeper != null) {
            sessionKeeper.endSessionAsync();
        }
        endPlanSessions(plan, current);
        releasePlayer();
        stopSubtitleWork();
    }

    protected void onDestroy() {
        destroyed = true;
        planGeneration++;
        jellyfinRoute.reset();
        directFailures.clear();
        reportOnExit(false);
        dismissPlayerDialog();
        hideErrorPanel();
        if (mediaController != null) mediaController.hide();
        stopSeekHold();
        ui.removeCallbacks(seekIndicatorClear);
        ui.removeCallbacks(noticeClear);
        ui.removeCallbacks(progressTicker);
        ui.removeCallbacks(subtitleTicker);
        ui.removeCallbacks(prepareWatchdog);
        ui.removeCallbacks(progressWatchdog);
        if (sessionKeeper != null) {
            sessionKeeper.clearExpiredHook();
            sessionKeeper.clearRenewedHook();
            if (!externalLaunched) {
                detachPlaybackSession();
                String current = sessionKeeper.currentPlayLink();
                sessionKeeper.endSessionAsync();
                endPlanSessions(plan, current);
            }
        } else if (authProxy != null && !externalLaunched) {
            detachPlaybackSession();
        }
        if (externalLaunched && authProxy != null) {
            authProxy.releaseSessionWhenIdle(60000L);
        }
        releasePlayer();
        stopSubtitleWork();
        hlsClock.stop();
        if (libass != null) {
            libass.release();
            libass = null;
        }
        super.onDestroy();
    }
}
