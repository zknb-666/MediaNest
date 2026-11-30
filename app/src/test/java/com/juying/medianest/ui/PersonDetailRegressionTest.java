package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PersonDetailRegressionTest {
    @Test
    public void personUsesNativeScrollAndGridView() throws Exception {
        String source = read("app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java");
        assertTrue(source.contains("extends PlatformActivity"));
        assertTrue(source.contains("setContentView(R.layout.activity_person_native);"));
        assertTrue(source.contains("worksGrid = (GridView) findViewById(R.id.person_works);"));
        assertFalse(source.contains("new GridView(this)"));
        assertFalse(source.contains("RoundedClipLayout"));
        assertFalse(source.contains("HoloWidgets"));
        assertFalse(source.contains("UiScale"));

        Document layout = javax.xml.parsers.DocumentBuilderFactory.newInstance()
                .newDocumentBuilder().parse(root().resolve(
                        "app/src/main/res/layout/activity_person_native.xml").toFile());
        assertEquals("ScrollView", layout.getDocumentElement().getTagName());
        NodeList grids = layout.getElementsByTagName("GridView");
        boolean hasWorksGrid = false;
        for (int i = 0; i < grids.getLength(); i++) {
            Element grid = (Element) grids.item(i);
            if ("@+id/person_works".equals(grid.getAttribute("android:id"))) hasWorksGrid = true;
        }
        assertTrue(hasWorksGrid);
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
