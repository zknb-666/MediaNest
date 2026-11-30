package com.juying.medianest.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class CanvasMetricsTest {
    @Test
    public void fullHdWithoutInsetKeepsOneToOneScale() {
        CanvasMetrics m = new CanvasMetrics(1920, 1080, 0);
        assertEquals(1f, m.scale(), 0.0001f);
        assertEquals(0, m.offsetX());
        assertEquals(0, m.offsetY());
    }

    @Test
    public void sevenTwentyUsesOnlyHeightBelowActionBar() {
        CanvasMetrics m = new CanvasMetrics(1280, 720, 64);
        assertEquals(656f / 1080f, m.scale(), 0.0001f);
        assertEquals(57, m.offsetX());
        assertEquals(64, m.offsetY());
        assertEquals(1223, m.toScreenX(1920));
    }

    @Test
    public void fullHdSubtractsActualActionBarHeight() {
        CanvasMetrics m = new CanvasMetrics(1920, 1080, 144);
        assertEquals(936f / 1080f, m.scale(), 0.0001f);
        assertEquals(128, m.offsetX());
        assertEquals(144, m.offsetY());
        assertTrue(Math.abs(1080 - m.toScreenY(1080)) <= 1);
    }

    @Test
    public void fourKRemainsUniformlyScaledBelowActionBar() {
        CanvasMetrics m = new CanvasMetrics(3840, 2160, 288);
        assertEquals(1872f / 1080f, m.scale(), 0.0001f);
        assertEquals(256, m.offsetX());
        assertEquals(288, m.offsetY());
        assertTrue(Math.abs(2160 - m.toScreenY(1080)) <= 1);
    }

    @Test
    public void invalidInsetCannotProduceNegativeAvailableHeight() {
        CanvasMetrics m = new CanvasMetrics(1920, 1080, 2000);
        assertTrue(m.scale() > 0f);
        assertEquals(2000, m.offsetY());
    }
}
