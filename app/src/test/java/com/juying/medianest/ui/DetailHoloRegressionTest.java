package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.xml.parsers.DocumentBuilderFactory;

public final class DetailHoloRegressionTest {
    @Test
    public void detailUsesNativeLayoutButtonsAndGrids() throws Exception {
        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/DetailActivity.java"));
        assertTrue(source.contains("extends PlatformActivity"));
        assertTrue(source.contains("setContentView(R.layout.activity_detail_native);"));
        assertTrue(source.contains("episodeGrid = (GridView) findViewById(R.id.detail_episodes);"));
        assertFalse(source.contains("detail_cast"));
        assertFalse(source.contains("PersonAdapter"));
        assertFalse(source.contains("appendCastSection"));
        assertFalse(source.contains("PersonDetailActivity"));
        assertFalse(source.contains("new GridView(this)"));
        assertFalse(source.contains("HoloWidgets"));
        assertFalse(source.contains("UiScale"));
        assertFalse(source.contains("configureEpisodeFocus"));
        assertFalse(source.contains("configureCastFocus"));

        Document layout = xml(projectRoot().resolve("app/src/main/res/layout/activity_detail_native.xml"));
        assertEquals("ScrollView", layout.getDocumentElement().getTagName());
        assertNotNull(named(layout, "Button", "detail_play"));
        assertNotNull(named(layout, "Button", "detail_favorite"));
        assertNotNull(named(layout, "Button", "detail_watched"));
        assertNotNull(named(layout, "GridView", "detail_episodes"));
        Element poster = named(layout, "ImageView", "detail_poster");
        assertNotNull(poster);
        assertEquals("@dimen/native_card_w", poster.getAttribute("android:layout_width"));
        assertEquals("@dimen/native_card_h", poster.getAttribute("android:layout_height"));
        assertFalse(source(projectRoot().resolve(
                "app/src/main/res/layout/activity_detail_native.xml")).contains("detail_cast"));
    }

    @Test
    public void episodeListUsesCompactLayoutAndMeasuredRows() throws Exception {
        String source = detail();
        String render = method(source, "private void renderEpisodeCards(");
        assertTrue(render.contains("new EpisodeAdapter(values, episodeViewMode == 1)"));
        assertFalse(render.contains("episodeViewMode == 0 ? 176 : 96"));

        String sizing = method(source, "private void configureGridHeight(");
        assertTrue(sizing.contains("grid.getChildAt(0).getHeight()"));
        assertTrue(sizing.contains("grid.getVerticalSpacing()"));
        assertFalse(sizing.contains("rowHeightDp"));
        assertFalse(source.contains("configureGridHeight(castGrid, 4);"));
        assertTrue(source.contains("configureGridHeight(episodeGrid, 3);"));

        Document list = xml(projectRoot().resolve("app/src/main/res/layout/item_episode_list.xml"));
        assertEquals("LinearLayout", list.getDocumentElement().getTagName());
        assertEquals("horizontal", list.getDocumentElement().getAttribute("android:orientation"));
        assertEquals("72dp", list.getDocumentElement().getAttribute("android:minHeight"));
        assertEquals("160dp", named(list, "ImageView", "ep_image").getAttribute("android:layout_width"));
        assertEquals("90dp", named(list, "ImageView", "ep_image").getAttribute("android:layout_height"));
        assertEquals("1", named(list, "TextView", "ep_title").getAttribute("android:lines"));

        Document card = xml(projectRoot().resolve("app/src/main/res/layout/item_episode.xml"));
        assertEquals("2", named(card, "TextView", "ep_title").getAttribute("android:lines"));
        assertEquals("@dimen/native_ep_card_h",
                named(card, "ImageView", "ep_image").getAttribute("android:layout_height"));
        assertTrue(source.contains("episode.voteAverage > 0 ? View.VISIBLE : View.INVISIBLE"));
        assertTrue(source.contains("season.voteAverage > 0 ? View.VISIBLE : View.INVISIBLE"));

        assertFalse(Files.exists(projectRoot().resolve("app/src/main/res/layout/item_person.xml")));
        assertFalse(Files.exists(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java")));
    }

    @Test
    public void episodeSelectionUsesNativeSingleChoiceActivation() throws Exception {
        String source = detail();
        String render = method(source, "private void renderEpisodeCards(");
        assertTrue(render.contains("episodeGrid.setChoiceMode(GridView.CHOICE_MODE_SINGLE);"));
        assertTrue(source.contains("episodeGrid.setItemChecked("));
        assertTrue(source.contains("row.setActivated(episodeGrid.isItemChecked(position));"));
        assertFalse(source.contains("row.setSelected("));
        assertTrue(source.contains("episodeGrid.setOnItemClickListener("));
        assertTrue(method(source, "private void renderSeasonGrid(")
                .contains("episodeGrid.setChoiceMode(GridView.CHOICE_MODE_NONE);"));
        assertFalse(method(source, "public View getView(").contains("row.setOnClickListener"));

        for (String name : new String[] {"item_episode.xml", "item_episode_list.xml"}) {
            Document layout = xml(projectRoot().resolve("app/src/main/res/layout/" + name));
            assertEquals("?android:attr/activatedBackgroundIndicator",
                    layout.getDocumentElement().getAttribute("android:background"));
        }
    }

    @Test
    public void durationFormattingPreservesZeroMinuteBoundaries() throws Exception {
        Method formatter = DetailActivity.class.getDeclaredMethod("durationText", int.class);
        formatter.setAccessible(true);
        assertEquals("0 分钟", formatter.invoke(null, 0));
        assertEquals("59 分钟", formatter.invoke(null, 3599));
        assertEquals("1 小时 0 分钟", formatter.invoke(null, 3600));
        assertEquals("1 小时 0 分钟", formatter.invoke(null, 3601));
        assertEquals("1 小时 1 分钟", formatter.invoke(null, 3660));
    }

    @Test
    public void seasonLoaderUsesFallbackEpisodeNumberForContinueSelection() throws Exception {
        String loader = method(detail(), "private void loadSeasonContent(");
        assertTrue(loader.contains("DetailState.episodeForNumber(eps, cur)"));
        assertFalse(loader.contains("eps.get(i).episodeCount == cur"));
        assertTrue(loader.contains("cur = DetailState.currentEpisodeNumber(eps, playable);"));
    }

    private static String detail() throws Exception {
        return source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/DetailActivity.java"));
    }

    private static String source(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(signature, start >= 0);
        int body = source.indexOf('{', start);
        int depth = 0;
        for (int i = body; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        throw new AssertionError("Unclosed method: " + signature);
    }

    private static Element named(Document document, String tag, String name) {
        NodeList elements = document.getElementsByTagName(tag);
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (name.equals(element.getAttribute("android:id").replace("@+id/", ""))
                    || name.equals(element.getAttribute("name"))) {
                return element;
            }
        }
        return null;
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
