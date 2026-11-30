package com.juying.medianest.ui;

import android.view.KeyEvent;
import android.view.View;

import java.util.List;

public final class HoloFocus {
    private HoloFocus() {
    }

    public static int direction(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            return GridNavigation.LEFT;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return GridNavigation.RIGHT;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            return GridNavigation.UP;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            return GridNavigation.DOWN;
        }
        return -1;
    }

    public static boolean isFocusTarget(View view) {
        return view != null && view.getVisibility() == View.VISIBLE
                && view.isEnabled() && view.isFocusable();
    }

    public static int focusId(View target, View fallback) {
        View resolved = isFocusTarget(target) ? target : fallback;
        return resolved == null ? View.NO_ID : resolved.getId();
    }

    public static boolean requestFocus(View target) {
        return isFocusTarget(target) && target.requestFocus();
    }

    public static void linkGrid(List<List<View>> rows, View above, View below,
                                boolean wrapHorizontal) {
        if (rows == null) {
            return;
        }
        int nextId = 0x70000000;
        for (List<View> row : rows) {
            if (row == null) {
                continue;
            }
            for (View view : row) {
                if (view != null) {
                    view.setId(nextId++);
                    view.setFocusable(true);
                    view.setFocusableInTouchMode(true);
                }
            }
        }
        for (int r = 0; r < rows.size(); r++) {
            List<View> row = rows.get(r);
            if (row == null) {
                continue;
            }
            for (int c = 0; c < row.size(); c++) {
                View view = row.get(c);
                if (view == null) {
                    continue;
                }
                View left = c > 0 ? row.get(c - 1) : null;
                View right = c + 1 < row.size() ? row.get(c + 1) : null;
                if (wrapHorizontal && left == null && r > 0) {
                    List<View> previous = rows.get(r - 1);
                    if (previous != null && !previous.isEmpty()) {
                        left = previous.get(previous.size() - 1);
                    }
                }
                if (wrapHorizontal && right == null && r + 1 < rows.size()) {
                    List<View> next = rows.get(r + 1);
                    if (next != null && !next.isEmpty()) {
                        right = next.get(0);
                    }
                }
                view.setNextFocusLeftId(focusId(left, view));
                view.setNextFocusRightId(focusId(right, view));
                View up = verticalTarget(rows, r - 1, c, above);
                View down = verticalTarget(rows, r + 1, c, below);
                view.setNextFocusUpId(focusId(up, view));
                view.setNextFocusDownId(focusId(down, view));
            }
        }
    }

    private static View verticalTarget(List<List<View>> rows, int row, int column, View fallback) {
        if (row >= 0 && row < rows.size()) {
            List<View> targetRow = rows.get(row);
            if (targetRow != null && !targetRow.isEmpty()) {
                return targetRow.get(Math.min(column, targetRow.size() - 1));
            }
        }
        return fallback;
    }
}
