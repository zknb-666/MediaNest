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
import static org.junit.Assert.assertTrue;

public final class HoloThemeResourceTest {
    @Test
    public void finalThemesArePlatformOnlyAndPlayerKeepsVideoLayersUnscaled() throws Exception {
        String styles = source("app/src/main/res/values/styles.xml");
        assertFalse(styles.contains("@style/AppTheme.HoloDark"));
        assertFalse(styles.contains("Holo.Button"));
        assertFalse(styles.contains("?attr/holo"));
        assertTrue(styles.contains("parent=\"@android:style/Theme.Holo\""));
        assertTrue(styles.contains("parent=\"@android:style/Theme.Holo.Light.DarkActionBar\""));
        assertTrue(styles.contains("<style name=\"Native.PlayerTheme\" parent=\"@android:style/Theme.Holo.NoActionBar\">"));

        String player = source("app/src/main/java/com/juying/medianest/ui/PlayerActivity.java");
        assertTrue(player.contains("extends PlatformActivity"));
        int playerTheme = player.indexOf("setTheme(HoloTheme.PLAYER_STYLE);");
        int superCreate = player.indexOf("super.onCreate(savedInstanceState);");
        assertTrue("Player theme must remain set before PlatformActivity.onCreate",
                playerTheme >= 0 && superCreate > playerTheme);
        String themeHook = method(player, "protected void applyContentTheme(");
        assertFalse("Player must keep opting out of the content-page theme",
                themeHook.contains("super.applyContentTheme()") || themeHook.contains("contentStyle()"));

        Document layout = xml("app/src/main/res/layout/activity_player_native.xml");
        assertEquals("FrameLayout", layout.getDocumentElement().getTagName());
        assertEquals("@+id/player_surface", rootChildId(layout, 0));
        assertEquals("@+id/player_subtitle", rootChildId(layout, 1));
        assertEquals("@+id/player_controller_host", rootChildId(layout, 2));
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

    private static String rootChildId(Document layout, int index) {
        NodeList children = layout.getDocumentElement().getChildNodes();
        int elementIndex = 0;
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) {
                if (elementIndex == index) return ((Element) children.item(i)).getAttribute("android:id");
                elementIndex++;
            }
        }
        return null;
    }

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(projectRoot().resolve(path)), StandardCharsets.UTF_8);
    }

    private static Document xml(String path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(projectRoot().resolve(path).toFile());
    }

    private static Path projectRoot() {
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
