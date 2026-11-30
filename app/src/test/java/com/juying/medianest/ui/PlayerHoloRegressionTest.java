package com.juying.medianest.ui;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Source and resource contracts for the native player layout and system dialogs. */
public final class PlayerHoloRegressionTest {
    @Test
    public void playerUsesOnlyNativeChromeAndSystemDialogs() throws Exception {
        String source = player();
        assertTrue(source.contains("extends PlatformActivity"));
        assertTrue(source.contains("setContentView(R.layout.activity_player_native);"));
        int playerTheme = source.indexOf("setTheme(HoloTheme.PLAYER_STYLE);");
        int superCreate = source.indexOf("super.onCreate(savedInstanceState);");
        assertTrue("Player theme must remain set before PlatformActivity.onCreate",
                playerTheme >= 0 && superCreate > playerTheme);
        String themeHook = method(source, "protected void applyContentTheme(");
        assertFalse("Player must not fall back to the content-page theme",
                themeHook.contains("super.applyContentTheme()") || themeHook.contains("contentStyle()"));
        String manifest = source("app/src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("android:theme=\"@style/Native.PlayerTheme\""));
        assertTrue(source.contains("new AlertDialog.Builder(this)"));
        assertTrue(source.contains("R.dimen.native_dialog_padding"));
        assertTrue(source.contains("R.dimen.native_dialog_padding_top"));
        assertTrue(source.contains("R.dimen.native_dialog_padding_vertical"));
        assertTrue(source.contains("R.dimen.native_dialog_padding_none"));
        assertFalse(source.matches("(?s).*setPadding\\(\\s*[0-9-].*"));
        assertTrue(source.contains("mediaController.setMediaPlayer(mediaControl);"));
        assertFalse(source.contains("HoloWidgets"));
        assertFalse(source.contains("UiScale"));
        assertFalse(source.contains("OsdKeys"));
        assertFalse(source.contains("osdPanel"));
        assertFalse(source.contains("newOsdDialog"));
        assertFalse(source.contains("R.layout.player_menu_row"));
        assertTrue(source.contains("else if (which == 7) {"));
        assertTrue(source.contains("if (fallback == null) return;"));
        assertTrue(source.contains("else if (which == 10) {"));

