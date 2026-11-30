package com.juying.medianest.ui;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.model.ServerConfig;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Pure state rules for removing a server without stale discovery re-adding it. */
final class ServerRemovalPolicy {
    private ServerRemovalPolicy() {
    }

    static boolean hasCollectableCurrentServer(ServerConfig cfg) {
        return cfg != null && cfg.baseUrl != null && cfg.baseUrl.trim().length() > 0;
    }

    static boolean clearCurrentConnection(ServerConfig cfg, String removedBaseUrl) {
        String removed = normalize(removedBaseUrl);
        if (cfg == null || removed.length() == 0
                || !removed.equals(normalize(cfg.baseUrl))) {
            return false;
        }
        cfg.baseUrl = "";
        cfg.username = "";
        cfg.password = "";
        cfg.token = "";
        cfg.userId = "";
        return true;
    }

    static void suppressDiscoveryUrl(Set<String> suppressed, String baseUrl) {
        String normalized = normalize(baseUrl);
        if (normalized.length() > 0) suppressed.add(normalized);
    }

    static Set<String> normalizeUrls(Set<String> urls) {
        Set<String> normalized = new HashSet<String>();
        if (urls == null) return normalized;
        for (String url : urls) {
            String value = normalize(url);
            if (value.length() > 0) normalized.add(value);
        }
        return normalized;
    }

    static int removeAccountsForUrl(List<ServerConfig> accounts, String removedBaseUrl) {
        String removed = normalize(removedBaseUrl);
        if (accounts == null || removed.length() == 0) return 0;
        int removedCount = 0;
        for (int i = accounts.size() - 1; i >= 0; i--) {
            ServerConfig account = accounts.get(i);
            if (account != null && removed.equals(normalize(account.baseUrl))) {
                accounts.remove(i);
                removedCount++;
            }
        }
        return removedCount;
    }

    static void allowDiscoveryUrl(Set<String> suppressed, String baseUrl) {
        suppressed.remove(normalize(baseUrl));
    }

    static boolean isDiscoveryUrlSuppressed(Set<String> suppressed, String baseUrl) {
        return suppressed.contains(normalize(baseUrl));
    }

    static List<ConfigCodec.ServerInfo> filterSuppressed(
            List<ConfigCodec.ServerInfo> found, Set<String> suppressed) {
        List<ConfigCodec.ServerInfo> visible = new ArrayList<ConfigCodec.ServerInfo>();
        if (found == null) return visible;
        for (int i = 0; i < found.size(); i++) {
            ConfigCodec.ServerInfo info = found.get(i);
            if (!isDiscoveryUrlSuppressed(suppressed, info.baseUrl)) visible.add(info);
        }
        return visible;
    }

    private static String normalize(String url) {
        if (url == null) return "";
        String value = url.trim().toLowerCase();
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value;
    }
}
