package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class NativeThemeResourceTest {
    @Test
    public void nativeThemesInheritOnlyPlatformHoloAndExplicitlyDisableActionBarOverlay() throws Exception {
        String styles = read("app/src/main/res/values/styles.xml");
        assertTrue(styles.contains("<style name=\"AppTheme.NativeDark\" parent=\"@android:style/Theme.Holo\">"));
        assertTrue(styles.contains("<style name=\"AppTheme.NativeLight\" parent=\"@android:style/Theme.Holo.Light.DarkActionBar\">"));
        assertTrue(styles.contains("<style name=\"Native.PlayerTheme\" parent=\"@android:style/Theme.Holo.NoActionBar\">"));
        assertTrue(styles.contains("<style name=\"Native.Bootstrap\" parent=\"@android:style/Theme.Holo.NoActionBar\">"));
        int darkStart = styles.indexOf("<style name=\"AppTheme.NativeDark\"");
        int lightStart = styles.indexOf("<style name=\"AppTheme.NativeLight\"");
        int playerStart = styles.indexOf("<style name=\"Native.PlayerTheme\"");
        assertTrue(darkStart >= 0 && lightStart > darkStart && playerStart > lightStart);
        String overlayFalse = "<item name=\"android:windowActionBarOverlay\">false</item>";
        assertTrue(styles.substring(darkStart, lightStart).contains(overlayFalse));
        assertTrue(styles.substring(lightStart, playerStart).contains(overlayFalse));
        assertFalse(styles.substring(darkStart, lightStart).contains("android:windowActionBarOverlay\">true"));
        assertFalse(styles.substring(lightStart, playerStart).contains("android:windowActionBarOverlay\">true"));
    }

    @Test
    public void task3BaseKeepsLegacyPlayerThemeUntilTask12() throws Exception {
        String source = read("app/src/main/java/com/juying/medianest/ui/HoloTheme.java");
        assertTrue(source.contains("PLAYER_STYLE = R.style.PlayerTheme;"));
        assertFalse(source.contains("PLAYER_STYLE = R.style.Native_PlayerTheme;"));
    }

    @Test
    public void platformActivityNeverWrapsContentView() throws Exception {
        String source = read("app/src/main/java/com/juying/medianest/ui/PlatformActivity.java");
        assertTrue(source.contains("extends Activity"));
        assertFalse(source.contains("setContentView"));
        assertFalse(source.contains("DesignCanvasLayout"));
        assertFalse(source.contains("UiScale"));
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(root().resolve(path)), StandardCharsets.UTF_8);
    }

    private static Path root() {
        Path path = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (path != null && !Files.exists(path.resolve("settings.gradle"))) path = path.getParent();
        if (path == null) throw new AssertionError("settings.gradle not found");
        return path;
    }
}
