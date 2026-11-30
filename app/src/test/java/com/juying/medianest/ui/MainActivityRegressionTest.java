package com.juying.medianest.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import com.juying.medianest.app.R;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.policy.ViewRules;

import javax.xml.parsers.DocumentBuilderFactory;

public final class MainActivityRegressionTest {
    @Test
    public void homeUsesNativeScrollAndGridWithoutCanvasOrFocusChain() throws Exception {
        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        assertTrue(source.contains("extends PlatformActivity"));
        assertTrue(source.contains("setContentView(R.layout.activity_main_native);"));
        assertTrue(source.contains("new GridView(this)"));
        assertFalse(source.contains("installActionBarInset"));
        assertFalse(source.contains("HoloFocus.linkGrid"));
        assertFalse(source.contains("UiScale.fromDp"));

        Document layout = xml(projectRoot().resolve("app/src/main/res/layout/activity_main_native.xml"));
        assertEquals("ScrollView", layout.getDocumentElement().getTagName());
        assertEquals("match_parent", layout.getDocumentElement().getAttribute("android:layout_width"));
        assertFalse(layout.getDocumentElement().getTagName().contains("DesignCanvasLayout"));
    }

    @Test
    public void nativeRefreshActionReloadsTheCurrentCategory() throws Exception {
        Path root = projectRoot();
        Document menu = xml(root.resolve("app/src/main/res/menu/main.xml"));
        Element refresh = null;
        NodeList items = menu.getElementsByTagName("item");
        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);
            if ("@+id/action_refresh".equals(item.getAttribute("android:id"))) {
                refresh = item;
                break;
            }
        }
        assertNotNull("Native ActionBar refresh item", refresh);
        assertEquals("@string/refresh", refresh.getAttribute("android:title"));
        assertEquals("ifRoom", refresh.getAttribute("android:showAsAction"));

        String handler = method(source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java")),
                "public boolean onOptionsItemSelected(");
        assertTrue(handler.contains("id == R.id.action_refresh"));
        assertTrue(handler.contains("loadData(currentCategory);"));
    }

    @Test
    public void loadCompletionErrorsRejectStaleCategories() throws Exception {
        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String load = method(source, "private void loadData(");
        assertTrue(source.contains("private final HomeLoadState loadState"));
        assertTrue(load.contains("loadState.begin(key)"));
        assertTrue(load.contains("isCurrent(loadToken, key, currentCategory)"));
        assertTrue(load.contains("reconcileLoad(loadToken);"));
        assertTrue(load.contains("startPendingLoad();"));
        assertFalse("A tab switch must queue rather than drop its request",
                load.contains("if (loading) {\n            return;"));
        assertEquals("Success and both failure callbacks must reject stale responses",
                3, occurrences(load, "if (!loadState.isCurrent(loadToken, key, currentCategory))"));
        assertEquals("Success and both failure callbacks must reconcile the latest category",
                3, occurrences(load, "reconcileLoad(loadToken);"));
        assertFalse("筛选元数据线程随筛选功能一起删除",
                load.contains("fntv-filter-meta"));
    }

    @Test
    public void continueWatchingKeepsResumeAndRemoteContextActions() throws Exception {
        Path root = projectRoot();
        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String adapter = method(source, "private final class ContinueAdapter");
        assertTrue(adapter.contains("openPlayer(media);"));
        assertTrue(adapter.contains("setOnLongClickListener"));
        assertTrue(adapter.contains("TvKeys.isMenu(keyCode)"));
        assertTrue(adapter.contains("event.getAction() == KeyEvent.ACTION_DOWN"));
        assertTrue(adapter.contains("showContinueActions(media);"));

        String menu = method(source, "private void showContinueActions(final MediaItem item)");
        assertTrue(menu.contains("new AlertDialog.Builder(this)"));
        assertTrue(menu.contains(".setItems(actions,"));
        assertTrue(menu.contains("item.displayTitle()"));
        assertTrue(menu.contains("item.favorite ? R.string.unfavorite : R.string.favorite"));
        assertTrue(menu.contains("openItem(item);"));
        assertTrue(menu.contains("MediaItem.fromJson(item.toJson())"));
        assertTrue(menu.contains("copy.resumeSeconds = 0;"));
        assertTrue(menu.contains("copy.playbackPositionSec = 0;"));
        assertTrue(menu.contains("openPlayer(copy);"));
        assertTrue(menu.contains("api.reportProgress(cfg, item, 0, false);"));
        assertTrue(menu.contains("api.setWatched(cfg, item.guid, true);"));
        assertTrue(menu.contains("api.setFavorite(cfg, item.guid, !item.favorite);"));
        assertFalse("Continue actions must not force newer navigation back home",
                menu.contains("selectCategory(\"home\");"));
        String reconcile = method(source, "private void reconcileContinueAction(");
        assertTrue(reconcile.contains("isFinishing()"));
        assertTrue(reconcile.contains("!category.equals(currentCategory)"));
        assertTrue(reconcile.contains("selectCategory(category);"));
        assertTrue(reconcile.contains("DetailActivity.watchedChanged = true;"));
        assertTrue(reconcile.contains("DetailActivity.favoriteChanged = true;"));

        Document card = xml(root.resolve("app/src/main/res/layout/item_continue.xml"));
        Element progress = (Element) card.getElementsByTagName("ProgressBar").item(0);
        assertEquals("?android:attr/progressBarStyleHorizontal",
                progress.getAttribute("style"));
        assertEquals("bottom", progress.getAttribute("android:layout_gravity"));
    }

    @Test
    public void homeCardsAndStatesUseNativeResources() throws Exception {
        Path root = projectRoot();
        Path layouts = root.resolve("app/src/main/res/layout");
        for (String name : new String[] {"item_media_grid",
                "item_media_horizontal", "item_continue", "item_library"}) {
            Element card = xml(layouts.resolve(name + ".xml")).getDocumentElement();
            assertEquals(name, "true", card.getAttribute("android:focusable"));
            assertEquals(name, "true", card.getAttribute("android:focusableInTouchMode"));
            assertEquals(name, "true", card.getAttribute("android:clickable"));
            assertFalse(name, card.getAttribute("android:background").startsWith("?attr/"));
            assertTrue(name + " must contain artwork placeholders",
                    xml(layouts.resolve(name + ".xml")).getElementsByTagName("ImageView").getLength() > 0);
        }
        Element section = xml(layouts.resolve("item_section.xml")).getDocumentElement();
        NodeList buttons = section.getElementsByTagName("Button");
        assertEquals("Native platform details button", 1, buttons.getLength());
        Element more = (Element) buttons.item(0);
        assertEquals("@+id/section_more", more.getAttribute("android:id"));
        assertEquals("gone", more.getAttribute("android:visibility"));

        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        for (String removed : new String[] {"HoloFocus", "HoloWidgets", "UiScale",
                "GradientDrawable", "setNextFocus", "attachRemoteFocus"}) {
            assertFalse(removed, source.contains(removed));
        }
        assertTrue(source.contains("R.layout.item_media_grid"));
        assertFalse(source.contains("R.layout.item_media_row"));
        assertTrue(source.contains("R.layout.item_library"));
        assertTrue(source.contains("R.layout.item_continue"));
        assertTrue(method(source, "private View buildEmptyView(").contains("new TextView(this)"));
        assertTrue(method(source, "private void showLoading(").contains("new TextView(this)"));
        String error = method(source, "private void showError(");
        assertTrue(error.contains("renderHomeOrList(currentCategory);"));
        assertTrue(error.contains("retry.setText(R.string.dialog_retry);"));

        for (String qualifier : new String[] {"values", "values-w640dp", "values-w960dp",
                "values-w1280dp", "values-w1920dp"}) {
            Document dimensions = xml(root.resolve("app/src/main/res/" + qualifier + "/dimens.xml"));
            NodeList entries = dimensions.getElementsByTagName("dimen");
            for (int i = 0; i < entries.getLength(); i++) {
                Element dimen = (Element) entries.item(i);
                if (dimen.getAttribute("name").startsWith("native_")) {
                    assertTrue(qualifier + " native dimensions use dp",
                            dimen.getTextContent().endsWith("dp"));
                }
            }
        }
        assertFalse("TV width buckets must not use smallest-width qualifiers",
                Files.exists(root.resolve("app/src/main/res/values-sw640dp")));
    }

    @Test
    public void verticalPosterOverlaysRatingAndQualityBadgesOnArtwork() throws Exception {
        Path root = projectRoot();
        Document card = xml(root.resolve("app/src/main/res/layout/item_media_grid.xml"));
        Element image = named(card, "ImageView", "card_image");
        assertNotNull(image);
        Element overlay = (Element) image.getParentNode();
        assertEquals("FrameLayout", overlay.getTagName());

        Element rating = namedIn(overlay, "TextView", "card_rating");
        assertNotNull("Rating must overlay the artwork", rating);
        assertEquals("top|start", rating.getAttribute("android:layout_gravity"));
        assertEquals("#B3000000", rating.getAttribute("android:background"));
        assertEquals("#FFFFFFFF", rating.getAttribute("android:textColor"));
        assertEquals("gone", rating.getAttribute("android:visibility"));

        Element badges = namedIn(overlay, "LinearLayout", "quality_badges");
        assertNotNull("Quality badges must overlay the artwork", badges);
        assertEquals("bottom|end", badges.getAttribute("android:layout_gravity"));

        NodeList all = card.getDocumentElement().getElementsByTagName("*");
        int ratingCount = 0;
        int badgesCount = 0;
        for (int i = 0; i < all.getLength(); i++) {
            Element element = (Element) all.item(i);
            if ("card_rating".equals(idOf(element))) ratingCount++;
            if ("quality_badges".equals(idOf(element))) badgesCount++;
        }
        assertEquals("card_rating must exist once inside the artwork overlay", 1, ratingCount);
        assertEquals("quality_badges must exist once inside the artwork overlay", 1, badgesCount);

        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        assertTrue("Score toggle must keep controlling the poster rating",
                source.contains("displayPref(\"score\", true)"));
        assertTrue(source.contains("addQualityBadges((LinearLayout) row.findViewById("
                + "R.id.quality_badges), media, view == ViewRules.VIEW_VERTICAL)"));
        String badgesMethod = method(source, "private void addQualityBadges(");
        assertTrue(badgesMethod.contains("displayPref(\"resolution\", true)"));
        assertTrue("Vertical badges must reuse the web inverted rule",
                badgesMethod.contains("QualityBadges.inverted(label)"));
        assertTrue(badgesMethod.contains("b.setTextColor("));
        assertTrue(badgesMethod.contains("b.setBackgroundColor("));
    }

    @Test
    public void verticalPosterArtworkCropsToFillTheCard() throws Exception {
        Document card = xml(projectRoot().resolve("app/src/main/res/layout/item_media_grid.xml"));
        Element image = named(card, "ImageView", "card_image");
        assertNotNull(image);
        assertEquals("centerCrop", image.getAttribute("android:scaleType"));
    }

    @Test
    public void verticalPosterWatchedBadgeOverlaysArtworkBottomStart() throws Exception {
        Document card = xml(projectRoot().resolve("app/src/main/res/layout/item_media_grid.xml"));
        Element image = named(card, "ImageView", "card_image");
        assertNotNull(image);
        Element overlay = (Element) image.getParentNode();
        Element watched = namedIn(overlay, "ImageView", "card_watched");
        assertNotNull("Watched badge must overlay the artwork instead of taking a card row", watched);
        assertEquals("bottom|start", watched.getAttribute("android:layout_gravity"));
        assertEquals("6dp", watched.getAttribute("android:layout_margin"));
        assertEquals("24dp", watched.getAttribute("android:layout_width"));
        assertEquals("24dp", watched.getAttribute("android:layout_height"));
    }

    @Test
    public void verticalPosterInsetsContentToRevealHoloFocusFrame() throws Exception {
        Document card = xml(projectRoot().resolve("app/src/main/res/layout/item_media_grid.xml"));
        Element root = card.getDocumentElement();
        assertEquals("LinearLayout", root.getTagName());
        assertEquals("card_root", idOf(root));
        assertEquals("6dp", root.getAttribute("android:padding"));
        assertEquals("?android:attr/selectableItemBackground",
                root.getAttribute("android:background"));
    }

    @Test
    public void libraryCardsInsetContentToRevealHoloFocusFrame() throws Exception {
        Document card = xml(projectRoot().resolve("app/src/main/res/layout/item_library.xml"));
        Element root = card.getDocumentElement();
        assertEquals("LinearLayout", root.getTagName());
        assertEquals("lib_root", idOf(root));
        assertEquals("6dp", root.getAttribute("android:padding"));
        assertEquals("?android:attr/selectableItemBackground",
                root.getAttribute("android:background"));
    }

    @Test
    public void continueCardsInsetContentToRevealHoloFocusFrame() throws Exception {
        Document card = xml(projectRoot().resolve("app/src/main/res/layout/item_continue.xml"));
        Element root = card.getDocumentElement();
        assertEquals("LinearLayout", root.getTagName());
        assertEquals("continue_root", idOf(root));
        assertEquals("6dp", root.getAttribute("android:padding"));
        assertEquals("?android:attr/selectableItemBackground",
                root.getAttribute("android:background"));
    }

    @Test
    public void tvPosterGridUsesFiveLargeColumnsAndDropsPersonUi() throws Exception {
        assertEquals(240, ViewRules.cardWidthDp(ViewRules.VIEW_VERTICAL));
        assertEquals(400, ViewRules.cardWidthDp(ViewRules.VIEW_HORIZONTAL));
        assertEquals(5, ViewRules.columnsFor(1200, ViewRules.VIEW_VERTICAL));
        assertEquals(3, ViewRules.columnsFor(1200, ViewRules.VIEW_HORIZONTAL));
        Path root = projectRoot();
        assertEquals("228dp", dimen(root, "values-w1280dp", "native_card_w"));
        assertEquals("342dp", dimen(root, "values-w1280dp", "native_card_h"));
        assertEquals("228dp", dimen(root, "values-w1280dp", "native_library_w"));
        assertEquals("228dp", dimen(root, "values-w1280dp", "native_continue_w"));
        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        assertFalse("Favorite persons tab was removed with the cast section",
                source.contains("人物"));
    }

    @Test
    public void nativeGridRowsUseAdaptersAndSystemChoiceDialogs() throws Exception {
        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String posterRow = method(source, "private void addPosterRow(");
        assertTrue(posterRow.contains("new MediaGridAdapter(items)"));
        String libraryRow = method(source, "private void addLibraryRow(");
        assertTrue(libraryRow.contains("new LibraryAdapter(libraries)"));
        String continueRow = method(source, "private void addContinueRow(");
        assertTrue(continueRow.contains("new ContinueAdapter(cont)"));
        assertTrue(method(source, "private void addPosterGrid(").contains("configureGrid("));
        for (String signature : new String[] {"private void addPosterRow(",
                "private void addLibraryRow(", "private void addContinueRow("}) {
            assertTrue(signature, method(source, signature).contains("configureRowGrid("));
        }
        assertTrue("Poster row must pin the card width",
                posterRow.contains("R.dimen.native_card_w"));
        assertTrue("Library row must pin the library width",
                libraryRow.contains("R.dimen.native_library_w"));
        assertTrue("Continue row must pin the continue width",
                continueRow.contains("R.dimen.native_continue_w"));
        String rowGrid = method(source, "private void configureRowGrid(");
        assertTrue("Row grids without a pinned column width overlap their items",
                rowGrid.contains("getDimensionPixelSize(itemWidthRes)"));
        assertTrue(rowGrid.contains("grid.setColumnWidth("));
        assertTrue(method(source, "private void configureRowGrid(").contains("configureGrid("));
        assertTrue(method(source, "private void configureGrid(").contains("grid.post("));
        assertTrue(method(source, "private void showSortDialog(").contains(".setSingleChoiceItems("));
        assertTrue(method(source, "private void showLayoutDialog(").contains(".setSingleChoiceItems("));
        assertFalse(source.contains("MediaRowAdapter"));
    }

    @Test
    public void filterFeatureIsRemovedEverywhere() throws Exception {
        Path root = projectRoot();
        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        for (String removed : new String[] {"筛选", "filterSelection", "filterTags",
                "FilterEngine", "showFilterDialog", "showFilterGroupDialog",
                "closeFilterDialogQuietly", "enrichFilterMeta", "fntv-filter",
                "R.string.filter_label", "COLUMNS_AUTO", "savedColumns"}) {
            assertFalse(removed, source.contains(removed));
        }
        assertFalse(method(source, "public boolean onKeyDown(").contains("filterDialog"));
        assertTrue("Backdrop enrichment replaces the filter metadata pass",
                source.contains("enrichBackdrops"));

        String viewRules = source(root.resolve(
                "app/src/main/java/com/juying/medianest/core/policy/ViewRules.java"));
        for (String removed : new String[] {"VIEW_LIST", "COLUMNS_AUTO", "columnChoices",
                "tagScope", "viewModeSwitch", "filterGroups", "G_GENRE", "ALL ="}) {
            assertFalse(removed, viewRules.contains(removed));
        }
        assertFalse("FilterEngine only sorted; the sorter now lives on its own",
                Files.exists(root.resolve(
                        "app/src/main/java/com/juying/medianest/core/policy/FilterEngine.java")));
        assertTrue(Files.exists(root.resolve(
                "app/src/main/java/com/juying/medianest/core/policy/MediaSorter.java")));

        assertFalse("列表视图已一并删除",
                Files.exists(root.resolve("app/src/main/res/layout/item_media_row.xml")));
        assertFalse(source(root.resolve("app/src/main/res/values/strings.xml"))
                .contains("filter_label"));

        String port = source(root.resolve(
                "app/src/main/java/com/juying/medianest/domain/port/MediaApi.java"));
        assertTrue(port.contains("int enrichBackdrops("));
        assertFalse(port.contains("filterTags"));
        assertFalse(port.contains("enrichFilterMeta"));
        for (String provider : new String[] {
                "app/src/main/java/com/juying/medianest/data/provider/fnos/FnNasApi.java",
                "app/src/main/java/com/juying/medianest/data/provider/jellyfin/JellyfinApi.java"}) {
            String body = source(root.resolve(provider));
            assertTrue(provider, body.contains("enrichBackdrops"));
            assertFalse(provider, body.contains("filterTags"));
            assertFalse(provider, body.contains("enrichFilterMeta"));
        }
    }

    @Test
    public void layoutMenuOffersOnlyPosterAndBackdrop() throws Exception {
        for (ViewRules.Kind kind : new ViewRules.Kind[] {ViewRules.Kind.MIXED,
                ViewRules.Kind.MOVIE, ViewRules.Kind.TV, ViewRules.Kind.LIVE,
                ViewRules.Kind.VIDEO, ViewRules.Kind.SEARCH}) {
            assertArrayEquals(kind.name(),
                    new int[] {ViewRules.VIEW_VERTICAL, ViewRules.VIEW_HORIZONTAL},
                    ViewRules.specOf(kind).layoutViews);
        }
        assertEquals("收藏页没有布局按钮", 0,
                ViewRules.specOf(ViewRules.Kind.FAVORITE).layoutViews.length);
        assertEquals("竖幅海报", ViewRules.viewLabel(ViewRules.VIEW_VERTICAL));
        assertEquals("横幅海报", ViewRules.viewLabel(ViewRules.VIEW_HORIZONTAL));

        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String layout = method(source, "private void showLayoutDialog(");
        assertTrue(layout.contains(".setSingleChoiceItems("));
        assertTrue(layout.contains("ViewRules.viewLabel("));
        assertFalse("列数选择已删除", layout.contains("列数"));
        assertFalse(layout.contains("columnChoices"));
    }

    @Test
    public void loadFailuresUseFriendlyErrorDialogWithoutRawExceptionText() throws Exception {
        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String load = method(source, "private void loadData(");
        assertFalse(load.contains(".setMessage(ex.getMessage())"));
        assertFalse(load.contains(".setMessage(t.toString())"));
        assertEquals("Both checked and unexpected failures must use Ui.error",
                2, occurrences(load, "Ui.error(MainActivity.this,"));
        assertTrue(load.contains("Ui.error(MainActivity.this, ex,"));
        assertTrue(load.contains("new FnException(FailureReason.UNKNOWN,"));
        assertTrue("Unexpected error details must not expose raw exception text",
                load.contains("t.getClass().getSimpleName()"));
    }

    @Test
    public void horizontalPreferenceSelectsBackdropLayoutAndImage() throws Exception {
        Path root = projectRoot();
        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String grid = method(source, "private void addPosterGrid(");
        assertTrue("The saved mode must reach the media adapter",
                grid.contains("new MediaGridAdapter(items, view)"));
        assertTrue("Horizontal mode needs its own native card layout",
                source.contains("R.layout.item_media_horizontal"));
        assertTrue("Horizontal mode must use the backdrop image policy",
                source.contains("mediaImagePath(media, view)"));
        assertTrue(grid.contains("R.dimen.native_backdrop_h"));

        Document card = xml(root.resolve("app/src/main/res/layout/item_media_horizontal.xml"));
        assertEquals("LinearLayout", card.getDocumentElement().getTagName());
        Element image = (Element) card.getElementsByTagName("ImageView").item(0);
        assertNotNull(image);
        assertEquals("@+id/card_image", image.getAttribute("android:id"));
        assertEquals("centerCrop", image.getAttribute("android:scaleType"));
        for (String qualifier : new String[] {"values", "values-w640dp", "values-w960dp",
                "values-w1280dp", "values-w1920dp"}) {
            Document dimensions = xml(root.resolve("app/src/main/res/" + qualifier + "/dimens.xml"));
            NodeList entries = dimensions.getElementsByTagName("dimen");
            boolean width = false;
            boolean height = false;
            for (int i = 0; i < entries.getLength(); i++) {
                Element dimen = (Element) entries.item(i);
                if ("native_backdrop_w".equals(dimen.getAttribute("name"))) width = true;
                if ("native_backdrop_h".equals(dimen.getAttribute("name"))) height = true;
            }
            assertTrue(qualifier + " backdrop width", width);
            assertTrue(qualifier + " backdrop height", height);
        }
    }

    @Test
    public void mediaLayoutPolicyOffersPosterAndBackdropOnly() {
        assertEquals(R.layout.item_media_grid,
                MainActivity.mediaLayoutRes(ViewRules.VIEW_VERTICAL));
        assertEquals(R.layout.item_media_horizontal,
                MainActivity.mediaLayoutRes(ViewRules.VIEW_HORIZONTAL));
        assertFalse("列表视图已删除", Files.exists(projectRoot().resolve(
                "app/src/main/res/layout/item_media_row.xml")));
    }

    @Test
    public void horizontalImagePolicyUsesBackdropAndFallsBackToPoster() {
        MediaItem item = new MediaItem();
        item.posterPath = "/poster.jpg";
        item.backdropPath = "/backdrop.jpg";
        assertEquals("/backdrop.jpg",
                MainActivity.mediaImagePath(item, ViewRules.VIEW_HORIZONTAL));
        assertEquals("/poster.jpg",
                MainActivity.mediaImagePath(item, ViewRules.VIEW_VERTICAL));

        item.backdropPath = "";
        assertEquals("/poster.jpg",
                MainActivity.mediaImagePath(item, ViewRules.VIEW_HORIZONTAL));
        item.backdropPath = null;
        assertEquals("/poster.jpg",
                MainActivity.mediaImagePath(item, ViewRules.VIEW_HORIZONTAL));
    }

    @Test
    public void continueCardsPreferThumbArtworkLikeWeb() {
        MediaItem movie = new MediaItem();
        movie.mediaType = "Movie";
        movie.posterPath = "/poster.jpg";
        movie.thumbPath = "/thumb.jpg";
        movie.backdropPath = "/backdrop.jpg";
        assertEquals("/thumb.jpg", MainActivity.continueImagePath(movie));

        movie.thumbPath = "";
        assertEquals("/backdrop.jpg", MainActivity.continueImagePath(movie));
        movie.thumbPath = null;
        assertEquals("/backdrop.jpg", MainActivity.continueImagePath(movie));

        movie.backdropPath = "";
        assertEquals("/poster.jpg", MainActivity.continueImagePath(movie));
        movie.backdropPath = null;
        assertEquals("/poster.jpg", MainActivity.continueImagePath(movie));

        MediaItem episode = new MediaItem();
        episode.mediaType = "Episode";
        episode.posterPath = "/still.jpg";
        episode.thumbPath = "/episode-thumb.jpg";
        episode.backdropPath = "/series-backdrop.jpg";
        assertEquals("/still.jpg", MainActivity.continueImagePath(episode));

        MediaItem empty = new MediaItem();
        empty.mediaType = "Movie";
        assertEquals("", MainActivity.continueImagePath(empty));
    }

    @Test
    public void nativeFocusUsesPlatformWidgetsWithoutExplicitChains() throws Exception {
        Path root = projectRoot();
        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        for (String removed : new String[] {"setNextFocusLeftId", "setNextFocusRightId",
                "setNextFocusUpId", "setNextFocusDownId", "HoloFocus", "bindGridFocus",
                "centerGridFocus", "gridRows"}) {
            assertFalse(removed, source.contains(removed));
        }
        Document section = xml(root.resolve("app/src/main/res/layout/item_section.xml"));
        assertEquals("LinearLayout", section.getDocumentElement().getTagName());
        assertFalse("true".equals(section.getDocumentElement().getAttribute("android:focusable")));
        NodeList titles = section.getElementsByTagName("TextView");
        for (int i = 0; i < titles.getLength(); i++) {
            Element title = (Element) titles.item(i);
            if ("@+id/section_title".equals(title.getAttribute("android:id"))) {
                assertFalse("true".equals(title.getAttribute("android:focusable")));
                return;
            }
        }
        throw new AssertionError("section_title not found");
    }

    @Test
    public void returningFromPlayerRefreshesHomeProgress() throws Exception {
        Path root = projectRoot();
        String player = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/PlayerActivity.java"));
        assertTrue(player.contains("public static volatile boolean playbackChanged"));
        assertTrue(player.contains("playbackChanged = true;"));
        String main = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        assertTrue(main.contains("PlayerActivity.playbackChanged"));
        assertTrue(main.contains("PlayerActivity.playbackChanged = false;"));
    }

    @Test
    public void actionBarUsesProvidedIconsTintedByTheme() throws Exception {
        Path root = projectRoot();
        Document menu = xml(root.resolve("app/src/main/res/menu/main.xml"));
        String[][] expected = {
                {"action_refresh", "@drawable/ic_action_refresh"},
                {"action_search", "@drawable/ic_action_search"},
                {"action_account", "@drawable/ic_action_account"},
                {"action_settings", "@drawable/ic_action_settings"},
        };
        for (String[] pair : expected) {
            Element item = named(menu, "item", pair[0]);
            assertNotNull(pair[0], item);
            assertEquals(pair[1], item.getAttribute("android:icon"));
        }
        assertNull(named(menu, "item", "action_more"));

        String[] buckets = {"mdpi", "hdpi", "xhdpi", "xxhdpi"};
        String[] icons = {"ic_action_refresh", "ic_action_search",
                "ic_action_account", "ic_action_settings"};
        for (String iconName : icons) {
            for (String bucket : buckets) {
                Path png = root.resolve(
                        "app/src/main/res/drawable-" + bucket + "/" + iconName + ".png");
                assertTrue(iconName + "." + bucket + " missing", Files.exists(png));
                assertTrue(iconName + "." + bucket + " is empty", Files.size(png) > 100);
            }
        }

        String main = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String create = method(main, "public boolean onCreateOptionsMenu(");
        assertTrue(create.contains("getMenuInflater().inflate(R.menu.main, menu);"));
        assertTrue(create.contains("applyIconTint(menu);"));
        String tint = method(main, "private void applyIconTint(");
        assertTrue(tint.contains("HoloTheme.iconColor()"));
        assertTrue(tint.contains("PorterDuff.Mode.SRC_IN"));
        assertTrue(tint.contains("icon.mutate().setColorFilter("));
        assertTrue(tint.contains("entry.setIcon(icon);"));

        String theme = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/HoloTheme.java"));
        String color = method(theme, "public static int iconColor(");
        assertTrue(color.contains("0xFFFFFFFF"));
        assertFalse("both themes keep a dark ActionBar", color.contains("0xFF333333"));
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

    private static int occurrences(String source, String value) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = source.indexOf(value, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + value.length();
        }
    }

    private static String dimen(Path root, String bucket, String name) throws Exception {
        Document dimensions = xml(root.resolve("app/src/main/res/" + bucket + "/dimens.xml"));
        NodeList entries = dimensions.getElementsByTagName("dimen");
        for (int i = 0; i < entries.getLength(); i++) {
            Element dimen = (Element) entries.item(i);
            if (name.equals(dimen.getAttribute("name"))) {
                return dimen.getTextContent().trim();
            }
        }
        throw new AssertionError(bucket + " missing " + name);
    }

    private static Element named(Document document, String tag, String name) {
        return find(document.getElementsByTagName(tag), name);
    }

    private static Element namedIn(Element scope, String tag, String name) {
        return find(scope.getElementsByTagName(tag), name);
    }

    private static Element find(NodeList elements, String name) {
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (name.equals(idOf(element))) {
                return element;
            }
        }
        return null;
    }

    private static String idOf(Element element) {
        return element.getAttribute("android:id").replace("@+id/", "");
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
