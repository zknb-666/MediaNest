package com.juying.medianest.ui;

public enum ThemeChoice {
    DARK("dark"),
    LIGHT("light");

    private final String key;

    ThemeChoice(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public static ThemeChoice decode(String value) {
        if ("light".equals(value)) {
            return LIGHT;
        }
        return DARK;
    }
}
