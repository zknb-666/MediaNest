package com.juying.medianest.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class OsdKeysTest {
    @Test
    public void hiddenOsdSeeksAndTogglesWithoutWaking() {
        assertEquals(OsdKeys.Action.SEEK_BACK,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_LEFT));
        assertEquals(OsdKeys.Action.SEEK_FORWARD,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_RIGHT));
        assertEquals(OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_CENTER));
    }

    @Test
    public void hiddenOsdWakesOnVerticalMenuOrInfo() {
        assertEquals(OsdKeys.Action.SHOW_OSD,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_UP));
        assertEquals(OsdKeys.Action.SHOW_OSD,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_DOWN));
        assertEquals(OsdKeys.Action.SHOW_MENU,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_MENU));
        assertEquals(OsdKeys.Action.SHOW_INFO,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_INFO));
    }

    @Test
    public void visibleOsdMovesFocusInsteadOfSeeking() {
        assertEquals(OsdKeys.Action.FOCUS_LEFT,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_LEFT));
        assertEquals(OsdKeys.Action.FOCUS_RIGHT,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_RIGHT));
        assertEquals(OsdKeys.Action.FOCUS_UP,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_UP));
        assertEquals(OsdKeys.Action.FOCUS_DOWN,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_DOWN));
        assertEquals(OsdKeys.Action.ACTIVATE,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_CENTER));
    }

    @Test
    public void backClosesOnlyTopLayer() {
        assertEquals(OsdKeys.Action.CLOSE_PANEL,
                OsdKeys.back(true, OsdKeys.Panel.SETTINGS));
        assertEquals(OsdKeys.Action.HIDE_OSD,
                OsdKeys.back(true, OsdKeys.Panel.NONE));
        assertEquals(OsdKeys.Action.EXIT,
                OsdKeys.back(false, OsdKeys.Panel.NONE));
        assertEquals(OsdKeys.Action.EXIT,
                OsdKeys.back(true, OsdKeys.Panel.ERROR));
    }

    @Test
    public void panelsConsumeDirectionsAndOk() {
        assertEquals(OsdKeys.Action.FOCUS_DOWN,
                OsdKeys.action(true, OsdKeys.Panel.EPISODES, OsdKeys.KEY_DPAD_DOWN));
        assertEquals(OsdKeys.Action.ACTIVATE,
                OsdKeys.action(true, OsdKeys.Panel.EPISODES, OsdKeys.KEY_DPAD_CENTER));
        assertEquals(OsdKeys.Action.NONE,
                OsdKeys.action(true, OsdKeys.Panel.PLAY_INFO, OsdKeys.KEY_DPAD_LEFT));
        assertEquals(OsdKeys.Action.CLOSE_PANEL,
                OsdKeys.action(true, OsdKeys.Panel.PLAY_INFO, OsdKeys.KEY_BACK));
        assertEquals(OsdKeys.Action.ADJUST_SUBTITLE,
                OsdKeys.action(true, OsdKeys.Panel.SUBTITLE_ADJUST, OsdKeys.KEY_DPAD_RIGHT));
    }

    @Test
    public void focusSkipsHiddenControls() {
        boolean[] visible = {true, false, true, false};
        assertEquals(2, OsdKeys.nextVisible(visible, 0, 1));
        assertEquals(0, OsdKeys.nextVisible(visible, 2, -1));
        assertEquals(0, OsdKeys.nextVisible(visible, -1, 1));
        assertEquals(-1, OsdKeys.nextVisible(new boolean[]{false, false}, 0, 1));
    }

    @Test
    public void errorPanelMediaKeysAlwaysTogglePlay() {
        int[] mediaKeys = {
                OsdKeys.KEY_MEDIA_PLAY_PAUSE,
                OsdKeys.KEY_MEDIA_PLAY,
                OsdKeys.KEY_MEDIA_PAUSE
        };
        for (boolean osdVisible : new boolean[]{false, true}) {
            for (int keyCode : mediaKeys) {
                assertEquals(OsdKeys.Action.TOGGLE_PLAY,
                        OsdKeys.action(osdVisible, OsdKeys.Panel.ERROR, keyCode));
            }
        }
    }

    @Test
    public void actionMatchesFullStateTableForEveryKeyClass() {
        int[][] keyClasses = {
                {OsdKeys.KEY_DPAD_LEFT},
                {OsdKeys.KEY_MEDIA_REWIND},
                {OsdKeys.KEY_DPAD_RIGHT},
                {OsdKeys.KEY_MEDIA_FAST_FORWARD},
                {OsdKeys.KEY_DPAD_UP},
                {OsdKeys.KEY_DPAD_DOWN},
                {OsdKeys.KEY_DPAD_CENTER, OsdKeys.KEY_ENTER,
                        OsdKeys.KEY_BUTTON_A, OsdKeys.KEY_SPACE},
                {OsdKeys.KEY_MEDIA_PLAY_PAUSE, OsdKeys.KEY_MEDIA_PLAY,
                        OsdKeys.KEY_MEDIA_PAUSE},
                {OsdKeys.KEY_BACK},
                {OsdKeys.KEY_MENU},
                {OsdKeys.KEY_INFO},
                {0}
        };
        OsdKeys.Action[] hidden = {
                OsdKeys.Action.SEEK_BACK, OsdKeys.Action.SEEK_BACK,
                OsdKeys.Action.SEEK_FORWARD, OsdKeys.Action.SEEK_FORWARD,
                OsdKeys.Action.SHOW_OSD, OsdKeys.Action.SHOW_OSD,
                OsdKeys.Action.TOGGLE_PLAY, OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.Action.EXIT, OsdKeys.Action.SHOW_MENU,
                OsdKeys.Action.SHOW_INFO, OsdKeys.Action.NONE
        };
        OsdKeys.Action[] visible = {
                OsdKeys.Action.FOCUS_LEFT, OsdKeys.Action.NONE,
                OsdKeys.Action.FOCUS_RIGHT, OsdKeys.Action.NONE,
                OsdKeys.Action.FOCUS_UP, OsdKeys.Action.FOCUS_DOWN,
                OsdKeys.Action.ACTIVATE, OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.Action.HIDE_OSD, OsdKeys.Action.SHOW_MENU,
                OsdKeys.Action.SHOW_INFO, OsdKeys.Action.NONE
        };
        OsdKeys.Action[] standardPanel = {
                OsdKeys.Action.FOCUS_LEFT, OsdKeys.Action.NONE,
                OsdKeys.Action.FOCUS_RIGHT, OsdKeys.Action.NONE,
                OsdKeys.Action.FOCUS_UP, OsdKeys.Action.FOCUS_DOWN,
                OsdKeys.Action.ACTIVATE, OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.Action.CLOSE_PANEL, OsdKeys.Action.NONE,
                OsdKeys.Action.NONE, OsdKeys.Action.NONE
        };
        OsdKeys.Action[] playInfo = {
                OsdKeys.Action.NONE, OsdKeys.Action.NONE,
                OsdKeys.Action.NONE, OsdKeys.Action.NONE,
                OsdKeys.Action.NONE, OsdKeys.Action.NONE,
                OsdKeys.Action.CLOSE_PANEL, OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.Action.CLOSE_PANEL, OsdKeys.Action.NONE,
                OsdKeys.Action.CLOSE_PANEL, OsdKeys.Action.NONE
        };
        OsdKeys.Action[] subtitleAdjust = {
                OsdKeys.Action.ADJUST_SUBTITLE, OsdKeys.Action.NONE,
                OsdKeys.Action.ADJUST_SUBTITLE, OsdKeys.Action.NONE,
                OsdKeys.Action.FOCUS_UP, OsdKeys.Action.FOCUS_DOWN,
                OsdKeys.Action.ACTIVATE, OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.Action.CLOSE_PANEL, OsdKeys.Action.NONE,
                OsdKeys.Action.NONE, OsdKeys.Action.NONE
        };
        OsdKeys.Action[] error = {
                OsdKeys.Action.FOCUS_LEFT, OsdKeys.Action.NONE,
                OsdKeys.Action.FOCUS_RIGHT, OsdKeys.Action.NONE,
                OsdKeys.Action.FOCUS_LEFT, OsdKeys.Action.FOCUS_RIGHT,
                OsdKeys.Action.ACTIVATE, OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.Action.EXIT, OsdKeys.Action.NONE,
                OsdKeys.Action.NONE, OsdKeys.Action.NONE
        };

        for (OsdKeys.Panel panel : panelsIncludingNull()) {
            for (boolean osdVisible : new boolean[]{false, true}) {
                OsdKeys.Action[] expected = expectedActions(
                        panel, osdVisible, hidden, visible, standardPanel,
                        playInfo, subtitleAdjust, error);
                for (int keyClass = 0; keyClass < keyClasses.length; keyClass++) {
                    for (int keyCode : keyClasses[keyClass]) {
                        String state = "panel=" + panel + ", osdVisible=" + osdVisible
                                + ", keyCode=" + keyCode;
                        assertEquals(state, expected[keyClass],
                                OsdKeys.action(osdVisible, panel, keyCode));
                    }
                }
            }
        }
    }

    @Test
    public void backMatchesFullStateTable() {
        for (OsdKeys.Panel panel : panelsIncludingNull()) {
            for (boolean osdVisible : new boolean[]{false, true}) {
                OsdKeys.Panel safePanel = panel == null ? OsdKeys.Panel.NONE : panel;
                OsdKeys.Action expected;
                if (safePanel == OsdKeys.Panel.ERROR) {
                    expected = OsdKeys.Action.EXIT;
                } else if (safePanel != OsdKeys.Panel.NONE) {
                    expected = OsdKeys.Action.CLOSE_PANEL;
                } else {
                    expected = osdVisible ? OsdKeys.Action.HIDE_OSD : OsdKeys.Action.EXIT;
                }
                assertEquals("panel=" + panel + ", osdVisible=" + osdVisible,
                        expected, OsdKeys.back(osdVisible, panel));
            }
        }
    }

    @Test
    public void nextVisibleHandlesEdgeCases() {
        Object[][] cases = {
                {null, 0, 1, -1},
                {new boolean[0], 0, 1, -1},
                {new boolean[]{false, false}, 0, 1, -1},
                {new boolean[]{true}, 0, 1, 0},
                {new boolean[]{true, true}, 1, 1, 0},
                {new boolean[]{true, true}, 0, -1, 1},
                {new boolean[]{true, false, true}, 0, -1, 2},
                {new boolean[]{true, false, true}, -1, -1, 2},
                {new boolean[]{true, false, true}, 1, 1, 2},
                {new boolean[]{true, false, true}, 1, -1, 0},
                {new boolean[]{true, false, true}, 3, 1, 0},
                {new boolean[]{true, false, true}, 99, -1, 0},
                {new boolean[]{true, false, true}, 0, 0, 0}
        };
        for (Object[] testCase : cases) {
            boolean[] visible = (boolean[]) testCase[0];
            int current = (Integer) testCase[1];
            int dir = (Integer) testCase[2];
            int expected = (Integer) testCase[3];
            assertEquals("visible=" + java.util.Arrays.toString(visible)
                            + ", current=" + current + ", dir=" + dir,
                    expected, OsdKeys.nextVisible(visible, current, dir));
        }
    }

    @Test
    public void compatibilityHelpersCoverTheirKeyClasses() {
        int[] ok = {OsdKeys.KEY_DPAD_CENTER, OsdKeys.KEY_ENTER,
                OsdKeys.KEY_BUTTON_A, OsdKeys.KEY_SPACE};
        int[] directions = {OsdKeys.KEY_DPAD_UP, OsdKeys.KEY_DPAD_DOWN,
                OsdKeys.KEY_DPAD_LEFT, OsdKeys.KEY_DPAD_RIGHT};
        int[] playPause = {OsdKeys.KEY_MEDIA_PLAY_PAUSE,
                OsdKeys.KEY_MEDIA_PLAY, OsdKeys.KEY_MEDIA_PAUSE};
        for (int keyCode : ok) {
            assertEquals(true, OsdKeys.isOk(keyCode));
            assertEquals(true, OsdKeys.isUserOperation(keyCode));
        }
        for (int keyCode : directions) {
            assertEquals(true, OsdKeys.isDirection(keyCode));
            assertEquals(true, OsdKeys.isUserOperation(keyCode));
        }
        for (int keyCode : playPause) {
            assertEquals(true, OsdKeys.isPlayPause(keyCode));
            assertEquals(true, OsdKeys.isUserOperation(keyCode));
        }
        assertEquals(true, OsdKeys.isSeekLeft(OsdKeys.KEY_DPAD_LEFT));
        assertEquals(true, OsdKeys.isSeekLeft(OsdKeys.KEY_MEDIA_REWIND));
        assertEquals(true, OsdKeys.isSeekRight(OsdKeys.KEY_DPAD_RIGHT));
        assertEquals(true, OsdKeys.isSeekRight(OsdKeys.KEY_MEDIA_FAST_FORWARD));
        assertEquals(false, OsdKeys.isUserOperation(OsdKeys.KEY_BACK));
        assertEquals(false, OsdKeys.isUserOperation(OsdKeys.KEY_MENU));
        assertEquals(false, OsdKeys.isUserOperation(OsdKeys.KEY_INFO));
    }

    private static OsdKeys.Panel[] panelsIncludingNull() {
        OsdKeys.Panel[] panels = OsdKeys.Panel.values();
        OsdKeys.Panel[] withNull = new OsdKeys.Panel[panels.length + 1];
        System.arraycopy(panels, 0, withNull, 0, panels.length);
        withNull[panels.length] = null;
        return withNull;
    }

    private static OsdKeys.Action[] expectedActions(
            OsdKeys.Panel panel, boolean osdVisible,
            OsdKeys.Action[] hidden, OsdKeys.Action[] visible,
            OsdKeys.Action[] standardPanel, OsdKeys.Action[] playInfo,
            OsdKeys.Action[] subtitleAdjust, OsdKeys.Action[] error) {
        OsdKeys.Panel safePanel = panel == null ? OsdKeys.Panel.NONE : panel;
        switch (safePanel) {
            case NONE:
                return osdVisible ? visible : hidden;
            case PLAY_INFO:
                return playInfo;
            case SUBTITLE_ADJUST:
                return subtitleAdjust;
            case ERROR:
                return error;
            default:
                return standardPanel;
        }
    }

    @Test
    public void mediaKeysAlwaysToggleWithoutSeeking() {
        assertEquals(OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_MEDIA_PLAY_PAUSE));
        assertEquals(OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.action(true, OsdKeys.Panel.SETTINGS, OsdKeys.KEY_MEDIA_PLAY_PAUSE));
    }

    @Test
    public void infoPanelCannotLeakDirectionToOsd() {
        assertEquals(OsdKeys.Action.NONE,
                OsdKeys.action(true, OsdKeys.Panel.PLAY_INFO, OsdKeys.KEY_DPAD_DOWN));
        assertEquals(OsdKeys.Action.CLOSE_PANEL,
                OsdKeys.action(true, OsdKeys.Panel.PLAY_INFO, OsdKeys.KEY_INFO));
    }

    @Test
    public void timeoutRemainsFiveSeconds() {
        assertEquals(5000L, OsdKeys.TIMEOUT_MS);
    }
}
