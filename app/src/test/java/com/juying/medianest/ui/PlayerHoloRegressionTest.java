package com.juying.medianest.ui;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Executable and source-contract regressions for the Task 15 Holo player panels. */
public final class PlayerHoloRegressionTest {
    @Test
    public void errorActivationRunsBeforeHiddenOsdToggleFallback() throws Exception {
        String executor = method(player(), "private boolean executeOsdAction(");
        int activate = executor.indexOf("action == OsdKeys.Action.ACTIVATE");
        int error = executor.indexOf("currentPanel() == OsdKeys.Panel.ERROR", activate);
        int fallback = executor.indexOf("togglePlay();", activate);
        assertTrue("Error panel must be handled in ACTIVATE", activate >= 0);
        assertTrue("ERROR precedence must precede playback fallback", error > activate && fallback > error);
        assertTrue(executor.contains("focused.performClick();"));
        assertFalse("Error activation must never be CLOSE_PANEL", executor.contains(
                "currentPanel() == OsdKeys.Panel.ERROR) {\n            closeTopPanel();"));
    }

    @Test
    public void subtitleAdjustRoutesRowsAndHorizontalAdjustmentsToCorrectState() throws Exception {
        String player = player();
        String adjust = method(player, "private void stepSubAdjust(");
        assertTrue(adjust.contains("SubtitleAdjustPolicy.step("));
        assertTrue(adjust.contains("subOffsetMs = next.offsetMs;"));
        assertTrue(adjust.contains("subScale = next.scale;"));
        assertTrue(adjust.contains("subYOffset = next.yOffset;"));
        assertTrue(adjust.contains("if (subAdjustKind == ADJ_OFFSET)"));
        assertTrue(adjust.contains("requestSubtitleFrame();"));
        assertTrue(adjust.contains("refreshSubtitleGeometry();"));

        String executor = method(player, "private boolean executeOsdAction(");
        String horizontal = executor.substring(executor.indexOf("action == OsdKeys.Action.FOCUS_LEFT"),
                executor.indexOf("action == OsdKeys.Action.ADJUST_SUBTITLE"));
        assertTrue("Subtitle-adjust Left/Right must not move focus", horizontal.contains(
                "currentPanel() == OsdKeys.Panel.SUBTITLE_ADJUST"));
        assertTrue("Subtitle-adjust Left/Right must adjust the row",
                horizontal.contains("stepSubAdjust(-1);") && horizontal.contains("stepSubAdjust(1);"));
        assertTrue("OK must activate, not close", executor.indexOf("focused.performClick();",
                executor.indexOf("action == OsdKeys.Action.ACTIVATE")) >= 0);
    }

    @Test
    public void subtitleAdjustStateStepsOnlyItsOwnValueAndClamps() {
        SubtitleAdjustPolicy.Values original = new SubtitleAdjustPolicy.Values(500L, 1f, 10);
        SubtitleAdjustPolicy.Values offset = SubtitleAdjustPolicy.step(SubtitleAdjustPolicy.OFFSET, 1, original);
        assertEquals(600L, offset.offsetMs);
        assertEquals(1f, offset.scale, 0f);
        assertEquals(10, offset.yOffset);
        SubtitleAdjustPolicy.Values size = SubtitleAdjustPolicy.step(SubtitleAdjustPolicy.SIZE, -1, original);
        assertEquals(500L, size.offsetMs);
        assertEquals(0.9f, size.scale, 0f);
        assertEquals(10, size.yOffset);
        SubtitleAdjustPolicy.Values position = SubtitleAdjustPolicy.step(SubtitleAdjustPolicy.POSITION, -1, original);
        assertEquals(500L, position.offsetMs);
        assertEquals(1f, position.scale, 0f);
        assertEquals(-14, position.yOffset);

        assertEquals(30000L, SubtitleAdjustPolicy.step(SubtitleAdjustPolicy.OFFSET, 1,
                new SubtitleAdjustPolicy.Values(30000L, 1f, 0)).offsetMs);
        assertEquals(-30000L, SubtitleAdjustPolicy.step(SubtitleAdjustPolicy.OFFSET, -1,
                new SubtitleAdjustPolicy.Values(-30000L, 1f, 0)).offsetMs);
        assertEquals(400, SubtitleAdjustPolicy.step(SubtitleAdjustPolicy.POSITION, 1,
                new SubtitleAdjustPolicy.Values(0L, 1f, 400)).yOffset);
        assertEquals(-400, SubtitleAdjustPolicy.step(SubtitleAdjustPolicy.POSITION, -1,
                new SubtitleAdjustPolicy.Values(0L, 1f, -400)).yOffset);
        assertEquals(0.9f, SubtitleAdjustPolicy.step(SubtitleAdjustPolicy.SIZE, -1,
                new SubtitleAdjustPolicy.Values(0L, 0.9f, 0)).scale, 0f);
        assertEquals(2f, SubtitleAdjustPolicy.step(SubtitleAdjustPolicy.SIZE, 1,
                new SubtitleAdjustPolicy.Values(0L, 2f, 0)).scale, 0f);
    }

