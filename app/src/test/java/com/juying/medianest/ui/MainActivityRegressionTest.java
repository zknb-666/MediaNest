package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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

public final class MainActivityRegressionTest {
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
    public void loadCompletionErrorsAndMetadataRejectStaleCategories() throws Exception {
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
        assertEquals("Success, both failure callbacks, and metadata must reject stale responses",
                4, occurrences(load, "if (!loadState.isCurrent(loadToken, key, currentCategory))"));
        assertEquals("Success and both failure callbacks must reconcile the latest category",
                3, occurrences(load, "reconcileLoad(loadToken);"));
        assertTrue("Filter metadata needs its own stale-response guard",
                load.replaceAll("\\s+", " ").contains(
                        "if (!loadState.isCurrent(loadToken, key, currentCategory)) { return;"));
    }

    @Test
    public void continueWatchingKeepsResumeAndRemoteContextActions() throws Exception {
        Path root = projectRoot();
        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String row = method(source, "private void addContinueRow(");
        assertTrue(row.contains("openPlayer(item);"));
        assertTrue(row.contains("setOnLongClickListener"));
        assertTrue(row.contains("TvKeys.isMenu(keyCode)"));
        assertTrue(row.contains("event.getAction() == KeyEvent.ACTION_DOWN"));
        assertTrue(row.contains("showContinueActions(item);"));

        String menu = method(source, "private void showContinueActions(final MediaItem item)");
        assertTrue(menu.contains("R.layout.dialog_continue_actions"));
        assertTrue(menu.indexOf("dialog.show();") < menu.indexOf("dialog.findViewById"));
        assertTrue(menu.contains("item.displayTitle()"));
        assertTrue(menu.contains("item.favorite ? R.string.unfavorite : R.string.favorite"));
        for (String id : new String[] {"continue_remove", "continue_details", "continue_play",
                "continue_watched", "continue_favorite", "continue_cancel"}) {
            assertTrue(id, menu.contains("R.id." + id));
        }
        assertTrue(menu.contains("openItem(item);"));
        assertTrue(menu.contains("MediaItem.fromJson(item.toJson())"));
        assertTrue(menu.contains("copy.resumeSeconds = 0;"));
        assertTrue(menu.contains("copy.playbackPositionSec = 0;"));
        assertTrue(menu.contains("openPlayer(copy);"));
        assertTrue(menu.contains("api.reportProgress(cfg, item, 0, false);"));
        assertTrue(menu.contains("api.setWatched(cfg, item.guid, true);"));
        assertTrue(menu.contains("api.setFavorite(cfg, item.guid, target);"));
        assertTrue(menu.contains("R.id.continue_remove).requestFocus();"));

        assertEquals("All continue mutations must capture the category at click time",
                3, occurrences(menu, "final String actionCategory = currentCategory;"));
        assertFalse("Continue actions must not force newer navigation back home",
                menu.contains("selectCategory(\"home\");"));
        String reconcile = method(source, "private void reconcileContinueAction(");
        assertTrue(reconcile.contains("isFinishing()"));
        assertTrue(reconcile.contains("!category.equals(currentCategory)"));
        assertTrue(reconcile.contains("selectCategory(category);"));
        assertTrue(reconcile.contains("DetailActivity.watchedChanged = true;"));
        assertTrue(reconcile.contains("DetailActivity.favoriteChanged = true;"));
        assertTrue("Favorite success must be visible", menu.contains("收藏成功"));
        assertTrue("Favorite failure must be visible", menu.contains("收藏失败："));

        Document actions = xml(root.resolve("app/src/main/res/layout/dialog_continue_actions.xml"));
        assertEquals("?attr/holoPanelBackground",
                actions.getDocumentElement().getAttribute("android:background"));
        NodeList buttons = actions.getElementsByTagName("Button");
        assertEquals("Six explicit context actions", 6, buttons.getLength());
    }

