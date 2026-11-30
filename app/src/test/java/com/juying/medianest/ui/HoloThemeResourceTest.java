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
        assertEquals("@style/PlayerTheme", player.getAttribute("android:theme"));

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
