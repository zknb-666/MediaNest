package com.juying.medianest.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;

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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class HoloWidgetsResourceTest {
    @Test
    public void buttonSelectorsKeepFiveStatesAndThemeSpecificColors() throws Exception {
        for (String theme : new String[] {"dark", "light"}) {
            String prefix = "light".equals(theme) ? "holo_light_" : "holo_";
            String surface = "@color/" + prefix + "surface";
            String raised = "light".equals(theme)
                    ? "@color/holo_light_background" : "@color/holo_surface_raised";
            String selected = "@color/" + prefix + "selected";
            String disabled = "light".equals(theme)
                    ? "@color/holo_light_text_secondary" : "@color/holo_disabled";
            String divider = "@color/" + prefix + "divider";
            for (String kind : new String[] {"button", "image_button"}) {
                NodeList items = items(drawable("holo_" + kind + "_selector" + suffix(theme)));
                assertEquals(theme + " " + kind + " state count", 5, items.getLength());
                assertShape(items.item(0), disabled, divider, 2, 6);
                assertShape(items.item(1), raised, "@color/holo_accent", 4, 6);
                assertShape(items.item(2), selected, "@color/holo_accent", 2, 6);
                assertShape(items.item(3), selected, divider, 2, 6);
                assertShape(items.item(4), surface, divider, 2, 6);
                assertEquals("false", attribute(items.item(0), "state_enabled"));
                assertEquals("true", attribute(items.item(1), "state_focused"));
                assertEquals("true", attribute(items.item(2), "state_pressed"));
                assertEquals("true", attribute(items.item(3), "state_selected"));
                assertEquals("", attribute(items.item(4), "state_enabled"));
            }
        }
    }

    @Test
    public void cardInputRowAndPanelSelectorsMatchTheBrief() throws Exception {
        for (String theme : new String[] {"dark", "light"}) {
            String prefix = "light".equals(theme) ? "holo_light_" : "holo_";
            String raised = "light".equals(theme)
                    ? "@color/holo_light_background" : "@color/holo_surface_raised";
            String disabled = "light".equals(theme)
                    ? "@color/holo_light_text_secondary" : "@color/holo_disabled";
            String divider = "@color/" + prefix + "divider";
            NodeList card = items(drawable("holo_card_selector" + suffix(theme)));
            assertEquals(6, card.getLength());
            assertEquals(disabled, attribute(card.item(0), "drawable"));
            assertShape(card.item(1), "@color/" + prefix + "selected",
                    "@color/holo_accent", 4, 8);
            assertShape(card.item(2), raised,
                    "@color/holo_accent", 4, 8);
            assertEquals("@color/" + prefix + "selected", attribute(card.item(3), "drawable"));
            assertShape(card.item(4), "@color/" + prefix + "selected",
                    "@color/holo_accent", 2, 8);
            assertShape(card.item(5), "@color/" + prefix + "surface", divider, 2, 8);

            NodeList input = items(drawable("holo_input_selector" + suffix(theme)));
            assertEquals(5, input.getLength());
            assertEquals("false", attribute(input.item(0), "state_enabled"));
            assertEquals(disabled, attribute(input.item(0), "drawable"));
            assertEquals("true", attribute(input.item(1), "state_focused"));
            assertShape(input.item(1), raised,
                    "@color/holo_accent", 4, 4);
            assertEquals("true", attribute(input.item(2), "state_pressed"));
            assertEquals("@color/" + prefix + "selected", attribute(input.item(2), "drawable"));
            assertEquals("true", attribute(input.item(3), "state_selected"));
            assertShape(input.item(3), "@color/" + prefix + "selected", divider, 2, 4);
            assertShape(input.item(4), "@color/" + prefix + "surface", divider, 2, 4);

            NodeList row = items(drawable("holo_row_selector" + suffix(theme)));
            assertEquals(5, row.getLength());
            assertEquals(disabled, attribute(row.item(0), "drawable"));
            assertShape(row.item(1), raised,
                    "@color/holo_accent", 4, 0);
            assertEquals("@color/" + prefix + "selected", attribute(row.item(2), "drawable"));
            assertEquals("@color/" + prefix + "selected", attribute(row.item(3), "drawable"));
            assertEquals("@color/" + prefix + "surface", attribute(row.item(4), "drawable"));

            assertShape(document("app/src/main/res/drawable/holo_panel_background"
                            + suffix(theme) + ".xml").getDocumentElement(),
                    "@color/" + prefix + "surface", divider, 2, 8);
        }
    }

    @Test
    public void inputSelectorStateOrderWinsForCombinedStates() throws Exception {
        for (String theme : new String[] {"dark", "light"}) {
            NodeList input = items(drawable("holo_input_selector" + suffix(theme)));
            for (boolean enabled : new boolean[] {false, true}) {
                for (boolean selected : new boolean[] {false, true}) {
                    for (boolean focused : new boolean[] {false, true}) {
                        for (boolean pressed : new boolean[] {false, true}) {
                            int expected = !enabled ? 0 : focused ? 1 : pressed ? 2 : selected ? 3 : 4;
                            assertEquals(theme + " input state match: enabled=" + enabled
                                            + ", selected=" + selected + ", focused=" + focused
                                            + ", pressed=" + pressed,
                                    expected, firstMatchingItem(input, enabled, selected, focused, pressed));
                        }
                    }
                }
            }
        }
    }

    @Test
    public void cardSelectorKeepsSelectedFillWhenFocused() throws Exception {
        for (String theme : new String[] {"dark", "light"}) {
            NodeList card = items(drawable("holo_card_selector" + suffix(theme)));
            for (boolean enabled : new boolean[] {false, true}) {
                for (boolean selected : new boolean[] {false, true}) {
                    for (boolean focused : new boolean[] {false, true}) {
                        for (boolean pressed : new boolean[] {false, true}) {
                            int expected = !enabled ? 0 : focused && selected ? 1
                                    : focused ? 2 : pressed ? 3 : selected ? 4 : 5;
                            assertEquals(theme + " card state match: enabled=" + enabled
                                            + ", selected=" + selected + ", focused=" + focused
                                            + ", pressed=" + pressed,
                                    expected, firstMatchingItem(card, enabled, selected, focused, pressed));
                        }
                    }
                }
            }
            assertShape(card.item(1), "@color/" + ("light".equals(theme)
                            ? "holo_light_" : "holo_") + "selected",
                    "@color/holo_accent", 4, 8);
            assertShape(card.item(4), "@color/" + ("light".equals(theme)
                            ? "holo_light_" : "holo_") + "selected",
                    "@color/holo_accent", 2, 8);
        }
    }

    @Test
    public void themesResolveAllWidgetBackgroundsAndPlayerStaysDark() throws Exception {
        Document attrs = xml(projectRoot().resolve("app/src/main/res/values/attrs.xml"));
        String[] names = {"holoButtonBackground", "holoImageButtonBackground", "holoCardBackground",
                "holoInputBackground", "holoRowBackground", "holoPanelBackground"};
        String[] resources = {"holo_button_selector", "holo_image_button_selector",
                "holo_card_selector", "holo_input_selector", "holo_row_selector",
                "holo_panel_background"};
        for (String name : names) {
            Element attr = namedElement(attrs, "attr", name);
            assertNotNull(name, attr);
            assertEquals("reference", attr.getAttribute("format"));
        }

        Document styles = xml(projectRoot().resolve("app/src/main/res/values/styles.xml"));
        String[] themes = {"AppTheme.HoloDark", "AppTheme.HoloLight", "PlayerTheme"};
        for (String theme : themes) {
            Element style = namedElement(styles, "style", theme);
            assertNotNull(theme, style);
            for (int i = 0; i < names.length; i++) {
                String expected = "@drawable/" + resources[i]
                        + ("AppTheme.HoloLight".equals(theme) ? "_light" : "");
                assertItem(style, names[i], expected);
            }
        }
    }

    @Test
    public void reusableLayoutsAndStylesUseTheExactHoloContracts() throws Exception {
        Path root = projectRoot();
        Document button = xml(root.resolve("app/src/main/res/layout/holo_button.xml"));
        assertEquals("TextView", button.getDocumentElement().getTagName());
        assertEquals("@style/Holo.Button", button.getDocumentElement().getAttribute("style"));
        assertEquals("112px", button.getDocumentElement().getAttribute("android:layout_height"));
        assertEquals("220px", button.getDocumentElement().getAttribute("android:minWidth"));

        Document icon = xml(root.resolve("app/src/main/res/layout/holo_image_button.xml"));
        assertEquals("ImageButton", icon.getDocumentElement().getTagName());
        assertEquals("@style/Holo.ImageButton", icon.getDocumentElement().getAttribute("style"));
        assertEquals("112px", icon.getDocumentElement().getAttribute("android:layout_width"));
        assertEquals("centerInside", icon.getDocumentElement().getAttribute("android:scaleType"));

        Document state = xml(root.resolve("app/src/main/res/layout/holo_state.xml"));
        assertEquals("LinearLayout", state.getDocumentElement().getTagName());
        assertEquals("120px", state.getDocumentElement().getAttribute("android:padding"));
        assertNotNull(namedElement(state, "ImageView", "state_icon"));
        assertNotNull(namedElement(state, "TextView", "state_text"));
        Element action = namedElement(state, "Button", "state_action");
        assertNotNull(action);
        assertEquals("gone", action.getAttribute("android:visibility"));

        Document styles = xml(root.resolve("app/src/main/res/values/styles.xml"));
        assertItem(namedElement(styles, "style", "Holo.Button"),
                "android:background", "?attr/holoButtonBackground");
        assertItem(namedElement(styles, "style", "Holo.Button"),
                "android:textSize", "40px");
        assertItem(namedElement(styles, "style", "Holo.ImageButton"),
                "android:background", "?attr/holoImageButtonBackground");
        assertItem(namedElement(styles, "style", "Holo.Input"),
                "android:textColorHint", "?attr/holoTextSecondary");
        assertItem(namedElement(styles, "style", "Holo.Body"),
                "android:textSize", "36px");
        assertItem(namedElement(styles, "style", "Holo.Secondary"),
                "android:textColor", "?attr/holoTextSecondary");
        assertItem(namedElement(styles, "style", "Holo.SectionTitle"),
                "android:textStyle", "bold");
        for (String name : new String[] {"Holo.Body", "Holo.Secondary", "Holo.SectionTitle"}) {
            Element style = namedElement(styles, "style", name);
            assertNotNull(name, style);
            assertTrue(name + " must explicitly disable implicit Holo parent inheritance",
                    style.hasAttribute("parent"));
            assertEquals("", style.getAttribute("parent"));
        }
    }

    @Test
    public void legacyStylesAndContentColorsUseThemeSemantics() throws Exception {
        Document styles = xml(projectRoot().resolve("app/src/main/res/values/styles.xml"));
        for (String name : new String[] {"PlayerControl", "TvButton", "TvBigText", "TvSmallText"}) {
            assertNull(name + " legacy alias must be removed", namedElement(styles, "style", name));
        }
        try (java.util.stream.Stream<Path> layouts = Files.list(
                projectRoot().resolve("app/src/main/res/layout"))) {
            for (Path layout : (Iterable<Path>) layouts::iterator) {
                if (!layout.toString().endsWith(".xml")) {
                    continue;
                }
                String source = new String(Files.readAllBytes(layout), StandardCharsets.UTF_8);
                // Match complete color tokens: Task 6 explicitly uses holo_surface_raised
                // for poster placeholders, which must not be mistaken for holo_surface.
                boolean fixedContentColor = java.util.regex.Pattern.compile(
                        "@color/holo_(?:text|text_secondary|surface|divider)(?![A-Za-z0-9_])")
                        .matcher(source).find();
                assertFalse(layout + " uses a fixed Holo content color", fixedContentColor);
            }
        }
    }

    @Test
    public void settingsPreferencesPreserveLegacyValueTypesDuringInflation() throws Exception {
        Document preferences = document("app/src/main/res/xml/preferences.xml");
        NodeList lists = preferences.getElementsByTagName("ListPreference");
        for (int i = 0; i < lists.getLength(); i++) {
            Element preference = (Element) lists.item(i);
            assertEquals(preference.getAttribute("android:key"), "false",
                    preference.getAttribute("android:persistent"));
        }

        Document arrays = document("app/src/main/res/values/arrays.xml");
        assertEquals("0", namedElement(arrays, "string-array", "language_values")
                .getElementsByTagName("item").item(0).getTextContent());
        assertEquals("1", namedElement(arrays, "string-array", "language_values")
                .getElementsByTagName("item").item(1).getTextContent());
        assertEquals("2", namedElement(arrays, "string-array", "language_values")
                .getElementsByTagName("item").item(2).getTextContent());
        assertEquals("dark", namedElement(arrays, "string-array", "theme_values")
                .getElementsByTagName("item").item(0).getTextContent());
        assertEquals("light", namedElement(arrays, "string-array", "theme_values")
                .getElementsByTagName("item").item(1).getTextContent());
    }

    @Test
    public void subtitleBrowserRowsUseASubtitleGlyph() throws Exception {
        String source = source("app/src/main/java/com/juying/medianest/ui/PlayerActivity.java");
        int start = source.indexOf("private View nasRow(");
        int end = source.indexOf("\n    private ", start + 1);
        String row = source.substring(start, end < 0 ? source.length() : end);
        assertTrue(row.contains("textGlyph(\"CC\", 32, 0xCCFFFFFF)"));
        assertFalse(row.contains("ic_menu_sort_alphabetically"));
    }

    @Test
    public void livePlayerLayoutUsesTheAddedSpacingDimensions() throws Exception {
        Document dimens = xml(projectRoot().resolve("app/src/main/res/values/dimens.xml"));
        String[] names = {"content_gap_small", "content_gap_medium", "content_gap_large",
                "player_control_h", "player_osd_h", "player_gap"};
        String[] values = {"24px", "32px", "80px", "104px", "280px", "32px"};
        for (int i = 0; i < names.length; i++) {
            Element dimen = namedElement(dimens, "dimen", names[i]);
            assertNotNull(names[i], dimen);
            assertEquals(names[i], values[i], dimen.getTextContent());
        }

        Document player = document("app/src/main/res/layout/activity_player_holo.xml");
        assertEquals("@dimen/content_gap_small", attribute(
                namedElement(player, "LinearLayout", "osd_header"), "padding"));
        assertEquals("@dimen/content_gap_medium", attribute(
                namedElement(player, "LinearLayout", "player_loading_indicator"), "padding"));
        assertEquals("@dimen/content_gap_large", attribute(
                namedElement(player, "LinearLayout", "osd_header"), "layout_marginLeft"));
        assertEquals("@dimen/player_osd_h", attribute(
                namedElement(player, "LinearLayout", "osd_panel"), "layout_height"));
        Element playPause = namedElement(player, "ImageButton", "player_play_pause");
        assertEquals("@dimen/player_control_h", attribute(playPause, "layout_width"));
        assertEquals("@dimen/player_control_h", attribute(playPause, "layout_height"));
        assertEquals("@dimen/player_gap", attribute(
                namedElement(player, "LinearLayout", "play_info_columns"), "layout_marginTop"));
    }

    @Test
    public void dialogActionRowUsesOnlyHoloButtonsAndKeepsNegativeOptional() throws Exception {
        Path path = projectRoot().resolve("app/src/main/res/layout/holo_dialog_actions.xml");
        assertTrue("Dialog must provide a custom action row", Files.exists(path));
        Document actions = xml(path);
        assertEquals("LinearLayout", actions.getDocumentElement().getTagName());
        assertEquals("horizontal", actions.getDocumentElement().getAttribute("android:orientation"));
        assertEquals("center", actions.getDocumentElement().getAttribute("android:gravity"));
        assertEquals(0, actions.getElementsByTagName("Button").getLength());

        Element positive = namedElement(actions, "TextView", "dialog_action_positive");
        Element negative = namedElement(actions, "TextView", "dialog_action_negative");
        assertNotNull(positive);
        assertNotNull(negative);
        for (Element action : new Element[] {positive, negative}) {
            assertEquals("TextView", action.getTagName());
            assertEquals("@style/Holo.Button", action.getAttribute("style"));
            assertEquals("112px", action.getAttribute("android:layout_height"));
            assertEquals("220px", action.getAttribute("android:minWidth"));
            assertEquals("40px", action.getAttribute("android:paddingLeft"));
            assertEquals("40px", action.getAttribute("android:paddingRight"));
        }
        assertEquals("gone", negative.getAttribute("android:visibility"));
        assertEquals("", positive.getAttribute("android:visibility"));
    }

    @Test
    public void uiUsesPlainBadgesAndPlatformModalDialogs() throws Exception {
        String source = source("app/src/main/java/com/juying/medianest/ui/Ui.java");
        assertFalse(source.contains("HoloWidgets"));
        assertFalse(source.contains("UiScale"));
        assertTrue(source.contains("new TextView(ctx)"));
        assertTrue(source.contains("android.util.TypedValue.COMPLEX_UNIT_SP, 12"));
        for (String method : new String[] {"info", "error", "fatal", "confirm"}) {
            int start = source.indexOf("AlertDialog " + method + "(");
            if (start < 0) {
                start = source.indexOf("void " + method + "(");
            }
            assertTrue(method + " signature", start >= 0);
            int body = source.indexOf('{', start);
            int nextMethod = source.indexOf("\n    public static", body);
            String implementation = source.substring(body,
                    nextMethod < 0 ? source.length() : nextMethod);
            assertTrue(method + " must use the platform builder", implementation.contains(
                    "new AlertDialog.Builder(ctx)"));
        }
        assertTrue(source.contains("OfficialScanDeviceActivity.class"));
        String factory = source("app/src/main/java/com/juying/medianest/ui/HoloWidgets.java");
        for (String signature : new String[] {
                "TextView text(Context context, int textRes)",
                "TextView button(Context context, int textRes, View.OnClickListener click)",
                "ImageButton iconButton(Context context, int iconRes, int descriptionRes,",
                "TextView badge(Context context, CharSequence value)",
                "View state(Context context, int iconRes, int textRes)",
                "int color(Context context, int attribute)",
                "void setBackground(View view, int attribute)",
                "AlertDialog dialog(Context context, int titleRes, CharSequence message,",
                "void makeFocusable(View view)"}) {
            assertTrue(signature, factory.contains(signature));
        }
        assertTrue(factory.contains("WeakHashMap<AlertDialog, View> TRIGGERS"));
        assertTrue(factory.contains("UiScale.wrapDialog(dialog);"));
        assertTrue(factory.contains("TRIGGERS.remove(dialog)"));
        assertTrue(factory.contains("restore.requestFocus();"));
    }

    @Test
    public void dialogFactoryReplacesStockButtonsWithHoloActions() throws Exception {
        String factory = source("app/src/main/java/com/juying/medianest/ui/HoloWidgets.java");
        assertFalse(factory.contains("setPositiveButton("));
        assertFalse(factory.contains("setNegativeButton("));
        assertTrue(factory.contains("R.layout.holo_dialog_actions"));
        assertTrue(factory.contains("R.id.dialog_action_positive"));
        assertTrue(factory.contains("R.id.dialog_action_negative"));
        assertTrue(factory.contains("positiveButton.setText(positiveRes);"));
        assertTrue(factory.contains("negativeButton.setText(negativeRes);"));
        assertTrue(factory.contains("if (negativeRes != 0)"));
        assertTrue(factory.contains("negativeButton.setVisibility(View.VISIBLE);"));
        assertTrue(factory.contains("bindDialogAction(positiveButton, positive, dialog);"));
        assertTrue(factory.contains("bindDialogAction(negativeButton, negative, dialog);"));
        assertTrue(factory.contains("dialog.dismiss();"));
        assertTrue(factory.contains("dialog.setCanceledOnTouchOutside(false);"));
        assertTrue(factory.contains("positiveButton.requestFocus();"));
        assertTrue(factory.contains("Activity activity = findActivity(context);"));
    }

    @Test
    public void dialogActionsAreLookedUpAndBoundOnlyInTheShowListener() throws Exception {
        String factory = source("app/src/main/java/com/juying/medianest/ui/HoloWidgets.java");
        int methodStart = factory.indexOf("public static AlertDialog dialog(");
        assertTrue("dialog factory", methodStart >= 0);
        int methodEnd = factory.indexOf("\n    private static void bindDialogAction(", methodStart);
        assertTrue("dialog action binder", methodEnd > methodStart);
        String method = factory.substring(methodStart, methodEnd);
        int showListener = method.indexOf("dialog.setOnShowListener(");
        int dismissListener = method.indexOf("dialog.setOnDismissListener(");
        assertTrue("dialog show listener", showListener >= 0);
        assertTrue("dialog dismiss listener", dismissListener > showListener);
        String onShow = method.substring(showListener, dismissListener);
        String[] showTimeOperations = {
                "dialog.findViewById(R.id.dialog_action_positive)",
                "dialog.findViewById(R.id.dialog_action_negative)",
                "makeFocusable(positiveButton)",
                "makeFocusable(negativeButton)",
                "positiveButton.setText(positiveRes)",
                "bindDialogAction(positiveButton, positive, dialog)",
                "negativeButton.setText(negativeRes)",
                "negativeButton.setVisibility(View.VISIBLE)",
                "bindDialogAction(negativeButton, negative, dialog)",
                "positiveButton.requestFocus()"
        };
        for (String operation : showTimeOperations) {
            assertTrue("must run after content installation: " + operation,
                    onShow.contains(operation));
            assertFalse("must not access dialog content before show: " + operation,
                    method.substring(0, showListener).contains(operation));
        }
    }

    @Test
    public void triggerActivityLookupUnwrapsNestedContextWrappers() {
        Activity activity = new Activity();
        Context wrapped = new TestContextWrapper(new TestContextWrapper(activity));
        assertSame(activity, HoloWidgets.findActivity(wrapped));
    }

    @Test
    public void triggerActivityLookupReturnsNullWithoutAnActivity() {
        assertNull(HoloWidgets.findActivity(null));
        assertNull(HoloWidgets.findActivity(new TestContextWrapper(null)));
    }

    private static final class TestContextWrapper extends ContextWrapper {
        private final Context base;

        TestContextWrapper(Context base) {
            super(base);
            this.base = base;
        }

        @Override
        public Context getBaseContext() {
            return base;
        }
    }

    private static int firstMatchingItem(NodeList items, boolean enabled,
                                         boolean selected, boolean focused, boolean pressed) {
        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);
            if (matches(item, "state_enabled", enabled)
                    && matches(item, "state_selected", selected)
                    && matches(item, "state_focused", focused)
                    && matches(item, "state_pressed", pressed)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean matches(Element item, String state, boolean value) {
        String expected = item.getAttribute("android:" + state);
        return expected.isEmpty() || Boolean.parseBoolean(expected) == value;
    }

    private static void assertShape(Object item, String fill, String stroke, int width, int radius) {
        Element element = item instanceof Document
                ? ((Document) item).getDocumentElement() : (Element) item;
        Element shape = "shape".equals(element.getTagName())
                ? element : (Element) element.getElementsByTagName("shape").item(0);
        assertNotNull(shape);
        Element solid = (Element) shape.getElementsByTagName("solid").item(0);
        Element strokeElement = (Element) shape.getElementsByTagName("stroke").item(0);
        assertEquals(fill, solid.getAttribute("android:color"));
        assertEquals(stroke, strokeElement.getAttribute("android:color"));
        assertEquals(width + "px", strokeElement.getAttribute("android:width"));
        NodeList cornerElements = shape.getElementsByTagName("corners");
        if (radius == 0) {
            assertEquals(0, cornerElements.getLength());
        } else {
            Element corners = (Element) cornerElements.item(0);
            assertNotNull(corners);
            assertEquals(radius + "px", corners.getAttribute("android:radius"));
        }
    }

    private static NodeList items(Path drawable) throws Exception {
        return xml(drawable).getElementsByTagName("item");
    }

    private static Path drawable(String name) {
        return projectRoot().resolve("app/src/main/res/drawable/" + name + ".xml");
    }

    private static String suffix(String theme) {
        return "light".equals(theme) ? "_light" : "";
    }

    private static String attribute(Object item, String name) {
        return ((Element) item).getAttribute("android:" + name);
    }

    private static Element namedElement(Document document, String tag, String name) {
        NodeList elements = document.getElementsByTagName(tag);
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (name.equals(element.getAttribute("name"))
                    || ("@+id/" + name).equals(element.getAttribute("android:id"))) {
                return element;
            }
        }
        return null;
    }

    private static void assertItem(Element parent, String name, String expected) {
        assertNotNull(parent);
        NodeList items = parent.getElementsByTagName("item");
        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);
            if (name.equals(item.getAttribute("name"))) {
                assertEquals(name, expected, item.getTextContent());
                return;
            }
        }
        throw new AssertionError("Missing item: " + name);
    }

    private static Document xml(Path path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(path.toFile());
    }

    private static Document document(String path) throws Exception {
        return xml(projectRoot().resolve(path));
    }

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(projectRoot().resolve(path)), StandardCharsets.UTF_8);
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