    @Test
    public void focusedRowTextUsesThemeAwareSelectorsNotManualDarkColors() throws Exception {
        Document row = xml("app/src/main/res/layout/player_menu_row.xml");
        for (String id : new String[] {"player_row_label", "player_row_detail"}) {
            Element text = named(row, "TextView", id);
            assertNotNull(text);
            assertEquals("@color/holo_text_selector", text.getAttribute("android:textColor"));
            assertEquals("true", text.getAttribute("android:duplicateParentState"));
        }
        Element focused = child(xml("app/src/main/res/color/holo_text_selector.xml"), "item");
        assertEquals("true", focused.getAttribute("android:state_focused"));
        assertEquals("?attr/holoFocused", focused.getAttribute("android:color"));
        assertEquals("?attr/holoDisabled", child(
                xml("app/src/main/res/color/holo_text_selector.xml"), "item",
                "android:state_enabled", "false").getAttribute("android:color"));
        assertFalse(player().contains("R.color.osd_on_light"));
        assertFalse(player().contains("hasFocus ? 0xFF101114"));
    }

    @Test
    public void programmaticRowTextInheritsFocusedParentState() throws Exception {
        String player = player();
        assertRowStateBinding(player, "private void buildSettingsPanel()",
                "HoloWidgets.inheritParentState(icon, label);");
        assertRowStateBinding(player, "private void showTrailerDialog(",
                "HoloWidgets.inheritParentState(remainLeft, remainRight);");
        assertRowStateBinding(player, "private void showSearchSubtitleDialog()",
                "HoloWidgets.inheritParentState(langLabel, arrow);");
        assertRowStateBinding(player, "private void showLanguagePopup(",
                "HoloWidgets.inheritParentState(check, label);");
        assertRowStateBinding(player, "private View searchResultRow(",
                "HoloWidgets.inheritParentState(column, tail, name, detail, icon);");
        assertRowStateBinding(player, "private View nasRow(",
                "HoloWidgets.inheritParentState(dirIcon, name);");
        String widgets = source("app/src/main/java/com/juying/medianest/ui/HoloWidgets.java");
        assertTrue(method(widgets, "public static void inheritParentState(")
                .contains("view.setDuplicateParentStateEnabled(true);"));
    }

    @Test
    public void subtitlePositionHintMatchesLeftRightAdjustmentRuling() throws Exception {
        String panel = method(player(), "private void buildSubArrowPanel(");
        assertTrue(panel.contains("\"按左右调整时间偏移\""));
        assertTrue(panel.contains("\"按左右调整字幕位置\""));
        assertFalse(panel.contains("按上下调整字幕位置"));
    }

