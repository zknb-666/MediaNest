package com.juying.medianest.ui;

/** Pure search input and focus rules kept independent of Android for JVM tests. */
final class SearchPolicy {
    static final int MAX_QUERY_LENGTH = 40;

    private SearchPolicy() {
    }

    static boolean append(StringBuilder query, char key) {
        if (query == null || query.length() >= MAX_QUERY_LENGTH) {
            return false;
        }
        query.append(key);
        return true;
    }

    static boolean shouldFocusResults(boolean historyVisible, boolean resultsVisible,
                                      int resultCount) {
        return !historyVisible && resultsVisible && resultCount > 0;
    }

    static boolean hasPoster(String posterPath) {
        return posterPath != null && posterPath.length() > 0;
    }
}
