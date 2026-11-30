package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.xml.parsers.DocumentBuilderFactory;

/** Repeatable JVM checks for Task 12 contracts; device-only rendering is documented separately. */
public final class Task12RegressionTest {
    @Test
    public void splashAlwaysUsesDarkFullscreenThemeAtLaunchAndRuntime() throws Exception {
        Document manifest = xml("app/src/main/AndroidManifest.xml");
        Element bootstrap = activity(manifest, "com.juying.medianest.ui.BootstrapActivity");
        assertNotNull("Bootstrap manifest entry", bootstrap);
        assertEquals("@style/Holo.Bootstrap", bootstrap.getAttribute("android:theme"));

        Document styles = xml("app/src/main/res/values/styles.xml");
        Element theme = named(styles, "style", "Holo.Bootstrap");
        assertNotNull("Dedicated splash theme", theme);
        assertEquals("@style/AppTheme.HoloDark", theme.getAttribute("parent"));
        assertItem(theme, "android:windowFullscreen", "true");
        assertItem(theme, "android:windowNoTitle", "true");
        assertItem(theme, "android:windowActionBar", "false");
        assertItem(theme, "android:windowBackground", "@color/holo_background");
        assertItem(theme, "android:colorBackground", "@color/holo_background");
        assertItem(theme, "holoText", "@color/holo_text");
        assertItem(theme, "holoTextSecondary", "@color/holo_text_secondary");

        String source = source("app/src/main/java/com/juying/medianest/ui/BootstrapActivity.java");
        String themeOverride = method(source, "protected int contentStyle()");
        assertTrue("Splash must ignore ThemePrefs", themeOverride.contains("return R.style.Holo_Bootstrap;"));
        assertFalse(themeOverride.contains("ThemePrefs"));
        assertTrue(method(source, "protected boolean usesActionBar()").contains("return false;"));
    }

    @Test
    public void splashRetainsProbingAndMinimumDisplayRouting() throws Exception {
        String source = source("app/src/main/java/com/juying/medianest/ui/BootstrapActivity.java");
        assertTrue(source.contains("PROBE_TIMEOUT_MS = 5000L"));
        assertTrue(source.contains("DeviceProbe.fallback()"));
        assertTrue(source.contains("DeviceProbe.probe(BootstrapActivity.this)"));
        assertTrue(source.contains("probeFinished.compareAndSet(false, true)"));
        assertTrue(source.contains("store.save(bundle);"));
        String next = method(source, "private void goNext(");
        assertTrue(next.contains("Math.max(0, 600 - shown)"));
        assertTrue(next.contains("ready ? MainActivity.class : OfficialScanDeviceActivity.class"));
    }

    @Test
    public void themeSelectionSavesLocallyThenRestartsWithoutServerSync() throws Exception {
        String settings = source("app/src/main/java/com/juying/medianest/ui/OfficialSettingsActivity.java");
        String appearance = method(settings, "private View buildAppearancePanel()");
        String themePanel = appearance.substring(appearance.indexOf("final RadioGroup themes"),
                appearance.indexOf("panel.addView(heading(\"卡片样式\")"));
        assertTrue(themePanel.contains("dark.setId(R.id.theme_dark);"));
        assertTrue(themePanel.contains("light.setId(R.id.theme_light);"));
        assertTrue(themePanel.contains("themes.check(ThemePrefs.get(this) == ThemeChoice.DARK"
                + " ? R.id.theme_dark : R.id.theme_light);"));

        int save = themePanel.indexOf("ThemePrefs.set(");
        int restart = themePanel.indexOf("HoloTheme.restart(");
        assertTrue("Theme must be saved before restart", save >= 0 && restart > save);
        assertTrue(themePanel.contains("R.string.theme_restart_required"));
        assertFalse("Programmatic initialization must not restart",
                themePanel.substring(0, themePanel.indexOf("setOnCheckedChangeListener"))
                        .contains("HoloTheme.restart("));

        for (String signature : new String[] {
                "private void syncFromServer()", "private void syncLanguageToServer()",
                "private void syncListSettingToServer()", "private void applyServerPrefs("}) {
            assertFalse(signature + " must not touch ThemePrefs",
                    method(settings, signature).contains("ThemePrefs"));
        }
    }

