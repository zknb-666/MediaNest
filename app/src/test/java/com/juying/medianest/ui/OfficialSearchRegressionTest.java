package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

public final class OfficialSearchRegressionTest {
    @Test
    public void queryLimitCoversRemoteKeysAndSystemIme() throws Exception {
        String source = activitySource();
        assertTrue(source.contains("SearchPolicy.append(query, c)"));
        assertTrue(source.contains("new InputFilter.LengthFilter(SearchPolicy.MAX_QUERY_LENGTH)"));
        assertTrue(source.contains("imeInput.setFilters("));
    }

    @Test
    public void keyboardRightDistinguishesHistoryFromResults() throws Exception {
        String source = activitySource();
        String keys = method(source, "public boolean onKey(View v, int keyCode, KeyEvent event)");
        assertTrue(keys.contains("SearchPolicy.shouldFocusResults("));
        assertTrue(keys.contains("historyPanel.getVisibility() == View.VISIBLE"));
        assertTrue(keys.contains("resultsPanel.getVisibility() == View.VISIBLE"));
        assertTrue(keys.contains("focusResult(0)"));
    }

    @Test
    public void resultFocusSelectsBeforeChildLookupAndFailedMovesRemainUnconsumed() throws Exception {
        String source = activitySource();
        String focus = method(source, "private boolean focusResult(final int position, final int attempt)");
        int selection = focus.indexOf("resultsGrid.setSelection(position)");
        int lookup = focus.indexOf("resultsGrid.getChildCount()");
        assertTrue("Result selection must precede child lookup", selection >= 0 && lookup > selection);
        assertTrue("Off-screen rows need a post-layout retry", focus.contains("resultsGrid.post("));

        assertTrue("A failed result move must not be consumed",
                source.contains("return focusResult(next);"));
        assertFalse("Result movement must not unconditionally consume failed focus",
                source.contains("focusResult(next);\n                    return true;"));
    }

    @Test
    public void missingPosterClearsRecycledImageStateAndUsesHoloSurface() throws Exception {
        String source = activitySource();
        String adapter = method(source, "public View getView(int position, View convertView, ViewGroup parent)");
        assertTrue(adapter.contains("imageLoader.clear(image);"));
        assertFalse(adapter.contains("official_video_placeholder"));
        assertTrue(adapter.contains("imageLoader.load("));

        String loader = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/ImageLoader.java"));
        String clear = method(loader, "public void clear(final ImageView iv)");
        assertTrue(clear.contains("iv.setTag(null);"));
        assertTrue(clear.contains("iv.setImageDrawable(null);"));

        Document card = xml(projectRoot().resolve("app/src/main/res/layout/card_poster.xml"));
        NodeList images = card.getElementsByTagName("ImageView");
        assertTrue(images.getLength() > 0);
        assertEquals("?attr/holoSurfaceRaised",
                ((Element) images.item(0)).getAttribute("android:background"));
    }

    private static String activitySource() throws Exception {
        return source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/OfficialSearchActivity.java"));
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

    private static Document xml(Path path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(path.toFile());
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
