package com.juying.medianest.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class DetailHoloRegressionTest {
    @Test
    public void detailAndPersonUseNativeActionBarWithoutDuplicateInsets() throws Exception {
        String detail = detail();
        String person = person();
        assertTrue(detail.contains("extends HoloActivity"));
        assertTrue(person.contains("extends HoloActivity"));
        assertTrue(detail.contains("enableActionBar(true);"));
        assertTrue(person.contains("enableActionBar(true);"));
        assertTrue(detail.contains("installActionBarInset();"));
        assertTrue(person.contains("installActionBarInset();"));
        assertTrue(detail.contains("bar.setTitle(item.displayTitle());"));
        assertTrue(detail.contains("bar.setSubtitle(subtitleText.getText());"));
        assertTrue(person.contains("getActionBar().setTitle(person.name);"));
        assertTrue(detail.contains("item.getItemId() == android.R.id.home"));
        assertTrue(person.contains("item.getItemId() == android.R.id.home"));
        assertTrue(detail.contains("private int topInset() {\n        return 0;\n    }"));
    }

    @Test
    public void detailDropsLegacyPaletteFactoriesDimmingAndChevron() throws Exception {
        String detail = detail();
        for (String token : new String[] {"C_TEXT", "C_SUB", "C_MUTED", "C_ACCENT",
                "C_GOLD", "C_HEART", "C_DARK_TEXT", "C_EP_BG", "PILL_RADIUS",
                "DIM_ALPHA", "ChevronView", "private View dim;", "rounded(", "stroked(", "outlined("}) {
            assertFalse(token, detail.contains(token));
        }
        assertTrue(detail.contains("R.attr.holoTextSecondary"));
        assertFalse(detail.contains("dim.setAlpha("));
    }

    @Test
    public void detailScrimUsesThemeResourcesAndSeasonPosterHasNoLegacyClip() throws Exception {
        String detail = detail();
        assertTrue(detail.contains("R.attr.holoDetailScrimStart"));
        assertTrue(detail.contains("R.attr.holoDetailScrimMiddle"));
        assertTrue(detail.contains("R.attr.holoDetailScrimSoft"));
        assertTrue(detail.contains("R.attr.holoDetailScrimEnd"));
        assertTrue(detail.contains("R.attr.holoDetailScrimSolid"));
        assertTrue(detail.contains("R.attr.holoDetailScrimSolidStrong"));
        assertFalse(detail.contains("0xF7000000"));
        assertFalse(detail.contains("0xDD000000"));
        assertFalse(detail.contains("0xB3000000"));
        assertFalse(detail.contains("new RoundedClipLayout(this, px(10))"));
    }

    @Test
    public void actionsKeepOrderAndExpressStateThroughSelectors() throws Exception {
        String detail = detail();
        String buttons = method(detail, "private LinearLayout buildButtonsRow(");
        assertTrue(buttons.indexOf("playPill") < buttons.indexOf("collectButton"));
        assertTrue(buttons.indexOf("collectButton") < buttons.indexOf("watchButton"));
        assertTrue(buttons.contains("setMinimumWidth(px(260))"));
        assertTrue(detail.contains("private static final int BTN_HEIGHT = 112;"));
        assertTrue(buttons.contains("px(BTN_HEIGHT)"));
        assertTrue(detail.contains("HoloWidgets.setBackground(playPill, R.attr.holoButtonBackground)"));
        assertTrue(detail.contains("HoloWidgets.setBackground(c, R.attr.holoImageButtonBackground)"));
        String pill = method(detail, "private void refreshPill(");
        assertTrue(pill.contains("setSelected("));
        assertFalse(pill.contains("setBackground("));
        assertTrue(method(detail, "private void refreshCollectIcon(").contains("setSelected(item.favorite)"));
        assertTrue(method(detail, "private void refreshWatchIcon(").contains("setSelected(item.watched)"));
    }

    @Test
    public void actionFocusChainIncludesFavoriteBeforeWatchedAndActiveView() throws Exception {
        String detail = detail();
        String focus = method(detail, "private void configureEpisodeFocus(");
        assertFalse("Live details without a watched button still need an action chain",
                focus.contains("watchButton == null"));
        assertTrue(focus.contains("configureActionFocus("));

        String chain = method(detail, "private void configureActionFocus(");
        assertTrue(detail.contains("collectButton.setId(R.id.detail_favorite);"));
        for (String link : new String[] {"playPill.setNextFocusRightId",
                "collectButton.setNextFocusRightId", "watchButton.setNextFocusRightId",
                "activeView.setNextFocusLeftId"}) {
            assertTrue(link, chain.contains(link));
        }
        assertTrue(chain.indexOf("playPill.setNextFocusRightId")
                < chain.indexOf("collectButton.setNextFocusRightId"));
        assertTrue(chain.indexOf("collectButton.setNextFocusRightId")
                < chain.indexOf("watchButton.setNextFocusRightId"));
        assertTrue(chain.indexOf("watchButton.setNextFocusRightId")
                < chain.indexOf("activeView.setNextFocusLeftId"));
        assertTrue(chain.contains("activeView.setNextFocusLeftId"));
        for (String action : new String[] {"playPill", "collectButton", "watchButton", "activeView"}) {
            assertTrue(action + " must move down to the first episode",
                    chain.contains(action + ".setNextFocusDownId(HoloFocus.focusId(firstEpisodeView, "
                            + action + "));"));
        }
    }

    @Test
    public void detailKeyHandlersConsumeOnlySuccessfulEligibleMoves() throws Exception {
        String detail = detail();
        String episodes = method(detail, "private void configureEpisodeGrid(");
        assertTrue(episodes.contains("int direction = HoloFocus.direction(keyCode);"));
        assertTrue("Episode rows must not wrap focus at horizontal edges",
                episodes.contains("GridNavigation.moveWithoutRowWrap("));
        assertTrue("Episode navigation must use the column count for the rendered mode",
                episodes.contains("DetailState.episodeColumns(episodeViewMode, episodeViews.size(), EPISODE_COLUMNS)"));
        assertTrue(episodes.contains("return HoloFocus.requestFocus(destination);"));
        assertFalse(episodes.contains("episodeViews.get(target).requestFocus();"));
        assertFalse(episodes.contains("return true;"));

        String cast = method(detail, "private View buildPersonCard(");
        assertTrue(cast.contains("int direction = HoloFocus.direction(keyCode);"));
        assertTrue(cast.contains("return HoloFocus.requestFocus(target);"));
        assertFalse(cast.contains("target.requestFocus();"));
        assertFalse(cast.contains("return true;"));
    }

    @Test
    public void seasonLoaderUsesFallbackEpisodeNumberForContinueSelection() throws Exception {
        String loader = method(detail(), "private void loadSeasonContent(");
        assertTrue(loader.contains("DetailState.episodeForNumber(eps, cur)"));
        assertFalse(loader.contains("eps.get(i).episodeCount == cur"));
        assertTrue(loader.contains("cur = DetailState.currentEpisodeNumber(eps, playable);"));
    }

    @Test
    public void seasonAndEpisodeCardsUseSemanticBackgroundsAndSelectionOnly() throws Exception {
        String detail = detail();
        String season = method(detail, "private View buildSeasonCard(");
        assertTrue(season.contains("HoloWidgets.setBackground(card, R.attr.holoCardBackground)"));
        assertTrue(season.contains("ImageView.ScaleType.CENTER_CROP"));
        assertTrue(season.contains("int posterWidth = px(CARD_W) - 2 * padding;"));
        assertTrue(season.contains("int posterHeight = Math.round(posterWidth * CARD_POSTER_H / (float) CARD_W);"));
        assertTrue(season.contains("new LinearLayout.LayoutParams(posterWidth, posterHeight)"));
        assertFalse(season.contains("poster_card_selector"));
        String numbers = method(detail, "private void renderEpisodeNumbers(");
        assertTrue(numbers.contains("HoloWidgets.setBackground(b, R.attr.holoCardBackground)"));
        assertTrue(numbers.contains("DetailState.episodeNumber(ep, i)"));
        assertTrue(numbers.contains("b.setSelected(number == currentEpNumber)"));
        assertTrue(numbers.contains("setGridFocused(hasFocus)"));
        assertTrue(detail.contains("currentEpNumber = DetailState.currentEpisodeNumber(episodes, currentEpisode);"));
        assertTrue(method(detail, "private void openEpisode(")
                .contains("currentEpNumber = DetailState.currentEpisodeNumber(episodes, ep);"));
        String refresh = method(detail, "private void refreshEpisodeSelection(");
        assertFalse(refresh.contains("setTextColor("));
        String cards = method(detail, "private View buildEpisodeCard(");
        assertTrue(cards.contains("HoloWidgets.setBackground(card, R.attr.holoCardBackground)"));
        assertTrue(cards.contains("card.setSelected(number == currentEpNumber)"));
        assertTrue(cards.contains("HoloWidgets.badge("));
        assertTrue(cards.contains("R.drawable.holo_progress"));
        assertFalse(cards.contains("final View border"));
    }

    @Test
    public void tracksAndOverviewUseHoloDialogsAndRows() throws Exception {
        String detail = detail();
        String dropdown = method(detail, "private LinearLayout buildDropdown(");
        assertTrue(dropdown.contains("R.attr.holoInputBackground"));
        assertTrue(dropdown.contains("text(\"▾\""));
        assertFalse(dropdown.contains("ChevronView"));
        String tracks = method(detail, "private void showTrackDialog(");
        assertTrue(tracks.contains("AlertDialog.Builder(UiScale.dialogContext(this))"));
        assertTrue(tracks.contains("DetailState.subtitleDialogIndex(subTracks, item.subtitleGuid)"));
        assertTrue(tracks.contains("DetailState.audioTrackIndex(audioTracks, item.audioGuid)"));
        assertTrue(tracks.contains("R.attr.holoRowBackground"));
        assertTrue(method(detail, "private void refreshSubtitleValue(")
                .contains("DetailState.subtitleDialogIndex(subTracks, item.subtitleGuid)"));
        assertTrue(method(detail, "private void refreshAudioValue(")
                .contains("DetailState.audioTrackIndex(audioTracks, item.audioGuid)"));
        assertTrue(detail.contains("HoloWidgets.dialog(DetailActivity.this, R.string.detail_overview,"));
        assertTrue(detail.contains("full, R.string.close, null, 0, null);"));
    }

    @Test
    public void personDropsLegacyBordersScalingAndUsesEightPixelAvatar() throws Exception {
        String person = person();
        assertFalse(person.contains("C_TEXT"));
        assertFalse(person.contains("C_SUB"));
        assertFalse(person.contains("C_MUTED"));
        assertFalse(person.contains("C_DARK_TEXT"));
        assertFalse(person.contains("stroked("));
        assertFalse(person.contains("final View border"));
        assertFalse(person.contains(".scaleX("));
        assertFalse(person.contains(".scaleY("));
        assertTrue(person.contains("new RoundedClipLayout(this, px(8))"));
        assertTrue(person.contains("HoloWidgets.setBackground(card, R.attr.holoCardBackground)"));
        assertTrue(person.contains("int posterWidth = px(252) - 2 * padding;"));
        assertTrue(person.contains("int posterHeight = px(378) - 2 * padding;"));
        assertTrue(person.contains("new LinearLayout.LayoutParams(posterWidth, posterHeight)"));
        assertTrue(person.contains("R.attr.holoTextSecondary"));
    }

    @Test
    public void obsoleteDetailLayoutIsDeleted() {
        assertFalse(Files.exists(projectRoot().resolve("app/src/main/res/layout/activity_detail.xml")));
    }

    private static String detail() throws Exception {
        return source("app/src/main/java/com/juying/medianest/ui/DetailActivity.java");
    }

    private static String person() throws Exception {
        return source("app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java");
    }

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(projectRoot().resolve(path)), StandardCharsets.UTF_8);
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
