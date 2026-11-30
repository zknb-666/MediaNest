package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class SearchPolicyTest {
    @Test
    public void appendKeyStopsAtFortyCharacters() {
        StringBuilder query = new StringBuilder();

        for (int i = 0; i < 40; i++) {
            assertTrue(SearchPolicy.append(query, 'a'));
        }
        assertEquals(40, query.length());
        assertFalse(SearchPolicy.append(query, 'b'));
        assertEquals(40, query.length());
    }

    @Test
    public void keyboardRightLeavesForResultsOnlyWhenResultsAreVisible() {
        assertFalse(SearchPolicy.shouldFocusResults(true, false, 4));
        assertFalse(SearchPolicy.shouldFocusResults(true, true, 4));
        assertFalse(SearchPolicy.shouldFocusResults(false, true, 0));
        assertTrue(SearchPolicy.shouldFocusResults(false, true, 4));
    }

    @Test
    public void missingPosterRequiresImageStateReset() {
        assertFalse(SearchPolicy.hasPoster(null));
        assertFalse(SearchPolicy.hasPoster(""));
        assertTrue(SearchPolicy.hasPoster("/poster.webp"));
    }

    @Test
    public void logoOutlineContrastsWithLogoInsteadOfBlindlyFollowingTheme() {
        assertEquals(0xFF000000,
                ImageLoader.contrastingOutline(245 * 255, 255, 0xFFFFFFFF));
        assertEquals(0xFFFFFFFF,
                ImageLoader.contrastingOutline(24 * 255, 255, 0xFF000000));
        assertEquals(0xFF000000,
                ImageLoader.contrastingOutline(0, 0, 0xFF000000));
    }

    @Test
    public void darkLogoWithLightAntialiasingUsesWhiteOutline() {
        int[] pixels = new int[25];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0x28FFFFFF;
        }
        for (int y = 1; y < 4; y++) {
            for (int x = 1; x < 4; x++) {
                pixels[y * 5 + x] = 0xFF202020;
            }
        }

        assertEquals(0xFFFFFFFF, ImageLoader.outlineColorForPixels(pixels, 0xFF000000));
    }

    @Test
    public void imageLoadCompletionOnlyAppliesToTheCurrentTag() {
        assertTrue(ImageLoader.isCurrentLoad("https://example/poster", "https://example/poster"));
        assertFalse(ImageLoader.isCurrentLoad(null, "https://example/poster"));
        assertFalse(ImageLoader.isCurrentLoad("https://example/old", "https://example/poster"));
        assertFalse(ImageLoader.isCurrentLoad("https://example/poster", null));
    }
}
