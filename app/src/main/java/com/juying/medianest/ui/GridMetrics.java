package com.juying.medianest.ui;

/** Pure sizing helpers for fixed-card grids. */
final class GridMetrics {
    private GridMetrics() {
    }

    static int height(int cardCount, int columns, int cardHeight, int gap,
            int topInset, int minimumHeight) {
        if (cardCount <= 0 || columns <= 0) {
            return Math.max(0, minimumHeight);
        }
        int rows = (cardCount + columns - 1) / columns;
        return Math.max(minimumHeight,
                topInset + rows * (cardHeight + gap) - gap);
    }
}
