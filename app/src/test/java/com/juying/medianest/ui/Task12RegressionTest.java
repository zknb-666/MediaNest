package com.juying.medianest.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.xml.parsers.DocumentBuilderFactory;

/** Repeatable JVM checks for Task 12 contracts; device-only rendering is documented separately. */
public final class Task12RegressionTest {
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
    public void settingsUsePlatformPreferencesAndRestartForTheme() throws Exception {
        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/OfficialSettingsActivity.java"));
        assertTrue(source.contains("extends PreferenceActivity"));
        assertTrue(source.contains("addPreferencesFromResource(R.xml.preferences);"));
        String create = method(source, "protected void onCreate(");
        assertTrue(create.contains("setDisplayHomeAsUpEnabled(true);"));
        assertTrue(create.contains("setHomeButtonEnabled(true);"));
        assertTrue(source.contains("ThemePrefs.set(OfficialSettingsActivity.this,"));
        int themeSave = source.indexOf("ThemePrefs.set(OfficialSettingsActivity.this,");
        int themeRestart = source.indexOf("HoloTheme.restart(OfficialSettingsActivity.this);");
        assertTrue("Theme must be saved before restart", themeSave >= 0 && themeRestart > themeSave);
        String initialBinding = create.substring(0, create.indexOf("theme.setOnPreferenceChangeListener("));
        assertFalse("Initial theme binding must not restart", initialBinding.contains("HoloTheme.restart"));
        assertFalse(source.contains("DesignCanvasLayout"));
        assertFalse(source.contains("HoloWidgets"));

        Document xml = xml(projectRoot().resolve("app/src/main/res/xml/preferences.xml"));
        assertNotNull(xml.getElementsByTagName("PreferenceScreen").item(0));
        assertTrue(xml.getElementsByTagName("ListPreference").getLength() >= 3);
        assertTrue(xml.getElementsByTagName("CheckBoxPreference").getLength() >= 3);
        String preferences = source(projectRoot().resolve("app/src/main/res/xml/preferences.xml"));
        assertTrue(preferences.contains("android:key=\"check_update\""));
        assertTrue(preferences.contains("android:key=\"about\""));
        assertTrue(create.contains("findPreference(\"check_update\")"));
        assertTrue(create.contains("findPreference(\"about\")"));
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
        String bindToggle = method(settings, "private void bindToggle(");
        assertTrue(bindToggle.contains("if (updatingFromServer) return true;"));
        assertTrue(bindToggle.contains("userTouched.add(key);"));
        assertTrue(bindToggle.contains("syncListSettingToServer();"));
        for (String signature : new String[] {
                "private void syncFromServer()", "private void syncLanguageToServer()",
                "private void syncListSettingToServer()", "private void applyServerPrefs("}) {
            assertFalse(signature + " must not touch ThemePrefs",
                    method(settings, signature).contains("ThemePrefs"));
        }
    }

    @Test
    public void auxiliaryPagesUseNativeLayoutsAndManifestDoesNotForceDarkContent() throws Exception {
        for (String name : new String[] {"AboutActivity", "BootstrapActivity"}) {
            String source = source(projectRoot().resolve(
                    "app/src/main/java/com/juying/medianest/ui/" + name + ".java"));
            assertTrue(name, source.contains("extends PlatformActivity"));
            assertFalse(name, source.contains("installActionBarInset"));
        }
        String bootstrap = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/BootstrapActivity.java"));
        assertTrue(bootstrap.contains("protected int contentStyle()"));
        assertTrue(bootstrap.contains("return HoloTheme.BOOTSTRAP_STYLE;"));
        assertTrue(bootstrap.contains("protected boolean usesActionBar()"));
        assertTrue(bootstrap.contains("return false;"));
        assertTrue(bootstrap.contains("protected void applyContentTheme()"));
        String styles = source(projectRoot().resolve("app/src/main/res/values/styles.xml"));
        int bootstrapStart = styles.indexOf("<style name=\"Native.Bootstrap\"");
        assertTrue(bootstrapStart >= 0);
        String bootstrapStyle = styles.substring(bootstrapStart);
        assertTrue(bootstrapStyle.contains("<item name=\"android:windowFullscreen\">true</item>"));
        assertTrue(bootstrapStyle.contains("<item name=\"android:windowActionBar\">false</item>"));
        assertTrue(bootstrapStyle.contains("<item name=\"android:windowBackground\">@android:color/black</item>"));
        String manifest = source(projectRoot().resolve("app/src/main/AndroidManifest.xml"));
        assertFalse(manifest.contains("android:theme=\"@style/AppTheme.HoloDark\""));
        assertTrue(manifest.contains("android:theme=\"@style/Native.Bootstrap\""));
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
        return xml(projectRoot().resolve(path));
    }

    private static Document xml(Path path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(path.toFile());
    }

    private static String source(String path) throws Exception {
        return source(projectRoot().resolve(path));
    }

    private static String source(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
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
