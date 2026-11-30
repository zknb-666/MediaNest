package com.juying.medianest.ui;

public final class CanvasMetrics {
    public static final int DESIGN_WIDTH = 1920;
    public static final int DESIGN_HEIGHT = 1080;

    private final float scale;
    private final int offsetX;
    private final int offsetY;

    public CanvasMetrics(int screenWidth, int screenHeight, int topInset) {
        int safeWidth = Math.max(1, screenWidth);
        int safeHeight = Math.max(1, screenHeight);
        int safeInset = Math.max(0, topInset);
        int availableHeight = Math.max(1, safeHeight - safeInset);
        float widthScale = safeWidth / (float) DESIGN_WIDTH;
        float heightScale = availableHeight / (float) DESIGN_HEIGHT;
        scale = Math.max(0.0001f, Math.min(widthScale, heightScale));
        offsetX = Math.round((safeWidth - DESIGN_WIDTH * scale) / 2f);
        offsetY = safeInset + Math.round((availableHeight - DESIGN_HEIGHT * scale) / 2f);
    }

    public float scale() {
        return scale;
    }

    public int offsetX() {
        return offsetX;
    }

    public int offsetY() {
        return offsetY;
    }

    public int designWidth() {
        return DESIGN_WIDTH;
    }

    public int designHeight() {
        return DESIGN_HEIGHT;
    }

    public float toDesignX(float screenX) {
        return (screenX - offsetX) / scale;
    }

    public float toDesignY(float screenY) {
        return (screenY - offsetY) / scale;
    }

    public int toScreenX(float designX) {
        return Math.round(offsetX + designX * scale);
    }

    public int toScreenY(float designY) {
        return Math.round(offsetY + designY * scale);
    }
}
