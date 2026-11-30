package com.juying.medianest.ui;

public final class GridNavigation {
    public static final int LEFT = 0;
    public static final int RIGHT = 1;
    public static final int UP = 2;
    public static final int DOWN = 3;

    private GridNavigation() {
    }

    public static int move(int index, int count, int columns, int direction) {
        if (count <= 0 || columns <= 0 || index < 0 || index >= count) {
            return -1;
        }
        if (direction == LEFT) {
            return index > 0 ? index - 1 : -1;
        }
        if (direction == RIGHT) {
            return index + 1 < count ? index + 1 : -1;
        }
        if (direction == UP) {
            return index >= columns ? index - columns : -1;
        }
        if (direction == DOWN) {
            return index + columns < count ? index + columns : -1;
        }
        return -1;
    }

    public static int moveWithoutRowWrap(int index, int count, int columns, int direction) {
        int next = move(index, count, columns, direction);
        if (next >= 0 && (direction == LEFT || direction == RIGHT)
                && next / columns != index / columns) {
            return -1;
        }
        return next;
    }
}
