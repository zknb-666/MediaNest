package com.juying.medianest.ui;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public final class HoloThemeResourceTest {
    @Test
    public void playerActivityUsesDarkFullscreenNoActionBarTheme() throws Exception {
        Path root = projectRoot();
        Document manifest = xml(root.resolve("app/src/main/AndroidManifest.xml"));
        Element player = null;
        NodeList activities = manifest.getElementsByTagName("activity");
        for (int i = 0; i < activities.getLength(); i++) {
            Element activity = (Element) activities.item(i);
            if ("com.juying.medianest.ui.PlayerActivity".equals(activity.getAttribute("android:name"))) {
                player = activity;
                break;
            }
        }
        assertNotNull("PlayerActivity manifest entry", player);
        assertEquals("@style/AppTheme.HoloDark", player.getAttribute("android:theme"));

        Document styles = xml(root.resolve("app/src/main/res/values/styles.xml"));
        Element theme = namedElement(styles, "style", "PlayerTheme");
        assertNotNull("PlayerTheme", theme);
        assertEquals("@android:style/Theme.Holo.NoActionBar", theme.getAttribute("parent"));
        assertItem(theme, "android:windowFullscreen", "true");
        assertItem(theme, "android:windowNoTitle", "true");
        assertItem(theme, "android:windowActionBar", "false");
        assertItem(theme, "android:windowBackground", "@color/holo_player_background");
        assertItem(theme, "android:colorBackground", "@color/holo_player_background");
        assertItem(theme, "holoText", "@color/holo_text");
    }

    @Test
    public void playerKeepsVideoAndSubtitlesOutsideScaledCanvas() throws Exception {
        Document layout = xml(projectRoot()
                .resolve("app/src/main/res/layout/activity_player_holo.xml"));
        Element root = layout.getDocumentElement();
        assertEquals("FrameLayout", root.getTagName());
        java.util.List<Element> layers = new java.util.ArrayList<Element>();
        NodeList layerNodes = root.getChildNodes();
        for (int i = 0; i < layerNodes.getLength(); i++) {
            if (layerNodes.item(i) instanceof Element) {
                layers.add((Element) layerNodes.item(i));
            }
        }
        assertEquals("Surface, subtitle and canvas are the only root layers", 3, layers.size());
        assertEquals("@+id/player_surface", layers.get(0).getAttribute("android:id"));
        assertEquals("@+id/player_subtitle", layers.get(1).getAttribute("android:id"));
        Element canvas = layers.get(2);
        assertEquals("com.juying.medianest.ui.DesignCanvasLayout", canvas.getTagName());
        assertEquals("@+id/player_design_canvas", canvas.getAttribute("android:id"));

        NodeList overlays = canvas.getChildNodes();
        for (int i = 0; i < overlays.getLength(); i++) {
            if (!(overlays.item(i) instanceof Element)) {
                continue;
            }
            String id = ((Element) overlays.item(i)).getAttribute("android:id");
            assertFalse("OSD layer must be inside the canvas: " + id,
                    "@+id/player_surface".equals(id) || "@+id/player_subtitle".equals(id));
        }
        Element panel = null;
        NodeList elements = layout.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if ("@+id/osd_panel".equals(element.getAttribute("android:id"))) {
                panel = element;
            }
        }
        assertNotNull("Bottom OSD panel", panel);
        assertEquals("@dimen/player_osd_h", panel.getAttribute("android:layout_height"));
        assertEquals("bottom", panel.getAttribute("android:layout_gravity"));
    }

    @Test
    public void playerTabPanelKeepsOverlayFrameLayoutGeometry() throws Exception {
        Document layout = xml(projectRoot()
                .resolve("app/src/main/res/layout/activity_player_holo.xml"));
        Element content = byId(layout, "@+id/osd_tab_content");
        assertNotNull("Tab content overlay", content);
        assertEquals("FrameLayout", content.getTagName());
        assertEquals("@+id/player_design_canvas", idOf(content.getParentNode()));
        assertEquals("1920px", content.getAttribute("android:layout_width"));
        assertEquals("444px", content.getAttribute("android:layout_height"));
        assertEquals("399px", content.getAttribute("android:layout_marginTop"));
        assertFalse("Tab overlay must not inherit LinearLayout-only padding",
                content.hasAttribute("android:padding"));

        Element list = byId(layout, "@+id/osd_tab_list");
        assertEquals(content, list.getParentNode());
        assertEquals("1150px", list.getAttribute("android:layout_width"));
        assertEquals("444px", list.getAttribute("android:layout_height"));
        assertEquals("385px", list.getAttribute("android:layout_marginLeft"));
        Element subtitle = byId(layout, "@+id/osd_sub_left");
        assertEquals(content, subtitle.getParentNode());
        assertEquals("@dimen/content_gap_large", subtitle.getAttribute("android:layout_marginLeft"));
        assertEquals("40px", subtitle.getAttribute("android:layout_marginTop"));
        for (String id : new String[] {"@+id/osd_set_left_clip", "@+id/osd_set_right_clip"}) {
            assertEquals("Settings columns overlap the tab list", "FrameLayout",
                    byId(layout, id).getTagName());
        }
    }

    @Test
    public void episodePaginationButtonsStayInsideOverlayWithoutOverlap() throws Exception {
        Document layout = xml(projectRoot()
                .resolve("app/src/main/res/layout/activity_player_holo.xml"));
        Element overlay = byId(layout, "@+id/osd_tab_content");
        Element prev = byId(layout, "@+id/osd_ep_prev");
        Element next = byId(layout, "@+id/osd_ep_next");
        assertNotNull(prev);
        assertNotNull(next);

        Element row = (Element) prev.getParentNode();
        assertEquals("Pagination buttons share a horizontal row", "LinearLayout", row.getTagName());
        assertEquals(overlay, row.getParentNode());
        assertEquals(next.getParentNode(), row);
        assertEquals("horizontal", row.getAttribute("android:orientation"));
        assertEquals("wrap_content", row.getAttribute("android:layout_width"));
        assertEquals("wrap_content", row.getAttribute("android:layout_height"));
        assertEquals("top|end", row.getAttribute("android:layout_gravity"));
        assertEquals("42px", row.getAttribute("android:layout_marginRight"));
        assertEquals("36px", row.getAttribute("android:layout_marginTop"));

        int overlayWidth = 1920;
        int overlayHeight = 444;
        int rowRight = overlayWidth - px(row, "android:layout_marginRight");
        int rowWidth = px(prev, "android:layout_width")
                + px(next, "android:layout_marginLeft") + px(next, "android:layout_width");
        int prevLeft = rowRight - rowWidth;
        int prevRight = prevLeft + px(prev, "android:layout_width");
        int nextLeft = prevRight + px(next, "android:layout_marginLeft");
        int nextRight = nextLeft + px(next, "android:layout_width");
        int rowTop = px(row, "android:layout_marginTop");
        int rowBottom = rowTop + px(prev, "android:layout_height");

        assertTrue("Previous button must start inside the overlay", prevLeft >= 0);
        assertTrue("Pagination buttons must not overlap", prevRight <= nextLeft);
        assertTrue("Next button must end inside the 1920px overlay", nextRight <= overlayWidth);
        assertEquals("Next button aligns to the 42px end inset", 1878, nextRight);
        assertTrue("Pagination row must end inside the overlay", rowBottom <= overlayHeight);
    }

    @Test
    public void subtitleAdjustPanelUsesFullOverlayFrameLayout() throws Exception {
        Document layout = xml(projectRoot()
                .resolve("app/src/main/res/layout/activity_player_holo.xml"));
        Element overlay = byId(layout, "@+id/sub_adjust_overlay");
        assertNotNull("Subtitle adjustment overlay", overlay);
        assertEquals("FrameLayout", overlay.getTagName());
        assertEquals("@+id/player_design_canvas", idOf(overlay.getParentNode()));
        assertEquals("match_parent", overlay.getAttribute("android:layout_width"));
        assertEquals("match_parent", overlay.getAttribute("android:layout_height"));
        Element panel = byId(layout, "@+id/sub_adjust_panel");
        assertEquals(overlay, panel.getParentNode());
        assertEquals("bottom|end", panel.getAttribute("android:layout_gravity"));
        assertEquals("40px", panel.getAttribute("android:layout_marginRight"));
        assertEquals("40px", panel.getAttribute("android:layout_marginBottom"));
    }

    @Test
    public void rebuildingAndShowingTabsRestoreModeAwareMetadata() throws Exception {
        String source = source();
        String rebuild = method(source, "private void rebuildTabList()");
        assertFalse("Rebuilding must not permanently hide compact metadata",
                rebuild.contains("setOsdMetaVisible(false)"));
        assertTrue("Showing OSD must reapply VOD/live metadata visibility",
                method(source, "private void showOsd()").contains("applyOsdMode();"));
        String mode = method(source, "private void applyOsdMode()");
        assertTrue(mode.contains("osdMeta.setVisibility(vod ? View.VISIBLE : View.GONE);"));
        assertTrue(mode.contains("progressBox.setVisibility(vod ? View.VISIBLE : View.GONE);"));
        assertTrue(mode.contains("playerTime.setVisibility(vod ? View.VISIBLE : View.GONE);"));
    }

    @Test
    public void playPauseIconTracksEngineStateOutsideToggle() throws Exception {
        String source = source();
        String sync = method(source, "private void syncPlayPauseButton()");
        assertTrue(sync.contains("player.isPlaying()"));
        assertTrue(sync.contains("android.R.drawable.ic_media_pause"));
        assertTrue(sync.contains("android.R.drawable.ic_media_play"));
        assertTrue(method(source, "private void bindPlayerChrome()")
                .contains("syncPlayPauseButton();"));
        String prepared = source.substring(source.indexOf("public void onEnginePrepared()"),
                source.indexOf("public void onEngineSeekComplete()"));
        assertTrue("Prepared state must refresh the icon", prepared.contains("syncPlayPauseButton();"));
        assertTrue(method(source, "protected void onResume()").contains("syncPlayPauseButton();"));
        String toggle = method(source, "private void togglePlay()");
        assertTrue(toggle.contains("syncPlayPauseButton();"));
    }

    @Test
    public void disabledTabStateTakesPrecedenceOverFocusAndSelection() throws Exception {
        Document selector = xml(projectRoot()
                .resolve("app/src/main/res/drawable/holo_actionbar_tab_selector.xml"));
        NodeList items = selector.getElementsByTagName("item");
        assertTrue("Selector needs state branches", items.getLength() >= 4);

        Element disabled = (Element) items.item(0);
        assertEquals("false", disabled.getAttribute("android:state_enabled"));
        assertEquals("@color/holo_disabled", disabled.getAttribute("android:drawable"));
        assertEquals("", disabled.getAttribute("android:state_focused"));
        assertEquals("", disabled.getAttribute("android:state_selected"));

        for (boolean selected : new boolean[] {false, true}) {
            for (boolean focused : new boolean[] {false, true}) {
                for (boolean pressed : new boolean[] {false, true}) {
                    assertEquals("Disabled tab matched a later state: selected=" + selected
                                    + ", focused=" + focused + ", pressed=" + pressed,
                            0, firstMatchingItem(items, false, selected, focused, pressed));
                }
            }
        }
        assertTrue("Enabled default tab must not match the disabled branch",
                firstMatchingItem(items, true, false, false, false) > 0);
    }

    @Test
    public void focusUsesDedicatedColorIndependentOfSelection() throws Exception {
        Path root = projectRoot();
        Document attrs = xml(root.resolve("app/src/main/res/values/attrs.xml"));
        Element focusedAttr = namedElement(attrs, "attr", "holoFocused");
        assertNotNull("holoFocused theme attribute", focusedAttr);
        assertEquals("color", focusedAttr.getAttribute("format"));

        Document colors = xml(root.resolve("app/src/main/res/values/colors.xml"));
        Element focusedColor = namedElement(colors, "color", "holo_focused");
        assertNotNull("holo_focused color", focusedColor);
        String focusedValue = focusedColor.getTextContent();
        assertFalse("Focus and selection colors must stay distinct",
                focusedValue.equals(namedElement(colors, "color", "holo_selected").getTextContent()));
        assertFalse("Focus and accent colors must stay distinct",
                focusedValue.equals(namedElement(colors, "color", "holo_accent").getTextContent()));

        Document styles = xml(root.resolve("app/src/main/res/values/styles.xml"));
        for (String themeName : new String[] {"AppTheme.HoloDark", "AppTheme.HoloLight", "PlayerTheme"}) {
            Element theme = namedElement(styles, "style", themeName);
            assertNotNull(themeName, theme);
            assertItem(theme, "holoFocused", "@color/holo_focused");
        }

        Document selector = xml(root.resolve("app/src/main/res/drawable/holo_actionbar_tab_selector.xml"));
        NodeList items = selector.getElementsByTagName("item");
        int focusedIndex = firstMatchingItem(items, true, false, true, false);
        int selectedIndex = firstMatchingItem(items, true, true, false, false);
        assertTrue("Enabled focused tab has no matching state", focusedIndex >= 0);
        assertTrue("Enabled selected tab has no matching state", selectedIndex >= 0);
        Element focused = (Element) items.item(focusedIndex);
        Element selected = (Element) items.item(selectedIndex);
        assertEquals("@color/holo_focused", focused.getAttribute("android:drawable"));
        assertEquals("@color/holo_accent", selected.getAttribute("android:drawable"));
    }

    private static int px(Element element, String attribute) {
        String value = element.getAttribute(attribute);
        assertTrue(attribute + " must be a fixed pixel size: " + value, value.endsWith("px"));
        return Integer.parseInt(value.substring(0, value.length() - 2));
    }

    private static Element byId(Document document, String id) {
        NodeList elements = document.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (id.equals(element.getAttribute("android:id"))) {
                return element;
            }
        }
        return null;
    }

    private static String idOf(org.w3c.dom.Node node) {
        return node instanceof Element ? ((Element) node).getAttribute("android:id") : "";
    }

    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(signature, start >= 0);
        int body = source.indexOf('{', start);
        assertTrue(signature + " body", body >= 0);
        int depth = 0;
        for (int i = body; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        throw new AssertionError(signature + " is not closed");
    }

    private static String source() throws Exception {
        return new String(Files.readAllBytes(projectRoot()
                .resolve("app/src/main/java/com/juying/medianest/ui/PlayerActivity.java")),
                java.nio.charset.StandardCharsets.UTF_8);
    }

    private static int firstMatchingItem(NodeList items, boolean enabled,
                                         boolean selected, boolean focused, boolean pressed) {
        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);
            if (matches(item, "state_enabled", enabled)
                    && matches(item, "state_selected", selected)
                    && matches(item, "state_focused", focused)
                    && matches(item, "state_pressed", pressed)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean matches(Element item, String state, boolean value) {
        String expected = item.getAttribute("android:" + state);
        return expected.isEmpty() || Boolean.parseBoolean(expected) == value;
    }

    private static Element namedElement(Document document, String tag, String name) {
        NodeList elements = document.getElementsByTagName(tag);
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (name.equals(element.getAttribute("name"))) {
                return element;
            }
        }
        return null;
    }

    private static void assertItem(Element parent, String name, String expected) {
        NodeList items = parent.getElementsByTagName("item");
        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);
            if (name.equals(item.getAttribute("name"))) {
                assertEquals(name, expected, item.getTextContent());
                return;
            }
        }
        throw new AssertionError("Missing theme item: " + name);
    }

    private static Document xml(Path path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(path.toFile());
    }

    private static Path projectRoot() throws Exception {
        Path root = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.exists(root.resolve("settings.gradle"))) {
            root = root.getParent();
        }
        if (root == null) {
            throw new AssertionError("settings.gradle not found");
        }
        return root;
    }
}