    @Test
    public void serverRefreshCannotOverwriteUserTouchedPreferences() throws Exception {
        String settings = source("app/src/main/java/com/juying/medianest/ui/OfficialSettingsActivity.java");
        String apply = method(settings, "private void applyServerPrefs(");
        for (String key : new String[] {"KEY_SUBTITLE_LANG", "KEY_AUDIO_LANG"}) {
            assertTrue("Late language response must respect " + key,
                    apply.contains("!userTouched.contains(" + key + ")"));
        }
        assertTrue(apply.contains("applyToggle(KEY_SCORE,"));
        assertTrue(apply.contains("applyToggle(KEY_RESOLUTION,"));
        assertTrue(apply.contains("applyToggle(KEY_WATCHED,"));
        String toggle = method(settings, "private boolean applyToggle(");
        assertTrue(toggle.contains("userTouched.contains(key)"));
        String refresh = method(settings, "private void refreshCheckRows(");
        int guardOn = refresh.indexOf("updatingFromServer = true;");
        int check = refresh.indexOf("group.check(");
        int guardOff = refresh.indexOf("updatingFromServer = false;");
        assertTrue("Programmatic radio update needs a sync guard", guardOn >= 0
                && check > guardOn && guardOff > check);
        String row = method(settings, "private void addSwitchRow(");
        assertTrue(row.contains("userTouched.add(key);"));
        assertTrue(row.contains("syncListSettingToServer();"));
    }

    @Test
    public void auxiliaryPagesKeepTheirLayoutIdsNavigationAndActionBarContracts() throws Exception {
        for (String layout : new String[] {"activity_more_holo.xml", "activity_about_holo.xml"}) {
            Document document = xml("app/src/main/res/layout/" + layout);
            assertEquals("com.juying.medianest.ui.DesignCanvasLayout",
                    document.getDocumentElement().getTagName());
        }
        for (String id : new String[] {"more_settings", "more_update", "more_about", "more_version",
                "about_scroll", "about_intro", "about_version"}) {
            Document layout = xml("app/src/main/res/layout/activity_"
                    + (id.startsWith("more_") ? "more" : "about") + "_holo.xml");
            assertTrue("Missing layout ID " + id, hasId(layout, "@+id/" + id));
        }

        String more = source("app/src/main/java/com/juying/medianest/ui/OfficialMoreActivity.java");
        assertTrue(more.contains("setContentView(R.layout.activity_more_holo);"));
        assertTrue(more.contains("OfficialSettingsActivity.class"));
        assertTrue(more.contains("AboutActivity.class"));
        assertTrue(more.contains("BuildConfig.VERSION_NAME"));
        String about = source("app/src/main/java/com/juying/medianest/ui/AboutActivity.java");
        assertTrue(about.contains("setContentView(R.layout.activity_about_holo);"));
        assertTrue(about.contains("findViewById(R.id.about_scroll)"));
        assertTrue(about.contains("setNextFocusUpId(android.R.id.home)"));
        assertTrue(about.contains("dispatchKeyEvent("));
        assertTrue(about.contains("KeyEvent.KEYCODE_DPAD_UP"));
        assertTrue(about.contains("focused.getId() == R.id.about_scroll"));
        assertTrue(about.contains("findViewById(android.R.id.home)"));
        assertTrue(about.contains("home.requestFocus()"));
        assertTrue(about.contains("intro.setText(INTRO);"));
        assertTrue(about.contains("version.setText("));
        for (String activity : new String[] {more, about}) {
            String create = method(activity, "protected void onCreate(");
            assertTrue(create.contains("enableActionBar(true);"));
            assertTrue(create.contains("installActionBarInset();"));
            assertTrue(method(activity, "public boolean onOptionsItemSelected(")
                    .contains("item.getItemId() == android.R.id.home"));
        }
    }

    private static boolean hasId(Document document, String id) {
        NodeList elements = document.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            if (id.equals(((Element) elements.item(i)).getAttribute("android:id"))) {
                return true;
            }
        }
        return false;
    }

    private static Element activity(Document manifest, String name) {
        NodeList activities = manifest.getElementsByTagName("activity");
        for (int i = 0; i < activities.getLength(); i++) {
            Element activity = (Element) activities.item(i);
            if (name.equals(activity.getAttribute("android:name"))) {
                return activity;
            }
        }
        return null;
    }

    private static Element named(Document document, String tag, String name) {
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

    private static Document xml(String path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(projectRoot().resolve(path).toFile());
    }

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(projectRoot().resolve(path)), StandardCharsets.UTF_8);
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
