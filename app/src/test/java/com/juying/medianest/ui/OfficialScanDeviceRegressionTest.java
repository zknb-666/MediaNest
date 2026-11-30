package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class OfficialScanDeviceRegressionTest {
    @Test
    public void serverPickerUsesNativeListViewAndKeepsTombstoneFiltering() throws Exception {
        String source = activitySource();
        assertTrue(source.contains("extends PlatformActivity"));
        assertTrue(source.contains("setContentView(R.layout.activity_server_native);"));
        assertTrue(source.contains("ListView serverList"));
        assertTrue(source.contains("serverList.setOnItemClickListener"));
        assertTrue(source.contains("removedServers.save(removedDiscoveryUrls);"));
        assertTrue(source.contains("ServerRemovalPolicy.removeAccountsForUrl(accounts, entry.baseUrl);"));
        assertFalse(source.contains("DesignCanvasLayout"));
        assertFalse(source.contains("HoloFocus"));
        assertFalse(source.contains("GridMetrics"));
    }

    @Test
    public void refreshRebuildsTheNativeAdapterForTheCurrentEntryCount() throws Exception {
        String refresh = method(activitySource(), "private void refreshCards(");
        assertTrue(refresh.contains("entries = collect();"));
        assertTrue(refresh.contains("serverList.setAdapter(new Adapters.ServerAdapter("));
    }

    @Test
    public void manualEntriesWithoutAnAccountCanBeRemoved() throws Exception {
        String source = activitySource();
        assertTrue(source.contains("serverList.setOnItemLongClickListener"));
        assertTrue(source.contains("showRemoveDialog(entries.get(position));"));
        String remove = method(source, "private void showRemoveDialog(");
        assertTrue(remove.contains("if (!entry.manual)"));
    }

    @Test
    public void removingAnEntryAlsoDeletesItsDiscoveredRecord() throws Exception {
        String remove = method(activitySource(), "private void removeEntry(");
        assertTrue(remove.contains("bundle.discovered.remove(i);"));
        int save = remove.indexOf("store.save(bundle);");
        int refresh = remove.indexOf("refreshCards(null);");
        assertTrue(save >= 0 && refresh > save);
    }

    @Test
    public void manualAddResultRefreshesCardsBeforeOpeningLogin() throws Exception {
        String result = method(activitySource(), "protected void onActivityResult(");
        int refresh = result.indexOf("refreshCards(null);");
        int login = result.indexOf("openLogin(baseUrl, name, mode, method);");
        assertTrue(refresh >= 0 && login > refresh);
    }

    @Test
    public void tombstonesLoadFromUiOwnedPreferencesBeforeCardsAreBuilt() throws Exception {
        String create = method(activitySource(), "protected void onCreate(");
        assertTrue(create.contains("removedServers = new RemovedServerStore(this);"));
        assertTrue(create.contains("removedDiscoveryUrls.addAll(removedServers.load());"));
        int load = create.indexOf("removedDiscoveryUrls.addAll(removedServers.load());");
        int build = create.indexOf("setContentView(R.layout.activity_server_native);");
        assertTrue(load >= 0 && build > load);
    }

    @Test
    public void collectFiltersTombstonedAccountsCurrentAndDiscoveredServers() throws Exception {
        String collect = method(activitySource(), "private List<Entry> collect(");
        int checks = 0;
        int from = 0;
        String call = "ServerRemovalPolicy.isDiscoveryUrlSuppressed(";
        while ((from = collect.indexOf(call, from)) >= 0) {
            checks++;
            from += call.length();
        }
        assertTrue("accounts, current config, and discovered records must all be filtered", checks >= 3);
    }

    @Test
    public void discoveryFiltersTombstonedSeedsAndRejectsQueuedCallbacksFromOldRuns() throws Exception {
        String discovery = method(activitySource(), "private void startDiscovery(");
        assertTrue(discovery.contains("final int generation = ++discoveryGeneration;"));
        assertTrue(discovery.contains("generation != discoveryGeneration"));
        assertTrue(discovery.contains("ServerRemovalPolicy.filterSuppressed(\n                bundle.discovered, removedDiscoveryUrls)"));
        assertTrue(discovery.contains("discoveryConfig.baseUrl = \"\";"));
        int found = discovery.indexOf("public void onFound(");
        int done = discovery.indexOf("public void onDone(");
        assertTrue(found >= 0 && done > found);
        assertTrue(discovery.substring(found, done).contains(
                "ServerRemovalPolicy.isDiscoveryUrlSuppressed("));
        assertTrue(discovery.substring(done).contains(
                "ServerRemovalPolicy.filterSuppressed(\n                                result, removedDiscoveryUrls)"));
    }

    @Test
    public void removalDeletesEveryAccountAtTheNormalizedUrlAndPersistsTombstoneFirst() throws Exception {
        String remove = method(activitySource(), "private void removeEntry(");
        assertTrue(remove.contains("ServerRemovalPolicy.removeAccountsForUrl(accounts, entry.baseUrl);"));
        assertFalse(remove.contains("accountStore.same("));
        assertTrue(remove.contains("removedServers.save(removedDiscoveryUrls);"));
        assertTrue(remove.contains("ServerRemovalPolicy.clearCurrentConnection(cfg, entry.baseUrl);"));
        int tombstone = remove.indexOf("removedServers.save(removedDiscoveryUrls);");
        int accounts = remove.indexOf("accountStore.save(accounts);");
        assertTrue(tombstone >= 0 && accounts > tombstone);
    }

    @Test
    public void discoveryCompletionPurgesTombstonedRecordsBeforeSaving() throws Exception {
        String discovery = method(activitySource(), "private void startDiscovery(");
        String purge = "bundle.discovered = ServerRemovalPolicy.filterSuppressed(";
        assertTrue(discovery.contains(purge));
        int save = discovery.indexOf("store.save(bundle);");
        assertTrue(save > discovery.indexOf(purge));
    }

    @Test
    public void onlySuccessfulManualReaddClearsThePersistedTombstone() throws Exception {
        String source = activitySource();
        String result = method(source, "protected void onActivityResult(");
        assertTrue(result.contains("resultCode == RESULT_OK"));
        assertTrue(result.contains("ServerRemovalPolicy.allowDiscoveryUrl(removedDiscoveryUrls, baseUrl);"));
        assertTrue(result.contains("removedServers.save(removedDiscoveryUrls);"));
        int allow = result.indexOf("ServerRemovalPolicy.allowDiscoveryUrl(removedDiscoveryUrls, baseUrl);");
        int save = result.indexOf("removedServers.save(removedDiscoveryUrls);");
        assertTrue(allow >= 0 && save > allow);
        int allows = 0;
        int from = 0;
        while ((from = source.indexOf("ServerRemovalPolicy.allowDiscoveryUrl(", from)) >= 0) {
            allows++;
            from += "ServerRemovalPolicy.allowDiscoveryUrl(".length();
        }
        assertEquals("tombstones must not be cleared by ordinary lifecycle callbacks", 1, allows);
    }

    @Test
    public void destroyInvalidatesQueuedDiscoveryCallbacks() throws Exception {
        String destroy = method(activitySource(), "protected void onDestroy(");
        assertTrue(destroy.contains("discoveryGeneration++;"));
        int invalidate = destroy.indexOf("discoveryGeneration++;");
        int cancel = destroy.indexOf("discovery.cancel();");
        assertTrue(invalidate >= 0 && cancel > invalidate);
    }

    @Test
    public void tombstoneStoreUsesPrivatePreferencesAndNormalizedUrlSnapshots() throws Exception {
        String store = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/RemovedServerStore.java"));
        assertTrue(store.contains("getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)"));
        assertTrue(store.contains("ServerRemovalPolicy.normalizeUrls("));
        assertTrue(store.contains("putStringSet(KEY, new HashSet<String>(normalized))"));
        assertTrue(store.contains(".commit();"));
        assertTrue(store.contains("new HashSet<String>(stored)"));
    }

    private static String activitySource() throws Exception {
        return source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/OfficialScanDeviceActivity.java"));
    }

    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(signature, start >= 0);
        int body = source.indexOf('{', start);
        assertTrue(signature + " body", body >= 0);
        int depth = 0;
        for (int i = body; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        throw new AssertionError(signature + " is not closed");
    }

    private static String source(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static Path projectRoot() {
        Path root = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.exists(root.resolve("settings.gradle"))) {
            root = root.getParent();
        }
        if (root == null) {
            throw new AssertionError("settings.gradle not found");
        }
        return root;
    }
}
