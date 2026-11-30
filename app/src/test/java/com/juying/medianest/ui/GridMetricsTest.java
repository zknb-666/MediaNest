package com.juying.medianest.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class GridMetricsTest {
    @Test
    public void shortGridsKeepTheScrollViewportHeight() {
        assertEquals(976, GridMetrics.height(0, 5, 440, 32, 30, 976));
        assertEquals(976, GridMetrics.height(1, 5, 440, 32, 30, 976));
        assertEquals(976, GridMetrics.height(6, 5, 440, 32, 30, 976));
    }

    @Test
    public void heightGrowsWhenAnotherCardRowBecomesNecessary() {
        assertEquals(2358, GridMetrics.height(25, 5, 440, 32, 30, 976));
        assertEquals(2830, GridMetrics.height(26, 5, 440, 32, 30, 976));
    }
}
