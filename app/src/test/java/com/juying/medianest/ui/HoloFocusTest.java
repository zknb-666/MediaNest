package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class HoloFocusTest {
    @Test
    public void directionMappingRejectsNonDirectionKeys() {
        assertEquals(GridNavigation.LEFT, HoloFocus.direction(KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(GridNavigation.RIGHT, HoloFocus.direction(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(GridNavigation.UP, HoloFocus.direction(KeyEvent.KEYCODE_DPAD_UP));
        assertEquals(GridNavigation.DOWN, HoloFocus.direction(KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(-1, HoloFocus.direction(KeyEvent.KEYCODE_ENTER));
        assertEquals(-1, HoloFocus.direction(KeyEvent.KEYCODE_BACK));
    }

    @Test
    public void focusContractsRejectUnavailableTargetsAndKeepBoundaryFallbacks() throws Exception {
        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/HoloFocus.java"));
        assertTrue(source.contains("view.getVisibility() == View.VISIBLE"));
        assertTrue(source.contains("view.isEnabled()"));
        assertTrue(source.contains("view.isFocusable()"));
        assertTrue(source.contains("return isFocusTarget(target) && target.requestFocus();"));
        assertTrue(source.contains("setNextFocusLeftId(focusId(left, view))"));
        assertTrue(source.contains("setNextFocusRightId(focusId(right, view))"));
        assertTrue(source.contains("setNextFocusUpId(focusId(up, view))"));
        assertTrue(source.contains("setNextFocusDownId(focusId(down, view))"));
        assertFalse(source.contains("setNextFocusDownId(down == null ? view.getId() : down.getId())"));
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
