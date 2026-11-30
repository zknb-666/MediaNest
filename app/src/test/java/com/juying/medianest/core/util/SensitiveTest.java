package com.juying.medianest.core.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SensitiveTest {
    @Test
    public void safeUrlRemovesCredentialsQueryAndFragment() {
        String safe = Sensitive.safeUrl(
                "https://user:pass@example.test:8920/video.ts?token=secret&x=1#part");
        assertEquals("https://example.test:8920/video.ts", safe);
    }

    @Test
    public void sanitizeRedactsSensitiveHeadersAndQueryValues() {
        String text = Sensitive.sanitize(
                "Authorization: MediaBrowser Token=\"abc\"\n"
                        + "authx=nonce=1&sign=xyz\n"
                        + "Cookie: sid=abc\n"
                        + "?api_key=key&X-Emby-Token=tok");
        assertFalse(text.contains("abc"));
        assertFalse(text.contains("xyz"));
        assertFalse(text.contains("api_key=key"));
        assertFalse(text.contains("X-Emby-Token=tok"));
        assertEquals(text, 5, count(text, "[REDACTED]"));
    }

    @Test
    public void sanitizeKeepsOrdinaryDiagnostics() {
        assertEquals("HTTP 503 @ /Items", Sensitive.sanitize("HTTP 503 @ /Items"));
    }

    @Test
    public void sanitizeRedactsEntireCookieAndAuthorizationHeaderValues() {
        String text = Sensitive.sanitize(
                "Cookie: sid=abc; auth=xyz; theme=dark\n"
                        + "Authorization: Digest username=\"u\", realm=\"nas\", nonce=\"n\", "
                        + "uri=\"/Items\", response=\"deadbeef\", qop=auth, nc=00000001, cnonce=\"c\"\n"
                        + "Proxy-Authorization: Basic dXNlcjpwYXNz\n"
                        + "HTTP 503 @ /Items");

        assertEquals("Cookie: [REDACTED]\n"
                + "Authorization: [REDACTED]\n"
                + "Proxy-Authorization: [REDACTED]\n"
                + "HTTP 503 @ /Items", text);
    }

    @Test
    public void sanitizeRedactsFoldedAuthorizationContinuationLines() {
        assertEquals("Authorization: [REDACTED]\r\nHTTP 503",
                Sensitive.sanitize("Authorization: Digest username=\"u\",\r\n"
                        + " nonce=\"n\", response=\"secret\"\r\nHTTP 503"));
    }

    @Test
    public void sanitizeRedactsEmbeddedUrlsAndStandaloneInternalAddresses() {
        String text = Sensitive.sanitize(
                "open http://10.0.2.15:8096/Videos/42/stream.m3u8?token=play-secret#part; "
                        + "proxy http://127.0.0.1:28765/session/abc; "
                        + "discover http://nas.local:5666/server/info; "
                        + "public https://example.test:8920/video.ts?token=public-secret; "
                        + "connect 192.0.2.42:8096 and [2001:db8::42]:8096; HTTP 503");

        assertEquals("open http://[HOST]:8096/Videos/42/stream.m3u8; "
                + "proxy http://[HOST]:28765/session/abc; "
                + "discover http://[HOST]:5666/server/info; "
                + "public https://[HOST]:8920/video.ts; "
                + "connect [HOST]:8096 and [HOST]:8096; HTTP 503", text);
    }

    @Test
    public void sanitizeMasksExpandedAndMappedInternalIpv6() {
        assertEquals("connect [HOST], [HOST]:8096, [HOST], [HOST]",
                Sensitive.sanitize("connect 0:0:0:0:0:0:0:1, [fd00::42]:8096, "
                        + "::ffff:10.0.2.15, 2001:0db8::42"));
    }

    @Test
    public void safeUrlMasksInternalHostsWithoutLosingUsefulPathDiagnostics() {
        assertEquals("http://[HOST]:8096/Videos/42/stream.m3u8",
                Sensitive.safeUrl("http://10.0.2.15:8096/Videos/42/stream.m3u8?token=secret#part"));
        assertEquals("http://[HOST]/Items",
                Sensitive.safeUrl("http://user:pass@nas.local/Items?api_key=secret"));
        assertEquals("https://example.test:8920/video.ts",
                Sensitive.safeUrl("HTTPS://user:pass@example.test:8920/video.ts?token=secret"));
    }

    private static int count(String text, String needle) {
        int n = 0;
        int at = 0;
        while ((at = text.indexOf(needle, at)) >= 0) {
            n++;
            at += needle.length();
        }
        return n;
    }
}
