package com.juying.medianest.player;

import com.juying.medianest.core.model.StreamCandidate;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class JellyfinDirectRouteTest {
    @Test
    public void internalExoHlsStaysDirect() {
        StreamCandidate c = candidate("hls");
        assertFalse(new JellyfinDirectRoute().requiresProxy(c, "http://server.test", false, true));
    }

    @Test
    public void externalPlayerAndLegacyHlsRequireProxy() {
        JellyfinDirectRoute route = new JellyfinDirectRoute();
        assertTrue(route.requiresProxy(candidate("hls"), "http://server.test", true, true));
        assertTrue(route.requiresProxy(candidate("hls"), "http://server.test", false, false));
        assertFalse(route.requiresProxy(candidate("http"), "http://server.test", false, false));
    }

    @Test
    public void proxyFallbackHappensOnceAfterSecondDirectFailure() {
        JellyfinDirectRoute route = new JellyfinDirectRoute();
        StreamCandidate c = candidate("http");
        assertFalse(route.fallbackOnce(c, "http://server.test", 1));
        assertTrue(route.fallbackOnce(c, "http://server.test", 2));
        assertFalse(route.fallbackOnce(c, "http://server.test", 3));
        assertEquals(1, route.proxyFallbackCount());
        route.reset();
        assertTrue(route.fallbackOnce(c, "http://server.test", 2));
    }

    @Test
    public void jellyfinLiveStartupIsFiniteButFnosLiveKeepsExistingPolicy() {
        assertEquals(30000L, PlaybackStartupPolicy.liveTimeoutMs(true, false));
        assertEquals(60000L, PlaybackStartupPolicy.liveTimeoutMs(true, true));
        assertEquals(0L, PlaybackStartupPolicy.liveTimeoutMs(false, false));
        assertEquals(0L, PlaybackStartupPolicy.liveTimeoutMs(false, true));
    }

    @Test
    public void externalPlaybackUsesSameProxyDecisionAsInternalPlayback() {
        StreamCandidate c = candidate("http");
        JellyfinDirectRoute route = new JellyfinDirectRoute();
        // The production external branch must use externalPlayer=true even for HTTP.
        assertTrue(route.requiresProxyForExternal(c, "http://server.test"));
        assertFalse(route.requiresProxy(c, "http://server.test", false, true));
    }

    @Test
    public void authorizationCannotBeOverriddenByRequiredHeaders() {
        StreamCandidate c = candidate("http");
        c.requestHeaders.put("Authorization", "wrong-token");
        java.util.Map<String, String> merged = PlaybackHeaders.merge("MediaBrowser Token=\"right-token\"",
                c.requestHeaders);
        assertEquals("MediaBrowser Token=\"right-token\"", merged.get("Authorization"));
    }

    @Test
    public void localProxyHeadersRequireExplicitOwnership() {
        AuthProxy proxy = new AuthProxy("http://server.test", "token");
        assertNull(PlaybackHeaders.forLocalProxy(proxy, "http://127.0.0.1:1234/video"));
        assertNull(PlaybackHeaders.forLocalProxy(null, "http://127.0.0.1:1234/video"));
        try {
            proxy.start();
            assertTrue(PlaybackHeaders.forLocalProxy(proxy, proxy.baseUrl() + "/video").isEmpty());
            assertNull(PlaybackHeaders.forLocalProxy(proxy, "http://server.test/video"));
        } catch (Exception e) {
            throw new AssertionError(e);
        } finally {
            proxy.stop();
        }
    }

    @Test
    public void crossOriginUrlIsNeverProxied() {
        StreamCandidate candidate = candidate("http");
        candidate.url = "http://other.test/Videos/item/stream.ts";
        assertFalse(new JellyfinDirectRoute().fallbackOnce(candidate,
                "http://server.test", 2));
    }

    private StreamCandidate candidate(String protocol) {
        StreamCandidate c = new StreamCandidate();
        c.id = "jellyfin:source:original";
        c.url = "http://server.test/Videos/item/stream.ts";
        c.protocol = protocol;
        c.directPlayback = true;
        c.requestHeaders.put("X-Playback-Token", "secret");
        return c;
    }
}
