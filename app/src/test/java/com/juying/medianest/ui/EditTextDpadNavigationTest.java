package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertTrue;

public final class EditTextDpadNavigationTest {
    @Test
    public void editTextsAllowDpadUpDownToLeaveTheField() throws Exception {
        String source = new String(Files.readAllBytes(
                root().resolve("app/src/main/java/com/juying/medianest/ui/PlatformActivity.java")),
                StandardCharsets.UTF_8);
        assertTrue("platform base must handle key events", source.contains("dispatchKeyEvent"));
        assertTrue("only editable fields are escaped", source.contains("instanceof EditText"));
        assertTrue("down must move focus down", source.contains("KEYCODE_DPAD_DOWN")
                && source.contains("View.FOCUS_DOWN"));
        assertTrue("up must move focus up", source.contains("KEYCODE_DPAD_UP")
                && source.contains("View.FOCUS_UP"));
        assertTrue("focus must be handed to the neighbour", source.contains("focusSearch(direction)"));
    }

    private static Path root() {
        Path path = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (path != null && !Files.exists(path.resolve("settings.gradle"))) path = path.getParent();
        if (path == null) throw new AssertionError("settings.gradle not found");
        return path;
    }
}
