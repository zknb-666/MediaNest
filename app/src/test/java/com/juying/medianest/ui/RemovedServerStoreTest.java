package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class RemovedServerStoreTest {
    @Test
    public void savedTombstonesSurviveStoreRecreationAndStayNormalized() {
        MemoryPreferences prefs = new MemoryPreferences();
        RemovedServerStore first = new RemovedServerStore(prefs);
        first.save(new HashSet<String>(Arrays.asList(
                " HTTP://Example.COM:5666/ ", "http://example.com:5666", "")));

        RemovedServerStore recreated = new RemovedServerStore(prefs);
        Set<String> loaded = recreated.load();

        assertEquals(1, loaded.size());
        assertTrue(ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                loaded, "http://example.com:5666"));
        assertFalse(ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                loaded, "http://other.example:5666"));
    }

    @Test
    public void loadedTombstonesAreASnapshotAndExplicitReaddClearsPersistence() {
        MemoryPreferences prefs = new MemoryPreferences();
        RemovedServerStore store = new RemovedServerStore(prefs);
        store.save(new HashSet<String>(Arrays.asList("http://example.com:5666")));

        Set<String> loaded = store.load();
        loaded.clear();
        assertTrue(ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                store.load(), "http://example.com:5666"));

        Set<String> allowed = store.load();
        ServerRemovalPolicy.allowDiscoveryUrl(allowed, "HTTP://EXAMPLE.COM:5666/");
        store.save(allowed);

        assertTrue(new RemovedServerStore(prefs).load().isEmpty());
    }

    private static final class MemoryPreferences implements SharedPreferences {
        private final Map<String, Object> values = new HashMap<String, Object>();

        public Map<String, ?> getAll() { return new HashMap<String, Object>(values); }
        public String getString(String key, String defValue) {
            return values.containsKey(key) ? (String) values.get(key) : defValue;
        }
        @SuppressWarnings("unchecked")
        public Set<String> getStringSet(String key, Set<String> defValues) {
            return values.containsKey(key)
                    ? new HashSet<String>((Set<String>) values.get(key)) : defValues;
        }
        public int getInt(String key, int defValue) {
            return values.containsKey(key) ? ((Integer) values.get(key)).intValue() : defValue;
        }
        public long getLong(String key, long defValue) {
            return values.containsKey(key) ? ((Long) values.get(key)).longValue() : defValue;
        }
        public float getFloat(String key, float defValue) {
            return values.containsKey(key) ? ((Float) values.get(key)).floatValue() : defValue;
        }
        public boolean getBoolean(String key, boolean defValue) {
            return values.containsKey(key) ? ((Boolean) values.get(key)).booleanValue() : defValue;
        }
        public boolean contains(String key) { return values.containsKey(key); }
        public Editor edit() { return new MemoryEditor(); }
        public void registerOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener listener) { }
        public void unregisterOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener listener) { }

        private final class MemoryEditor implements Editor {
            private final Map<String, Object> pending = new HashMap<String, Object>();
            private boolean clear;
            public Editor putString(String key, String value) {
                pending.put(key, value); return this;
            }
            public Editor putStringSet(String key, Set<String> values) {
                pending.put(key, new HashSet<String>(values)); return this;
            }
            public Editor putInt(String key, int value) {
                pending.put(key, Integer.valueOf(value)); return this;
            }
            public Editor putLong(String key, long value) {
                pending.put(key, Long.valueOf(value)); return this;
            }
            public Editor putFloat(String key, float value) {
                pending.put(key, Float.valueOf(value)); return this;
            }
            public Editor putBoolean(String key, boolean value) {
                pending.put(key, Boolean.valueOf(value)); return this;
            }
            public Editor remove(String key) {
                pending.put(key, null); return this;
            }
            public Editor clear() {
                clear = true; return this;
            }
            public boolean commit() {
                if (clear) values.clear();
                for (Map.Entry<String, Object> item : pending.entrySet()) {
                    if (item.getValue() == null) values.remove(item.getKey());
                    else values.put(item.getKey(), item.getValue());
                }
                return true;
            }
            public void apply() { commit(); }
        }
    }
}
