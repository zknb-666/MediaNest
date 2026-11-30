package com.juying.medianest.ui;

/**
 * 播放器 OSD 的遥控器按键策略。纯 Java（不依赖 Android SDK），便于独立编译与验证。
 *
 * 规则：
 * <ul>
 *   <li>OSD 收起：左 / 右键快退 / 快进，确认与播放键切换播放状态；</li>
 *   <li>OSD 收起：上 / 下键唤醒 OSD，菜单与信息键打开对应界面；</li>
 *   <li>OSD 展开：方向键移动焦点，确认键触发当前焦点控件；</li>
 *   <li>面板优先消费按键，返回键只关闭最上层；</li>
 *   <li>焦点只在「仍存在且可见」的控件间循环，已移除或隐藏的控件不参与。</li>
 * </ul>
 */
public final class OsdKeys {

    /** 从最后一次操作起计时，5 秒无操作自动收起 OSD（保持播放状态）。 */
    public static final long TIMEOUT_MS = 5000L;

    // 数值与 android.view.KeyEvent 的 KEYCODE_* 保持一致
    public static final int KEY_DPAD_UP = 19;
    public static final int KEY_DPAD_DOWN = 20;
    public static final int KEY_DPAD_LEFT = 21;
    public static final int KEY_DPAD_RIGHT = 22;
    public static final int KEY_DPAD_CENTER = 23;
    public static final int KEY_SPACE = 62;
    public static final int KEY_ENTER = 66;
    public static final int KEY_MEDIA_PLAY_PAUSE = 85;
    public static final int KEY_MEDIA_REWIND = 89;
    public static final int KEY_MEDIA_FAST_FORWARD = 90;
    public static final int KEY_BUTTON_A = 96;
    public static final int KEY_MEDIA_PLAY = 126;
    public static final int KEY_MEDIA_PAUSE = 127;
    public static final int KEY_BACK = 4;
    public static final int KEY_MENU = 82;
    public static final int KEY_INFO = 165;

    public enum Panel {
        NONE, EPISODES, QUALITY, SUBTITLE, AUDIO, SPEED, SETTINGS,
        PLAY_INFO, SUBTITLE_ADJUST, ERROR
    }

    public enum Action {
        NONE, SHOW_OSD, HIDE_OSD, TOGGLE_PLAY, SEEK_BACK, SEEK_FORWARD,
        FOCUS_UP, FOCUS_DOWN, FOCUS_LEFT, FOCUS_RIGHT, ACTIVATE,
        CLOSE_PANEL, EXIT, SHOW_INFO, SHOW_MENU, ADJUST_SUBTITLE
    }

    public static boolean isOk(int code) {
        return code == KEY_DPAD_CENTER || code == KEY_ENTER || code == KEY_BUTTON_A
                || code == KEY_SPACE;
    }

    public static boolean isDirection(int code) {
        return code == KEY_DPAD_UP || code == KEY_DPAD_DOWN
                || code == KEY_DPAD_LEFT || code == KEY_DPAD_RIGHT;
    }

    public static boolean isSeekLeft(int code) {
        return code == KEY_DPAD_LEFT || code == KEY_MEDIA_REWIND;
    }

    public static boolean isSeekRight(int code) {
        return code == KEY_DPAD_RIGHT || code == KEY_MEDIA_FAST_FORWARD;
    }

    public static boolean isPlayPause(int code) {
        return code == KEY_MEDIA_PLAY_PAUSE || code == KEY_MEDIA_PLAY
                || code == KEY_MEDIA_PAUSE;
    }

