package com.juying.medianest.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class ThemeChoiceTest {
    @Test
    public void missingOrCorruptValueFallsBackToDark() {
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode(null));
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode(""));
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode("material-light"));
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode("999"));
    }

    @Test
    public void onlyStableKeysAreAccepted() {
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode("dark"));
        assertEquals(ThemeChoice.LIGHT, ThemeChoice.decode("light"));
        assertEquals("dark", ThemeChoice.DARK.key());
        assertEquals("light", ThemeChoice.LIGHT.key());
    }
}
