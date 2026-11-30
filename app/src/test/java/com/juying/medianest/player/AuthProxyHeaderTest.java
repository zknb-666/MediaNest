package com.juying.medianest.player;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AuthProxyHeaderTest {
    @Test
    public void forwardsRequiredHeadersAndKeepsThemAcross401TokenRefresh() throws Exception {
        MockWebServer upstream = new MockWebServer();
        upstream.start();
        upstream.enqueue(new MockResponse().setResponseCode(401));
        upstream.enqueue(new MockResponse().setBody("payload"));
        try {
            Map<String, String> headers = new LinkedHashMap<String, String>();
            headers.put("X-Playback-Token", "runtime-secret");
            headers.put("aUtHoRiZaTiOn", "must-not-forward");
            headers.put("hOsT", "evil.test");
            headers.put("cOnTeNt-LeNgTh", "999");
            headers.put("cOnNeCtIoN", "keep-alive");
            AuthProxy proxy = new AuthProxy(upstream.url("/").toString(), "MediaBrowser Token=\"one\"");
            proxy.setRequestHeaders(headers);
            headers.put("X-Playback-Token", "mutated-after-set");
            proxy.setTokenSource(new AuthProxy.TokenSource() {
                public String refreshToken() {
                    return "MediaBrowser Token=\"two\"";
                }
            });
            proxy.start();
            try {
                String local = proxy.rewrite(upstream.url("/Videos/item/stream.ts").toString());
                assertTrue(local.startsWith("http://127.0.0.1:"));
                assertEquals("http://127.0.0.1.evil.test/Videos/item/stream.ts",
                        proxy.rewrite("http://127.0.0.1.evil.test/Videos/item/stream.ts"));
                assertEquals("payload", read(local));
                RecordedRequest first = upstream.takeRequest(5, TimeUnit.SECONDS);
                RecordedRequest second = upstream.takeRequest(5, TimeUnit.SECONDS);
                assertNotNull(first);
                assertNotNull(second);
                assertRequiredHeaders(first, upstream);
                assertRequiredHeaders(second, upstream);
                assertEquals("MediaBrowser Token=\"one\"", first.getHeader("Authorization"));
                assertEquals("MediaBrowser Token=\"two\"", second.getHeader("Authorization"));
                assertEquals(2, upstream.getRequestCount());
            } finally {
                proxy.stop();
            }
        } finally {
            upstream.shutdown();
        }
    }

    @Test
    public void loopbackUpstreamIsNotMistakenForAuthProxy() throws Exception {
        MockWebServer upstream = new MockWebServer();
        upstream.start();
        upstream.enqueue(new MockResponse().setBody("payload"));
        AuthProxy proxy = new AuthProxy(upstream.url("/").toString(), "server-token");
        try {
            proxy.setRequestHeaders(java.util.Collections.singletonMap("X-Playback-Token", "runtime-secret"));
            proxy.start();
            try {
                String upstreamUrl = upstream.url("/Videos/item/stream.ts").toString();
                assertNull(PlaybackHeaders.forLocalProxy(proxy, upstreamUrl));
                assertTrue(upstreamUrl.startsWith("http://127.0.0.1:"));
                String local = proxy.rewrite(upstreamUrl);
                assertTrue(proxy.ownsUrl(local));
                assertEquals("payload", read(local));
                RecordedRequest proxied = upstream.takeRequest(5, TimeUnit.SECONDS);
                assertNotNull(proxied);
                assertEquals("server-token", proxied.getHeader("Authorization"));
                assertEquals("runtime-secret", proxied.getHeader("X-Playback-Token"));
            } finally {
                proxy.stop();
            }
        } finally {
            upstream.shutdown();
        }
    }

    private static void assertRequiredHeaders(RecordedRequest request, MockWebServer upstream) {
        assertEquals("runtime-secret", request.getHeader("X-Playback-Token"));
        assertEquals(upstream.url("/").host() + ":" + upstream.url("/").port(),
                request.getHeader("Host"));
        assertEquals("close", request.getHeader("Connection"));
        assertNull(request.getHeader("Content-Length"));
    }

    private static String read(String url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(3000);
        InputStream in = connection.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        in.close();
        connection.disconnect();
        return new String(out.toByteArray(), "UTF-8");
    }
}
