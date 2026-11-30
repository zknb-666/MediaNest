package com.juying.medianest.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class OfficialScanDeviceRegressionTest {
    @Test
    public void refreshResizesTheScrollableGridForTheCurrentCardCount() throws Exception {
        String source = activitySource();
        String refresh = method(source, "private void refreshCards(");
        assertTrue(refresh.contains("updateGridHeight(entries.size() + 1);"));

        String resize = method(source, "private void updateGridHeight(");
        assertTrue(resize.contains("GridMetrics.height("));
        assertTrue(resize.contains("grid.setLayoutParams(lp);"));
    }

    @Test
    public void cardKeyPolicyUsesRowBoundedNavigation() throws Exception {
        String source = activitySource();
        String focus = method(source, "private void configureCardFocus(");
        assertTrue(focus.contains("GridNavigation.moveWithoutRowWrap("));
    }

    @Test
    public void removingAnEntryRefreshesInPlaceSoTheInsetListenerSurvives() throws Exception {
        String remove = method(activitySource(), "private void removeEntry(");
        assertTrue(remove.contains("refreshCards(null);"));
        assertFalse(remove.contains("setContentView(build())"));
    }

    private static String activitySource() throws Exception {
        return source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/OfficialScanDeviceActivity.java"));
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
