package com.juying.medianest.ui;

/**
 * Tracks the single in-flight home load and the latest category requested while it runs.
 * Kept independent of Android so request reconciliation can be verified on the JVM.
 */
final class HomeLoadState {
    private int generation;
    private boolean loading;
    private String activeCategory;
    private String pendingCategory;

    boolean begin(String category) {
        if (loading) {
            // Returning to the active category makes any superseded queued category obsolete.
            pendingCategory = category.equals(activeCategory) ? null : category;
            return false;
        }
        loading = true;
        activeCategory = category;
        pendingCategory = null;
        generation++;
        return true;
    }

    int generation() {
        return generation;
    }

    boolean isLoading() {
        return loading;
    }

    boolean isCurrent(int token, String category, String currentCategory) {
        // Metadata arrives after the main load has finished, so activeCategory is already clear.
        return token == generation && category.equals(currentCategory);
    }

    boolean finish(int token) {
        if (token != generation) {
            return false;
        }
        loading = false;
        activeCategory = null;
        return true;
    }

    String takePending() {
        String category = pendingCategory;
        pendingCategory = null;
        return category;
    }

    void invalidate() {
        generation++;
        loading = false;
        activeCategory = null;
        pendingCategory = null;
    }
}