    @Test
    public void activePlayerLayoutInflatesHoloErrorAndPlayInfoButtons() throws Exception {
        String player = player();
        assertTrue(player.contains("setContentView(R.layout.activity_player_holo);"));
        assertFalse(player.contains("setContentView(R.layout.activity_player);"));
        Document layout = xml("app/src/main/res/layout/activity_player_holo.xml");
        for (String id : new String[] {"play_info_close", "tv_retry", "tv_exit"}) {
            Element button = named(layout, "Button", id);
            assertNotNull(id, button);
            assertEquals("@style/Holo.Button", button.getAttribute("style"));
            assertFalse(button.getAttribute("android:background").contains("play_info_close_bg"));
        }
        Element error = named(layout, "LinearLayout", "play_error_view");
        assertNotNull(error);
        assertEquals("@color/holo_player_background", error.getAttribute("android:background"));
        Document styles = xml("app/src/main/res/values/styles.xml");
        assertItem(named(styles, "style", "Holo.Button"), "android:background", "?attr/holoButtonBackground");
        assertEquals("true", child(xml("app/src/main/res/drawable/holo_button_selector.xml"),
                "item", "android:state_focused", "true").getAttribute("android:state_focused"));
    }

    @Test
    public void subtitleAdjustPolicyKeepsUpDownFocusAndOkActivation() {
        assertEquals(OsdKeys.Action.FOCUS_UP, OsdKeys.action(true,
                OsdKeys.Panel.SUBTITLE_ADJUST, OsdKeys.KEY_DPAD_UP));
        assertEquals(OsdKeys.Action.FOCUS_DOWN, OsdKeys.action(true,
                OsdKeys.Panel.SUBTITLE_ADJUST, OsdKeys.KEY_DPAD_DOWN));
        assertEquals(OsdKeys.Action.ADJUST_SUBTITLE, OsdKeys.action(true,
                OsdKeys.Panel.SUBTITLE_ADJUST, OsdKeys.KEY_DPAD_LEFT));
        assertEquals(OsdKeys.Action.ADJUST_SUBTITLE, OsdKeys.action(true,
                OsdKeys.Panel.SUBTITLE_ADJUST, OsdKeys.KEY_DPAD_RIGHT));
        assertEquals(OsdKeys.Action.ACTIVATE, OsdKeys.action(true,
                OsdKeys.Panel.SUBTITLE_ADJUST, OsdKeys.KEY_DPAD_CENTER));
        assertEquals(OsdKeys.Action.ACTIVATE, OsdKeys.action(false,
                OsdKeys.Panel.ERROR, OsdKeys.KEY_DPAD_CENTER));
    }

    private static void assertRowStateBinding(String source, String signature, String binding) {
        assertTrue(signature + " must bind child state to the focused row",
                method(source, signature).contains(binding));
    }

    private static String player() throws Exception {
        return source("app/src/main/java/com/juying/medianest/ui/PlayerActivity.java");
    }

    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(signature, start >= 0);
        int body = source.indexOf('{', start);
        int depth = 0;
        for (int i = body; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') depth++;
            if (c == '}' && --depth == 0) return source.substring(start, i + 1);
        }
        throw new AssertionError("Unterminated method: " + signature);
    }

    private static Element child(Document document, String tag) {
        Element element = (Element) document.getElementsByTagName(tag).item(0);
        assertNotNull(element);
        return element;
    }

    private static Element child(Document document, String tag, String attribute, String value) {
        NodeList items = document.getElementsByTagName(tag);
        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);
            if (value.equals(item.getAttribute(attribute))) return item;
        }
        throw new AssertionError("Missing " + tag + " with " + attribute + "=" + value);
    }

    private static Element named(Document document, String tag, String name) {
        NodeList elements = document.getElementsByTagName(tag);
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (name.equals(element.getAttribute("android:id").replace("@+id/", ""))
                    || name.equals(element.getAttribute("name"))) return element;
        }
        return null;
    }

    private static void assertItem(Element parent, String name, String expected) {
        assertNotNull(parent);
        NodeList items = parent.getElementsByTagName("item");
        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);
            if (name.equals(item.getAttribute("name"))) {
                assertEquals(expected, item.getTextContent());
                return;
            }
        }
        throw new AssertionError("Missing item: " + name);
    }

    private static Document xml(String path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(root().resolve(path).toFile());
    }

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(root().resolve(path)), StandardCharsets.UTF_8);
    }

    private static Path root() {
        Path path = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (path != null && !Files.exists(path.resolve("settings.gradle"))) path = path.getParent();
        if (path == null) throw new AssertionError("settings.gradle not found");
        return path;
    }
}
