package com.juying.medianest.ui;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** UI-owned persistence for servers removed from the picker. */
final class RemovedServerStore {
    static final String PREFS_NAME = "medianest_removed_servers";
    static final String KEY = "removed_urls";

    private final SharedPreferences prefs;

    RemovedServerStore(Context context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    RemovedServerStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    Set<String> load() {
        Set<String> stored = prefs.getStringSet(KEY, null);
        return ServerRemovalPolicy.normalizeUrls(stored == null
                ? null : new HashSet<String>(stored));
    }

    void save(Set<String> urls) {
        Set<String> normalized = ServerRemovalPolicy.normalizeUrls(urls);
        prefs.edit().putStringSet(KEY, new HashSet<String>(normalized)).commit();
    }
}