    /**
     * 依据 OSD 与面板状态解析按键动作。播放器只负责执行这个动作，不再散落判断。
     */
    public static Action action(boolean osdVisible, Panel panel, int keyCode) {
        Panel safePanel = panel == null ? Panel.NONE : panel;
        // 媒体播放 / 暂停键始终切换播放状态，包括错误面板。
        if (isPlayPause(keyCode)) return Action.TOGGLE_PLAY;
        if (safePanel == Panel.ERROR) {
            if (keyCode == KEY_BACK) return Action.EXIT;
            if (isOk(keyCode)) return Action.ACTIVATE;
            if (keyCode == KEY_DPAD_LEFT || keyCode == KEY_DPAD_RIGHT
                    || keyCode == KEY_DPAD_UP || keyCode == KEY_DPAD_DOWN) {
                return keyCode == KEY_DPAD_LEFT || keyCode == KEY_DPAD_UP
                        ? Action.FOCUS_LEFT : Action.FOCUS_RIGHT;
            }
            return Action.NONE;
        }
        if (safePanel == Panel.PLAY_INFO) {
            if (keyCode == KEY_BACK || isOk(keyCode)) return Action.CLOSE_PANEL;
            if (keyCode == KEY_INFO) return Action.CLOSE_PANEL;
            return Action.NONE;
        }
        if (safePanel == Panel.SUBTITLE_ADJUST) {
            if (keyCode == KEY_BACK) return Action.CLOSE_PANEL;
            if (isOk(keyCode)) return Action.ACTIVATE;
            if (keyCode == KEY_DPAD_UP) return Action.FOCUS_UP;
            if (keyCode == KEY_DPAD_DOWN) return Action.FOCUS_DOWN;
            if (keyCode == KEY_DPAD_LEFT || keyCode == KEY_DPAD_RIGHT) return Action.ADJUST_SUBTITLE;
            return Action.NONE;
        }
        if (safePanel != Panel.NONE) {
            if (keyCode == KEY_BACK) return Action.CLOSE_PANEL;
            if (isOk(keyCode)) return Action.ACTIVATE;
            if (keyCode == KEY_DPAD_UP) return Action.FOCUS_UP;
            if (keyCode == KEY_DPAD_DOWN) return Action.FOCUS_DOWN;
            if (keyCode == KEY_DPAD_LEFT) return Action.FOCUS_LEFT;
            if (keyCode == KEY_DPAD_RIGHT) return Action.FOCUS_RIGHT;
            return Action.NONE;
        }
        if (!osdVisible) {
            if (isSeekLeft(keyCode)) return Action.SEEK_BACK;
            if (isSeekRight(keyCode)) return Action.SEEK_FORWARD;
            if (isOk(keyCode) || isPlayPause(keyCode)) return Action.TOGGLE_PLAY;
            if (keyCode == KEY_DPAD_UP || keyCode == KEY_DPAD_DOWN) return Action.SHOW_OSD;
            if (keyCode == KEY_MENU) return Action.SHOW_MENU;
            if (keyCode == KEY_INFO) return Action.SHOW_INFO;
            if (keyCode == KEY_BACK) return Action.EXIT;
            return Action.NONE;
        }
        if (isOk(keyCode)) return Action.ACTIVATE;
        if (isPlayPause(keyCode)) return Action.TOGGLE_PLAY;
        if (keyCode == KEY_DPAD_UP) return Action.FOCUS_UP;
        if (keyCode == KEY_DPAD_DOWN) return Action.FOCUS_DOWN;
        if (keyCode == KEY_DPAD_LEFT) return Action.FOCUS_LEFT;
        if (keyCode == KEY_DPAD_RIGHT) return Action.FOCUS_RIGHT;
        if (keyCode == KEY_BACK) return Action.HIDE_OSD;
        if (keyCode == KEY_MENU) return Action.SHOW_MENU;
        if (keyCode == KEY_INFO) return Action.SHOW_INFO;
        return Action.NONE;
    }

    public static Action back(boolean osdVisible, Panel panel) {
        Panel safePanel = panel == null ? Panel.NONE : panel;
        if (safePanel == Panel.ERROR) return Action.EXIT;
        if (safePanel != Panel.NONE) return Action.CLOSE_PANEL;
        return osdVisible ? Action.HIDE_OSD : Action.EXIT;
    }

    /** 该动作是否属于「用户操作」，需要重算 5 秒收起计时。 */
    public static boolean isUserOperation(int code) {
        return isDirection(code) || isOk(code) || isPlayPause(code);
    }

    /**
     * 焦点循环：只在 visible=true 的位置之间跳转。
     *
     * @param visible 每个位置对应的控件是否仍存在且可见
     * @param current 当前焦点下标；-1 或指向不可见位置时按方向取第一个 / 最后一个可见项
     * @param dir     +1 下一步，-1 上一步
     * @return 下一个可见下标；没有任何可见控件时返回 -1
     */
    public static int nextVisible(boolean[] visible, int current, int dir) {
        if (visible == null || visible.length == 0) {
            return -1;
        }
        int n = visible.length;
        int count = 0;
        for (int i = 0; i < n; i++) {
            if (visible[i]) {
                count++;
            }
        }
        if (count == 0) {
            return -1;
        }
        int i;
        if (current < 0) {
            i = dir >= 0 ? 0 : n - 1;
        } else if (current >= n || !visible[current]) {
            // 焦点落在已隐藏 / 越界控件上：从该位置沿方向找最近的有效控件
            i = (Math.max(0, Math.min(current, n - 1)) + dir + n) % n;
        } else {
            i = (current + dir + n) % n;
        }
        for (int step = 0; step < n; step++) {
            if (visible[i]) {
                return i;
            }
            i = (i + dir + n) % n;
        }
        return -1;
    }

    private OsdKeys() {
    }
}
