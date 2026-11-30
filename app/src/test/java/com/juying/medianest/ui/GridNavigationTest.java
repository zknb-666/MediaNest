package com.juying.medianest.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class GridNavigationTest {
    @Test
    public void leftAndRightContinueAcrossRowsWithoutWrapping() {
        assertEquals(3, GridNavigation.move(4, 10, 5, GridNavigation.LEFT));
        assertEquals(5, GridNavigation.move(4, 10, 5, GridNavigation.RIGHT));
        assertEquals(-1, GridNavigation.move(0, 10, 5, GridNavigation.LEFT));
        assertEquals(-1, GridNavigation.move(9, 10, 5, GridNavigation.RIGHT));
    }

    @Test
    public void upAndDownUseFixedColumns() {
        assertEquals(2, GridNavigation.move(7, 10, 5, GridNavigation.UP));
        assertEquals(9, GridNavigation.move(4, 10, 5, GridNavigation.DOWN));
        assertEquals(-1, GridNavigation.move(2, 10, 5, GridNavigation.UP));
        assertEquals(-1, GridNavigation.move(8, 10, 5, GridNavigation.DOWN));
    }

    @Test
    public void emptyOrInvalidGridStaysSafe() {
        assertEquals(-1, GridNavigation.move(0, 0, 5, GridNavigation.RIGHT));
        assertEquals(-1, GridNavigation.move(-1, 10, 5, GridNavigation.DOWN));
        assertEquals(-1, GridNavigation.move(10, 10, 5, GridNavigation.LEFT));
        assertEquals(-1, GridNavigation.move(0, 10, 0, GridNavigation.RIGHT));
    }

    @Test
    public void rowBoundedHorizontalMovementStopsAtBothEdges() {
        assertEquals(3, GridNavigation.moveWithoutRowWrap(4, 10, 5, GridNavigation.LEFT));
        assertEquals(-1, GridNavigation.moveWithoutRowWrap(5, 10, 5, GridNavigation.LEFT));
        assertEquals(4, GridNavigation.moveWithoutRowWrap(3, 10, 5, GridNavigation.RIGHT));
        assertEquals(-1, GridNavigation.moveWithoutRowWrap(4, 10, 5, GridNavigation.RIGHT));
        assertEquals(-1, GridNavigation.moveWithoutRowWrap(9, 10, 5, GridNavigation.RIGHT));
    }

    @Test
    public void rowBoundedMovementKeepsFixedColumnVerticalNavigation() {
        assertEquals(2, GridNavigation.moveWithoutRowWrap(7, 10, 5, GridNavigation.UP));
        assertEquals(9, GridNavigation.moveWithoutRowWrap(4, 10, 5, GridNavigation.DOWN));
        assertEquals(-1, GridNavigation.moveWithoutRowWrap(2, 10, 5, GridNavigation.UP));
        assertEquals(-1, GridNavigation.moveWithoutRowWrap(8, 10, 5, GridNavigation.DOWN));
    }
}