    @Test
    public void homeCardsRowsAndStatesUseHoloResources() throws Exception {
        Path root = projectRoot();
        Path layouts = root.resolve("app/src/main/res/layout");
        for (String name : new String[] {"card_poster", "card_continue", "card_library", "card_episode"}) {
            Element card = xml(layouts.resolve(name + ".xml")).getDocumentElement();
            assertEquals(name, "?attr/holoCardBackground", card.getAttribute("android:background"));
            assertEquals(name, "12px", card.getAttribute("android:padding"));
            assertEquals(name, "true", card.getAttribute("android:focusable"));
            assertEquals(name, "true", card.getAttribute("android:clickable"));
            NodeList images = xml(layouts.resolve(name + ".xml")).getElementsByTagName("ImageView");
            assertTrue(name + " must contain artwork placeholders", images.getLength() > 0);
            for (int i = 0; i < images.getLength(); i++) {
                Element image = (Element) images.item(i);
                assertEquals(name + " image uses the theme-aware raised surface",
                        "?attr/holoSurfaceRaised", image.getAttribute("android:background"));
                assertFalse(name + " must not depend on the legacy poster drawable",
                        image.getAttribute("android:src").contains("poster_normal"));
            }
        }
        Document progress = xml(root.resolve("app/src/main/res/drawable/holo_progress.xml"));
        assertEquals("rectangle", progress.getDocumentElement().getAttribute("android:shape"));
        assertEquals("@color/holo_accent", progress.getElementsByTagName("solid").item(0)
                .getAttributes().getNamedItem("android:color").getNodeValue());
        assertEquals("2px", progress.getElementsByTagName("corners").item(0)
                .getAttributes().getNamedItem("android:radius").getNodeValue());
        for (String name : new String[] {"row_media", "row_server"}) {
            Element row = xml(layouts.resolve(name + ".xml")).getDocumentElement();
            assertEquals(name, "?attr/holoRowBackground", row.getAttribute("android:background"));
            assertEquals(name, "true", row.getAttribute("android:focusable"));
            assertEquals(name, "true", row.getAttribute("android:focusableInTouchMode"));
            assertEquals(name, "true", row.getAttribute("android:clickable"));
            assertFalse(row.hasAttribute("android:descendantFocusability"));
        }
        Element section = xml(layouts.resolve("row_section.xml")).getDocumentElement();
        NodeList sectionTexts = section.getElementsByTagName("TextView");
        for (int i = 0; i < sectionTexts.getLength(); i++) {
            Element text = (Element) sectionTexts.item(i);
            if ("@+id/section_title".equals(text.getAttribute("android:id"))) {
                assertEquals("@style/Holo.SectionTitle", text.getAttribute("style"));
            } else if ("@+id/section_more".equals(text.getAttribute("android:id"))) {
                assertEquals("?attr/holoButtonBackground", text.getAttribute("android:background"));
                assertEquals("36px", text.getAttribute("android:textSize"));
                assertEquals("96px", text.getAttribute("android:minHeight"));
            }
        }

        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        assertFalse(source.contains("FocusEffects"));
        assertFalse(source.contains("poster_card_selector"));
        assertFalse(source.contains("rating_badge"));
        assertFalse(source.contains("progress_fill"));
        assertFalse(source.contains("0xFF"));
        assertTrue("Poster geometry must subtract the new 12px padding on both sides",
                source.contains("int imgW = Math.max(1, widthPx - 24);"));
        String filters = method(source, "private int attachRemoteFocus(");
        assertTrue(filters.contains("HoloWidgets.setBackground(v, R.attr.holoButtonBackground);"));
        assertTrue(filters.contains("v.setSelected(activeForTag(v));"));
        assertTrue(method(source, "private void showLoading(").contains("HoloWidgets.state("));
        String error = method(source, "private void showError(");
        assertTrue(error.contains("renderHomeOrList(currentCategory);"));
        assertTrue("The visible retry action needs a label",
                error.contains("state.findViewById(R.id.state_action)).setText(R.string.dialog_retry);"));
        assertTrue(method(source, "private View buildEmptyView(").contains("HoloWidgets.state("));
    }

    @Test
    public void lastGridRowDownUsesPerCellSelfFallback() throws Exception {
        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String binding = method(source, "private void bindGridFocus(");
        assertTrue(binding.replaceAll("\\s+", " ").contains(
                "HoloFocus.linkGrid(gridRows, "
                        + "filterBarViews.isEmpty() ? null : filterBarViews.get(0), null, true);"));
        assertTrue(binding.contains("setNextFocusDownId(firstId)"));
    }

    @Test
    public void initialFocusOnlyTargetsFocusableContent() throws Exception {
        Path root = projectRoot();
        String source = source(root.resolve(
                "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
        String render = method(source, "private void renderContent(");
        assertTrue(render.contains("focusFirstContentItem();"));
        assertFalse(render.contains("first.requestFocus();"));

        String focus = method(source, "private void focusFirstContentItem(");
        assertTrue(focus.contains("requestFirstFocusable(contentList);"));
        String search = method(source, "private boolean requestFirstFocusable(");
        assertTrue(search.contains("view.isFocusable()"));
        assertTrue(search.contains("view.requestFocus();"));
        assertTrue(search.contains("instanceof ViewGroup"));
        for (String signature : new String[] {"private void addLibraryRow(",
                "private void addContinueRow(", "private void addPosterRow("}) {
            assertTrue(signature + " must not make its scroll container a focus target",
                    method(source, signature).contains("hsv.setFocusable(false);"));
        }

        Document section = xml(root.resolve("app/src/main/res/layout/row_section.xml"));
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
