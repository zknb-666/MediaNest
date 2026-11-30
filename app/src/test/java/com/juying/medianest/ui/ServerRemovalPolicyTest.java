package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.model.ServerConfig;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ServerRemovalPolicyTest {
    @Test
    public void clearingCurrentConnectionPreventsCollectReaddAndPreservesUnrelatedConfig() {
        ServerConfig cfg = new ServerConfig();
        cfg.baseUrl = "HTTP://Example.COM:5666/";
        cfg.username = "user";
        cfg.password = "password";
        cfg.token = "token";
        cfg.userId = "user-id";
        cfg.deviceId = "device-id";
        cfg.apiMode = "JELLYFIN";
        cfg.sourceMethod = "MANUAL";
        cfg.loginPath = "/custom/login";
        cfg.forceTranscode = true;

        assertTrue(ServerRemovalPolicy.hasCollectableCurrentServer(cfg));
        assertTrue(ServerRemovalPolicy.clearCurrentConnection(cfg, "http://example.com:5666"));

        assertFalse(ServerRemovalPolicy.hasCollectableCurrentServer(cfg));
        assertEquals("", cfg.baseUrl);
        assertEquals("", cfg.username);
        assertEquals("", cfg.password);
        assertEquals("", cfg.token);
        assertEquals("", cfg.userId);
        assertEquals("device-id", cfg.deviceId);
        assertEquals("JELLYFIN", cfg.apiMode);
        assertEquals("MANUAL", cfg.sourceMethod);
        assertEquals("/custom/login", cfg.loginPath);
        assertTrue(cfg.forceTranscode);
    }

    @Test
    public void clearingAnotherServerDoesNotChangeTheCurrentConnection() {
        ServerConfig cfg = new ServerConfig();
        cfg.baseUrl = "http://current.example:5666";
        cfg.username = "current-user";
        cfg.token = "current-token";

        assertFalse(ServerRemovalPolicy.clearCurrentConnection(cfg, "http://removed.example:5666"));

        assertEquals("http://current.example:5666", cfg.baseUrl);
        assertEquals("current-user", cfg.username);
        assertEquals("current-token", cfg.token);
    }

    @Test
    public void removedDiscoveredUrlIsSuppressedAndFilteredUntilExplicitlyAllowed() {
        Set<String> suppressed = new HashSet<String>();
        ServerRemovalPolicy.suppressDiscoveryUrl(suppressed, " HTTP://Example.COM:5666/ ");

        assertTrue(ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                suppressed, "http://example.com:5666"));
        assertFalse(ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                suppressed, "http://other.example:5666"));

        ConfigCodec.ServerInfo removed = server("http://example.com:5666", "removed");
        ConfigCodec.ServerInfo kept = server("http://other.example:5666", "kept");
        List<ConfigCodec.ServerInfo> found = new ArrayList<ConfigCodec.ServerInfo>(
                Arrays.asList(removed, kept));

        assertEquals(Arrays.asList(kept),
                ServerRemovalPolicy.filterSuppressed(found, suppressed));

        ServerRemovalPolicy.allowDiscoveryUrl(suppressed, "http://example.com:5666");
        assertFalse(ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                suppressed, "http://example.com:5666"));
        assertEquals(found, ServerRemovalPolicy.filterSuppressed(found, suppressed));
    }

    @Test
    public void serverRemovalDeletesEveryAccountAtTheSameNormalizedUrl() {
        List<ServerConfig> accounts = new ArrayList<ServerConfig>(Arrays.asList(
                account(" HTTP://Example.COM:5666/ ", "first"),
                account("http://example.com:5666", "second"),
                account("http://other.example:5666", "kept")));

        assertEquals(2, ServerRemovalPolicy.removeAccountsForUrl(
                accounts, "http://example.com:5666/"));

        assertEquals(1, accounts.size());
        assertEquals("kept", accounts.get(0).username);
        assertEquals("http://other.example:5666", accounts.get(0).baseUrl);
    }

    @Test
    public void accountRemovalIgnoresBlankUrlsAndNullAccounts() {
        List<ServerConfig> accounts = new ArrayList<ServerConfig>();
        accounts.add(account("", "empty"));
        accounts.add(account("http://kept.example:5666", "kept"));

        assertEquals(0, ServerRemovalPolicy.removeAccountsForUrl(null, "http://kept.example"));
        assertEquals(0, ServerRemovalPolicy.removeAccountsForUrl(accounts, " "));
        assertEquals(2, accounts.size());
    }

    @Test
    public void tombstoneNormalizationSurvivesAnActivityRecreationRoundTrip() {
        Set<String> persisted = new HashSet<String>(Arrays.asList(
                " HTTP://Example.COM:5666/ ", "http://example.com:5666", ""));

        Set<String> recreated = ServerRemovalPolicy.normalizeUrls(persisted);

        assertEquals(1, recreated.size());
        assertTrue(ServerRemovalPolicy.isDiscoveryUrlSuppressed(
                recreated, "http://example.com:5666"));
        ServerRemovalPolicy.allowDiscoveryUrl(recreated, "HTTP://EXAMPLE.COM:5666/");
        assertTrue(recreated.isEmpty());
    }

    private static ServerConfig account(String baseUrl, String username) {
        ServerConfig cfg = new ServerConfig();
        cfg.baseUrl = baseUrl;
        cfg.username = username;
        return cfg;
    }

    private static ConfigCodec.ServerInfo server(String baseUrl, String name) {
        ConfigCodec.ServerInfo info = new ConfigCodec.ServerInfo();
        info.baseUrl = baseUrl;
        info.name = name;
        return info;
    }
}