        Document layout = xml("app/src/main/res/layout/activity_player_native.xml");
        assertEquals("FrameLayout", layout.getDocumentElement().getTagName());
        assertEquals("@+id/player_surface", rootChildId(layout, 0));
        assertEquals("@+id/player_subtitle", rootChildId(layout, 1));
        assertEquals("@+id/player_controller_host", rootChildId(layout, 2));
        assertFalse(source.contains("player_design_canvas"));
    }

    @Test
    public void embeddedControllerStartsHiddenAndRefreshesProgress() throws Exception {
        String inline = method(player(),
                "private final class InlineMediaController extends MediaController");
        String ctor = method(inline, "InlineMediaController(Context context)");
        assertTrue("Controller must start hidden instead of showing an empty bar",
                ctor.contains("setVisibility(GONE);"));
        String show = method(inline, "public void show(int timeout)");
        assertTrue("Visible controller must keep time labels fresh",
                show.contains("postDelayed(progressTick"));
        assertTrue(method(inline, "public void hide()").contains("removeCallbacks(progressTick);"));
    }

    @Test
    public void osdShowsNumberColonEpisodeTitle() throws Exception {
        String source = player();
        assertTrue(source.contains("R.id.player_osd_title"));
        String inline = method(source,
                "private final class InlineMediaController extends MediaController");
        String show = method(inline, "public void show(int timeout)");
        assertTrue("OSD title must appear together with the controller",
                show.contains("osdTitle.setVisibility(VISIBLE)"));
        assertTrue("OSD title must hide with the controller",
                method(inline, "public void hide()").contains("osdTitle.setVisibility(GONE)"));
        String osd = method(source, "private String osdTitleText(");
        assertTrue(osd.contains("episodeTitleText("));
        String helper = method(source, "private String episodeTitleText(");
        assertTrue(helper.contains("R.string.episode_title_label"));
        assertTrue(method(source, "private void showEpisodesMenu(")
                .contains("episodeTitleText(ep, i + 1)"));

        Document layout = xml("app/src/main/res/layout/activity_player_native.xml");
        Element title = byId(layout, "@+id/player_osd_title");
        assertNotNull(title);
        assertEquals("top|start", title.getAttribute("android:layout_gravity"));
        assertEquals("gone", title.getAttribute("android:visibility"));
    }

    @Test
    public void osdButtonsExposeHoloFocusAndKeepSeekBarOutOfFocus() throws Exception {
        String inline = method(player(),
                "private final class InlineMediaController extends MediaController");
        assertTrue("Controller must style buttons after the platform layout inflates",
                inline.contains("super.setAnchorView(view);"));
        String visuals = method(inline, "private void applyFocusVisuals()");
        assertTrue("Firmware may ship MediaButton without any state background",
                visuals.contains("item_background_holo_dark"));
        assertTrue(visuals.contains("setBackgroundResource("));
        assertTrue("SeekBar has no focus mark on TV firmware and must not trap focus",
                visuals.contains("progress.setFocusable(false);"));
        String focus = method(inline, "private void focusPauseButton()");
        assertTrue("Focus must fall forward when pause is unavailable",
                focus.contains("requestFocus()"));
    }

    @Test
    public void seekKeysDoNotWakeTheOsd() throws Exception {
        String source = player();
        int call = source.indexOf("seekBy(delta, delta);");
        assertTrue("Hidden-state LEFT/RIGHT must seek without reveal flag", call >= 0);
        int branchEnd = source.indexOf("return true;", call);
        assertTrue(branchEnd > call);
        assertFalse("Seek key handling must not wake the OSD and steal focus",
                source.substring(call, branchEnd).contains("showOsd"));
        String seek = method(source, "private void seekBy(");
        assertFalse("seekBy must never call showOsd", seek.contains("showOsd"));
    }

    @Test
    public void explicitDetailSubtitleOverridesSavedAndServerDefaults() throws Exception {
        String source = player();
        String create = method(source, "public void onCreate(");
        assertTrue(create.contains("item.subtitleSelectionExplicit"));
        assertTrue(create.contains("saveSubtitleGuid(item.subtitleGuid)"));
        String plan = method(source, "private void buildPlan(");
        assertTrue(plan.contains("!item.subtitleSelectionExplicit"));

        String restore = method(source, "private void restoreSavedSubtitleNow(");
        assertTrue(restore.contains(
                "item.subtitleSelectionExplicit ? null : savedSubtitleGuid()"));
        assertTrue(restore.contains(
                "item.subtitleSelectionExplicit && wanted.length() == 0"));
        assertTrue(restore.contains(
                "!item.subtitleSelectionExplicit && remembered == null"));
        assertTrue(method(source, "private void selectSubtitle(")
                .contains("item.subtitleSelectionExplicit = true"));
        assertTrue(method(source, "private void disableSubtitles(")
                .contains("item.subtitleSelectionExplicit = true"));

        String detail = source("app/src/main/java/com/juying/medianest/ui/DetailActivity.java");
        assertTrue(method(detail, "private void showTrackDialog(")
                .contains("item.subtitleSelectionExplicit = true"));
        String fnos = source(
                "app/src/main/java/com/juying/medianest/data/provider/fnos/FnNasApi.java");
        String playInfo = method(fnos, "private void ensurePlayInfo(");
        assertTrue(playInfo.contains("sg.length() > 0 && !item.subtitleSelectionExplicit"));
    }

    private static String rootChildId(Document layout, int index) {
        NodeList children = layout.getDocumentElement().getChildNodes();
        int elementIndex = 0;
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) {
                if (elementIndex == index) return ((Element) children.item(i)).getAttribute("android:id");
                elementIndex++;
            }
        }
        return null;
    }

    private static String player() throws Exception {
        return source("app/src/main/java/com/juying/medianest/ui/PlayerActivity.java");
    }

    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(signature, start >= 0);
        int body = source.indexOf('{', start);
        int depth = 0;
        for (int i = body; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') depth++;
            if (c == '}' && --depth == 0) return source.substring(start, i + 1);
        }
        throw new AssertionError("Unterminated method: " + signature);
    }

    private static Element byId(Document document, String id) {
        NodeList elements = document.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (id.equals(element.getAttribute("android:id"))) return element;
        }
        return null;
    }

    private static Document xml(String path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(root().resolve(path).toFile());
    }

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(root().resolve(path)), StandardCharsets.UTF_8);
    }

    private static Path root() {
        Path path = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (path != null && !Files.exists(path.resolve("settings.gradle"))) path = path.getParent();
        if (path == null) throw new AssertionError("settings.gradle not found");
        return path;
    }
}
