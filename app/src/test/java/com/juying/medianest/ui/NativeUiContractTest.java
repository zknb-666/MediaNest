package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertTrue;

public final class NativeUiContractTest {
    @Test
    public void noLegacyUiSymbolsRemainOutsideRetainedCanvasClasses() throws Exception {
        List<String> forbidden = new ArrayList<String>();
        forbidden.add("HoloWidgets");
        forbidden.add("ScaledActivity");
        forbidden.add("HoloActivity");
        forbidden.add("HoloFocus");
        forbidden.add("GridNavigation");
        forbidden.add("GridMetrics");
        forbidden.add("CanvasMetrics");
        forbidden.add("RoundedClipLayout");
        forbidden.add("CircleClipImageView");
        forbidden.add("FocusEffects");
        forbidden.add("OsdKeys");
        for (Path file : Files.newDirectoryStream(root().resolve("app/src/main/java/com/juying/medianest/ui"))) {
            String name = file.getFileName().toString();
            if (name.equals("DesignCanvasLayout.java") || name.equals("UiScale.java")) continue;
            String source = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            for (String symbol : forbidden) {
                assertTrue(name + " still references " + symbol, !source.contains(symbol));
            }
        }
    }

    @Test
    public void contentLayoutsUseOnlyPlatformViewsAndDpSp() throws Exception {
        Path layouts = root().resolve("app/src/main/res/layout");
        for (Path file : Files.newDirectoryStream(layouts)) {
            String xml = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            assertTrue(file + " uses a custom view", !xml.contains("com.juying.medianest.ui."));
            assertTrue(file + " uses design pixels", !xml.matches("(?s).*\\d+px.*"));
            assertTrue(file + " uses a custom drawable", !xml.contains("@drawable/holo_"));
            assertTrue(file + " uses custom theme attributes", !xml.contains("?attr/holo"));
        }
    }

    @Test
    public void noCustomDrawableSelectorsOrPanelsRemain() throws Exception {
        Path drawable = root().resolve("app/src/main/res/drawable");
        for (Path file : Files.newDirectoryStream(drawable)) {
            String name = file.getFileName().toString();
            assertTrue("legacy drawable remains: " + name, !name.startsWith("holo_"));
            if (name.equals("ic_launcher_background.xml") || name.equals("ic_launcher_foreground.xml")) {
                continue;
            }
            if (name.endsWith(".xml")) {
                String xml = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                assertTrue("selector remains: " + name, !xml.contains("<selector"));
                assertTrue("shape remains: " + name, !xml.contains("<shape"));
            }
        }
    }

    @Test
    public void focusableRowsUsePlatformSelectionBackground() throws Exception {
        Path layouts = root().resolve("app/src/main/res/layout");
        for (Path file : Files.newDirectoryStream(layouts)) {
            org.w3c.dom.Element root = javax.xml.parsers.DocumentBuilderFactory.newInstance()
                    .newDocumentBuilder().parse(file.toFile()).getDocumentElement();
            if (!"true".equals(root.getAttribute("android:focusable"))) continue;
            String background = root.getAttribute("android:background");
            assertTrue(file.getFileName() + " has no visible focus highlight",
                    background.equals("?android:attr/selectableItemBackground")
                            || background.equals("?android:attr/activatedBackgroundIndicator"));
        }
    }

    @Test
    public void dependencyPolicyStillHasNoUiFrameworks() throws Exception {
        String build = read("app/build.gradle");
        assertTrue(!build.contains("androidx.appcompat"));
        assertTrue(!build.contains("androidx.recyclerview"));
        assertTrue(!build.contains("androidx.cardview"));
        assertTrue(!build.contains("com.google.android.material"));
        assertTrue(!build.contains("leanback"));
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
