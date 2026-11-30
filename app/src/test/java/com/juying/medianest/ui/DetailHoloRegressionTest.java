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
        assertEquals("FrameLayout", layout.getDocumentElement().getTagName());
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
    public void detailBackdropUsesThemeScrimAndSitsBehindContent() throws Exception {
        Document layout = xml(projectRoot().resolve("app/src/main/res/layout/activity_detail_native.xml"));
        Element root = layout.getDocumentElement();
        assertEquals("FrameLayout", root.getTagName());

        Element layer = namedIn(root, "FrameLayout", "detail_backdrop_layer");
        assertNotNull(layer);
        Element backdrop = namedIn(layer, "ImageView", "detail_backdrop");
        assertNotNull(backdrop);
        assertEquals("match_parent", backdrop.getAttribute("android:layout_width"));
        assertEquals("match_parent", backdrop.getAttribute("android:layout_height"));
        assertEquals("centerCrop", backdrop.getAttribute("android:scaleType"));

        Element scrim = namedIn(layer, "View", "detail_scrim");
        assertNotNull(scrim);
        assertEquals("match_parent", scrim.getAttribute("android:layout_width"));
        assertEquals("match_parent", scrim.getAttribute("android:layout_height"));
        assertEquals("#B3000000", scrim.getAttribute("android:background"));

        assertNotNull(namedIn(root, "ScrollView", "detail_scroll"));
        assertTrue("backdrop layer must be declared before the content ScrollView",
                childIndex(root, "detail_backdrop_layer") < childIndex(root, "detail_scroll"));

        String source = detail();
        String ui = method(source, "private void buildUi(");
        assertTrue(ui.contains("R.id.detail_backdrop"));
        assertTrue(ui.contains("R.id.detail_backdrop_layer"));
        assertTrue(ui.contains("ThemePrefs.get(this) == ThemeChoice.LIGHT"));
        assertTrue(ui.contains("0xB3FFFFFF"));
        assertTrue(ui.contains("0xB3000000"));
        String images = method(source, "private void loadImages(");
        assertTrue(images.contains("item.backdropPath"));
        assertTrue(images.contains("backdropView"));
    }

    @Test
    public void movieTrackButtonsHaveLabelsAndSynchronizedVisibility() throws Exception {
        Path root = projectRoot();
        String layout = source(root.resolve("app/src/main/res/layout/activity_detail_native.xml"));
        int subtitleLabel = layout.indexOf("@+id/detail_subtitle_label");
        int subtitleButton = layout.indexOf("@+id/detail_subtitle_dropdown");
        int audioLabel = layout.indexOf("@+id/detail_audio_label");
        int audioButton = layout.indexOf("@+id/detail_audio_dropdown");
        assertTrue(subtitleLabel >= 0 && subtitleLabel < subtitleButton);
        assertTrue(subtitleButton < audioLabel && audioLabel < audioButton);

        String strings = source(root.resolve("app/src/main/res/values/strings.xml"));
        assertTrue(strings.contains("name=\"detail_subtitle_label\">字幕："));
        assertTrue(strings.contains("name=\"detail_audio_label\">音轨："));
        String source = detail();
        String build = method(source, "private void buildUi(");
        assertTrue(build.contains("detail_subtitle_label"));
        assertTrue(build.contains("detail_audio_label"));
        String load = method(source, "private void loadMovieContent(");
        assertTrue(load.contains("detail_subtitle_label).setVisibility(subtitleVisibility)"));
        assertTrue(load.contains("subValue.setVisibility(subtitleVisibility)"));
        assertTrue(load.contains("detail_audio_label).setVisibility(audioVisibility)"));
        assertTrue(load.contains("audioValue.setVisibility(audioVisibility)"));
    }

    @Test
    public void logoUsesAdaptiveOutlineWithoutRecoloringOriginal() throws Exception {
        Path root = projectRoot();
        String images = method(detail(), "private void loadImages(");
        assertTrue(images.contains("ThemePrefs.get(this) == ThemeChoice.LIGHT"));
        assertTrue(images.contains("? 0xFF000000 : 0xFFFFFFFF"));
        assertTrue(images.contains("imageLoader.loadLogo("));
        assertFalse(images.contains("imageLoader.load(api.imageUrl(cfg, item.logoPath"));

        String loader = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/ImageLoader.java"));
        String outline = method(loader, "private static Bitmap addOutline(");
        assertTrue(outline.contains("outlineColorForLogo(source, themeOutlineColor)"));
        assertTrue(outline.contains("PorterDuffColorFilter"));
        assertTrue(outline.contains("PorterDuff.Mode.SRC_IN"));
        assertTrue(outline.contains("canvas.drawBitmap(source, padding, padding, originalPaint);"));
        String analyze = method(loader, "private static int outlineColorForLogo(");
        assertTrue(analyze.contains("source.getPixels"));
        assertTrue(analyze.contains("outlineColorForPixels(pixels, themeOutlineColor)"));
        String pixels = method(loader, "static int outlineColorForPixels(");
        assertTrue(pixels.contains("for (int color : pixels)"));
        assertTrue(pixels.contains("contrastingOutline(luminanceSum, alphaWeight"));
        String load = method(loader, "private void load(");
        assertTrue(load.contains("url + \"#outline:\""));
        assertTrue(load.contains("cache.put(cacheKey, bm);"));
        assertTrue(load.contains("isCurrentLoad(tag, cacheKey)"));
    }

    @Test
    public void episodeListUsesCompactLayoutAndMeasuredRows() throws Exception {
        String source = detail();
        String render = method(source, "private void renderEpisodeCards(");
        assertTrue(render.contains("new EpisodeAdapter(values)"));
        assertFalse(render.contains("episodeViewMode == 0 ? 176 : 96"));

        String sizing = method(source, "private void configureGridHeight(");
        assertTrue(sizing.contains("grid.getChildAt(0).getHeight()"));
        assertTrue(sizing.contains("grid.getVerticalSpacing()"));
        assertFalse(sizing.contains("rowHeightDp"));
        assertFalse(source.contains("configureGridHeight(castGrid, 4);"));
        assertTrue(source.contains("configureGridHeight(episodeGrid, listMode ? 1 : EPISODE_BUTTON_COLUMNS);"));

        Document list = xml(projectRoot().resolve("app/src/main/res/layout/item_episode_list.xml"));
        assertEquals("LinearLayout", list.getDocumentElement().getTagName());
        assertEquals("horizontal", list.getDocumentElement().getAttribute("android:orientation"));
        assertEquals("72dp", list.getDocumentElement().getAttribute("android:minHeight"));
        assertEquals("160dp", named(list, "ImageView", "ep_image").getAttribute("android:layout_width"));
        assertEquals("90dp", named(list, "ImageView", "ep_image").getAttribute("android:layout_height"));
        assertEquals("1", named(list, "TextView", "ep_title").getAttribute("android:lines"));

        assertTrue(source.contains("episode.voteAverage > 0 ? View.VISIBLE : View.INVISIBLE"));
        assertTrue(source.contains("season.voteAverage > 0 ? View.VISIBLE : View.INVISIBLE"));

        assertFalse(Files.exists(projectRoot().resolve("app/src/main/res/layout/item_person.xml")));
        assertFalse(Files.exists(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java")));
    }

    @Test
    public void episodeRowsUseNumberColonTitleFormat() throws Exception {
        String source = detail();
        String adapter = method(source, "private final class EpisodeAdapter");
        assertTrue(adapter.contains("episodeTitleText(episode, number)"));
        assertFalse(adapter.contains("episode.displayTitle()"));
        String helper = method(source, "private String episodeTitleText(");
        assertTrue(helper.contains("R.string.episode_title_label"));
        assertTrue(helper.contains("R.string.episode_label"));
        assertTrue(helper.contains("episode.title"));
        assertTrue(source(projectRoot().resolve("app/src/main/res/values/strings.xml"))
                .contains("\"episode_title_label\">第%1$d集:%2$s<"));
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

        Document list = xml(projectRoot().resolve("app/src/main/res/layout/item_episode_list.xml"));
        assertEquals("?android:attr/activatedBackgroundIndicator",
                list.getDocumentElement().getAttribute("android:background"));
    }

    @Test
    public void episodeSelectionUsesFifteenColumnButtonTable() throws Exception {
        String source = detail();
        assertTrue(source.contains("EPISODE_BUTTON_COLUMNS = 15"));
        String render = method(source, "private void renderEpisodeCards(");
        assertTrue(render.contains("episodeGrid.setNumColumns(listMode ? 1 : EPISODE_BUTTON_COLUMNS);"));
        assertTrue(render.contains("boolean listMode = episodeViewMode == 1;"));

        String adapter = method(source, "private final class EpisodeButtonAdapter");
        assertTrue(adapter.contains("R.layout.item_episode_button"));
        assertFalse(adapter.contains("R.string.episode_label"));
        assertTrue(adapter.contains("String.valueOf(DetailState.episodeNumber(episode, position))"));
        assertTrue(adapter.contains("button.setOnClickListener"));
        assertTrue(adapter.contains("openEpisode(episode)"));
        assertTrue(adapter.contains("button.setActivated(checked);"));
        assertTrue(adapter.contains("button.setTag(button.getBackground())"));
        assertTrue(adapter.contains("button.setBackgroundResource(activatedBackgroundIndicator());"));
        assertTrue(adapter.contains("button.setBackground((Drawable) button.getTag());"));
        String indicator = method(source, "private int activatedBackgroundIndicator(");
        assertTrue(indicator.contains("android.R.attr.activatedBackgroundIndicator"));

        assertFalse(Files.exists(projectRoot().resolve("app/src/main/res/layout/item_episode.xml")));

        Document cell = xml(projectRoot().resolve("app/src/main/res/layout/item_episode_button.xml"));
        assertEquals("Button", cell.getDocumentElement().getTagName());
        assertEquals("ep_button", cell.getDocumentElement().getAttribute("android:id")
                .replace("@+id/", ""));
        assertEquals("true", cell.getDocumentElement().getAttribute("android:singleLine"));
        assertEquals("44dp", cell.getDocumentElement().getAttribute("android:layout_height"));
        assertEquals("14sp", cell.getDocumentElement().getAttribute("android:textSize"));
    }

    @Test
    public void seasonSelectionUsesVerticalPosterCards() throws Exception {
        String source = detail();
        String adapter = method(source, "private final class SeasonAdapter");
        assertTrue(adapter.contains("R.layout.item_media_grid"));
        assertFalse(adapter.contains("R.layout.item_episode"));
        assertTrue(adapter.contains("R.id.card_image"));
        assertTrue(adapter.contains("R.id.card_title"));
        assertTrue(adapter.contains("R.id.card_rating"));
        assertTrue(adapter.contains("row.setOnClickListener"));
        assertTrue(adapter.contains("openDetail(season)"));

        String render = method(source, "private void renderSeasonGrid(");
        assertTrue(render.contains("ViewRules.columnsFor(gridContentWidthDp(episodeGrid)"));
        assertTrue(render.contains("ViewRules.VIEW_VERTICAL"));
        assertTrue(render.contains("episodeGrid.setColumnWidth("));
        assertTrue(render.contains("R.dimen.native_card_w"));
        assertTrue(render.contains("episodeGrid.setStretchMode(GridView.NO_STRETCH);"));
        assertTrue(render.contains("episodeGrid.setChoiceMode(GridView.CHOICE_MODE_NONE);"));
        assertTrue(render.contains("configureGridHeight(episodeGrid, columns);"));

        assertTrue(method(source, "private void renderEpisodeCards(")
                .contains("episodeGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);"));
    }

    @Test
    public void overviewSitsRightOfThePoster() throws Exception {
        Document layout = xml(projectRoot().resolve("app/src/main/res/layout/activity_detail_native.xml"));
        Element overview = named(layout, "TextView", "detail_overview");
        assertNotNull(overview);
        Element column = (Element) overview.getParentNode();
        assertEquals("LinearLayout", column.getTagName());
        assertEquals("vertical", column.getAttribute("android:orientation"));
        assertNotNull(namedIn(column, "TextView", "detail_title"));
        Element row = (Element) column.getParentNode();
        assertEquals("LinearLayout", row.getTagName());
        assertEquals("horizontal", row.getAttribute("android:orientation"));
        assertNotNull(namedIn(row, "ImageView", "detail_poster"));
    }

    @Test
    public void seasonLogoSitsAboveTitleInInfoColumn() throws Exception {
        Document layout = xml(projectRoot().resolve("app/src/main/res/layout/activity_detail_native.xml"));
        Element title = named(layout, "TextView", "detail_title");
        assertNotNull(title);
        Element column = (Element) title.getParentNode();
        assertEquals("LinearLayout", column.getTagName());
        assertEquals("vertical", column.getAttribute("android:orientation"));

        Element logo = namedIn(column, "ImageView", "detail_logo");
        assertNotNull("detail_logo must live inside the info column", logo);
        assertTrue("detail_logo must sit above detail_title",
                childIndex(column, "detail_logo") < childIndex(column, "detail_title"));

        Element content = (Element) column.getParentNode().getParentNode();
        assertEquals("LinearLayout", content.getTagName());
        assertEquals(-1, childIndex(content, "detail_logo"));
    }

    @Test
    public void episodeGridSelectionScrollsOuterPage() throws Exception {
        String source = detail();
        assertTrue(source.contains("episodeGrid.setOnItemSelectedListener("));
        String reveal = method(source, "private void revealGridSelection(");
        assertTrue(reveal.contains("!grid.hasFocus()"));
        assertTrue(reveal.contains("grid.getSelectedItemPosition()"));
        assertTrue(reveal.contains("grid.requestRectangleOnScreen("));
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

    @Test
    public void detailBadgesLeadWithTintedMediaTypeIcon() throws Exception {
        Path root = projectRoot();
        String source = detail();
        String render = method(source, "private void renderBadges(");
        int iconAt = render.indexOf("setImageResource(mediaTypeIcon());");
        assertTrue("badge row must lead with the media type icon", iconAt >= 0);
        assertTrue("media type icon must precede technical badges",
                iconAt < render.indexOf("QualityBadges.from("));
        assertTrue(render.contains(
                "setColorFilter(HoloTheme.iconColor(), PorterDuff.Mode.SRC_IN)"));
        assertFalse("the generic gallery icon must give way to the media type icon",
                render.contains("ic_menu_gallery"));

        String picker = method(source, "private int mediaTypeIcon()");
        assertTrue(picker.contains("R.drawable.ic_media_live"));
        assertTrue(picker.contains("R.drawable.ic_media_series"));
        assertTrue(picker.contains("R.drawable.ic_media_movie"));
        assertTrue(picker.indexOf("ic_media_live") < picker.indexOf("ic_media_series"));
        assertTrue(picker.indexOf("ic_media_series") < picker.indexOf("ic_media_movie"));

        String[] buckets = {"mdpi", "hdpi", "xhdpi", "xxhdpi"};
        String[] icons = {"ic_media_movie", "ic_media_series", "ic_media_live"};
        for (String iconName : icons) {
            for (String bucket : buckets) {
                Path png = root.resolve(
                        "app/src/main/res/drawable-" + bucket + "/" + iconName + ".png");
                assertTrue(iconName + "." + bucket + " missing", Files.exists(png));
                assertTrue(iconName + "." + bucket + " is empty", Files.size(png) > 100);
            }
        }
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
        return find(document.getElementsByTagName(tag), name);
    }

    private static Element namedIn(Element scope, String tag, String name) {
        return find(scope.getElementsByTagName(tag), name);
    }

    private static int childIndex(Element parent, String name) {
        NodeList children = parent.getChildNodes();
        int index = 0;
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element)) {
                continue;
            }
            Element element = (Element) children.item(i);
            if (name.equals(element.getAttribute("android:id").replace("@+id/", ""))) {
                return index;
            }
            index++;
        }
        return -1;
    }

    private static Element find(NodeList elements, String name) {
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
