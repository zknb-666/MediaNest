package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.data.api.HttpStack;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class FnOkHttpStackTest {
    private MockWebServer server;
    private FnHttpTransport transport;

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.start();
        transport = FnOkHttpStack.get();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void postUsesFixedUtf8LengthIdentityAndNoAutomaticHeaders() throws Exception {
        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json")
                .setBody("{\"code\":0,\"data\":null}"));
        byte[] body = "{\"name\":\"中文\",\"n\":1}".getBytes(Charset.forName("UTF-8"));
        HttpStack.Response r = transport.request("POST", server.url("/v/api/v1/test").toString(),
                Collections.<String, String>emptyMap(), body, 3000, 3000);
        assertTrue(r.ok());
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertArrayEquals(body, request.getBody().readByteArray());
        assertEquals(String.valueOf(body.length), request.getHeader("Content-Length"));
        assertEquals("identity", request.getHeader("Accept-Encoding"));
        assertEquals("close", request.getHeader("Connection"));
        assertEquals(null, request.getHeader("Transfer-Encoding"));
        assertFalse(r.headers.containsKey("Content-Type"));
        assertTrue(r.headers.containsKey("content-type"));
    }

    @Test
    public void redirectIsReturnedAndNeverFollowed() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(302).addHeader("Location", "/target"));
        HttpStack.Response r = transport.request("GET", server.url("/start").toString(),
                null, null, 3000, 3000);
        assertEquals(302, r.status);
        assertEquals(1, server.getRequestCount());
    }

    @Test
    public void retryableStatusIsNeverReplayed() throws Exception {
        for (int status : new int[]{408, 503}) {
            server.enqueue(new MockResponse().setResponseCode(status));
            assertEquals(status, transport.request("GET", server.url("/status").toString(),
                    null, null, 3000, 3000).status);
        }
        assertEquals(2, server.getRequestCount());
    }

    @Test
    public void nullAndEmptyBodiesBecomeEmptyJsonObjectForPostAndDelete() throws Exception {
        for (String method : new String[]{"POST", "DELETE"}) {
            for (byte[] body : new byte[][]{null, new byte[0]}) {
                server.enqueue(new MockResponse().setBody("{}"));
                HttpStack.Response response = transport.request(method,
                        server.url("/empty-body").toString(), null, body, 3000, 3000);
                assertTrue(response.ok());
                RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
                assertEquals(method, request.getMethod());
                assertEquals("{}", request.getBody().readUtf8());
                assertEquals("2", request.getHeader("Content-Length"));
            }
        }
    }

    @Test
    public void deleteBodyAndLowercaseHeadersMatchBaseline() throws Exception {
        server.enqueue(new MockResponse().addHeader("X-Test", "Value")
                .addHeader("Set-Cookie", "sid=server-cookie")
                .setBody("{\"code\":0,\"data\":{}}"));
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("authx", "nonce=1&timestamp=2&sign=fake");
        headers.put("Authorization", "runtime-token");
        headers.put("Cookie", "sid=test-cookie");
        HttpStack.Response r = transport.request("DELETE", server.url("/favorite").toString(), headers,
                "{\"item_guid\":\"g\"}".getBytes(Charset.forName("UTF-8")), 3000, 3000);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("Value", r.headers.get("x-test"));
        assertEquals("sid=server-cookie", r.headers.get("set-cookie"));
        assertFalse(r.headers.containsKey("X-Test"));
        assertEquals("DELETE", request.getMethod());
        assertEquals("{\"item_guid\":\"g\"}", request.getBody().readUtf8());
        assertEquals("runtime-token", request.getHeader("Authorization"));
        assertEquals("sid=test-cookie", request.getHeader("Cookie"));
        server.enqueue(new MockResponse().setBody("{}"));
        transport.request("GET", server.url("/next").toString(), null, null, 3000, 3000);
        assertEquals(null, server.takeRequest(5, TimeUnit.SECONDS).getHeader("Cookie"));
    }

    @Test
    public void rangeProbeReadsAtMostRequestedBytes() throws Exception {
        server.enqueue(new MockResponse().setBody(new okio.Buffer().write(new byte[4096])));
        byte[] bytes = transport.requestBytes(server.url("/first.ts").toString(), null,
                65536, 3000, 3000);
        assertEquals(4096, bytes.length);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("bytes=0-65535", request.getHeader("Range"));
        assertEquals("identity", request.getHeader("Accept-Encoding"));
    }

    @Test
    public void delayedMediaResponseUsesBaselineTimeoutReason() throws Exception {
        server.enqueue(new MockResponse().setBody("x")
                .setBodyDelay(500, TimeUnit.MILLISECONDS));
        try {
            transport.requestBytes(server.url("/slow.ts").toString(), null,
                    1024, 3000, 100);
            fail("expected FnException");
        } catch (FnException ex) {
            assertEquals(FailureReason.TIMEOUT, ex.reason);
        }
    }

    @Test
    public void malformedJsonRequestUrlIsSanitized() throws Exception {
        try {
            transport.request("GET", "http://203.0.113.10:bad/path?token=url-secret",
                    null, null, 3000, 3000);
            fail("expected FnException");
        } catch (FnException ex) {
            assertSanitized(ex, "url-secret");
        }
    }

    @Test
    public void malformedMediaRequestUrlIsSanitized() throws Exception {
        try {
            transport.requestBytes("http://203.0.113.10:bad/path?token=url-secret",
                    null, 1024, 3000, 3000);
            fail("expected FnException");
        } catch (FnException ex) {
            assertSanitized(ex, "url-secret");
        }
    }

    @Test
    public void malformedMethodIsSanitized() throws Exception {
        try {
            transport.request("BAD METHOD", server.url("/bad-method").toString(),
                    null, null, 3000, 3000);
            fail("expected FnException");
        } catch (FnException ex) {
            assertSanitized(ex, "BAD METHOD");
        }
    }

    @Test
    public void malformedHeaderIsSanitizedForJsonAndMediaRequests() throws Exception {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Authorization", "header-secret\r\nX-Injected: yes");
        try {
            transport.request("GET", server.url("/bad-header").toString(),
                    headers, null, 3000, 3000);
            fail("expected FnException");
        } catch (FnException ex) {
            assertSanitized(ex, "header-secret");
        }
        try {
            transport.requestBytes(server.url("/bad-header.ts").toString(),
                    headers, 1024, 3000, 3000);
            fail("expected FnException");
        } catch (FnException ex) {
            assertSanitized(ex, "header-secret");
        }
    }

    @Test
    public void authxAndWireBodyUseSameFixedBytes() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"code\":0,\"data\":null}"));
        Map<String, String> params = new LinkedHashMap<String, String>();
        params.put("page", "1");
        params.put("keyword", "中文 空格+plus");
        String query = "keyword=%E4%B8%AD%E6%96%87%20%E7%A9%BA%E6%A0%BC%2Bplus&page=1";
        String body = "{\"username\":\"测试\",\"password\":\"fake+值\",\"n\":1}";
        String authx = CseSigner.signDeterministic("123456", "1700000000123", "POST",
                "/v/api/v1/item/list", params, body,
                "test_secret_1234567890", "test_api_key_1234567890");
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("authx", authx);
        headers.put("X-Trim-Client", "web");
        headers.put("X-Trim-Client-Version", "631");
        transport.request("POST", server.url("/v/api/v1/item/list?" + query).toString(),
                headers, body.getBytes(Charset.forName("UTF-8")), 3000, 3000);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/v/api/v1/item/list?" + query, request.getPath());
        assertEquals("nonce=123456&timestamp=1700000000123&sign=f56bf017638b6c84b9c2871b0d7724d3",
                request.getHeader("authx"));
        assertEquals("web", request.getHeader("X-Trim-Client"));
        assertEquals("631", request.getHeader("X-Trim-Client-Version"));
        assertEquals(body, request.getBody().readUtf8());
        assertEquals(49, request.getBodySize());
    }

    @Test
    public void oversizedJsonFailsInsteadOfBecomingTruncatedJson() throws Exception {
        server.enqueue(new MockResponse().setBody(new okio.Buffer().write(new byte[8 * 1024 * 1024 + 1])));
        try {
            transport.request("GET", server.url("/large").toString(), null, null, 3000, 3000);
            fail("expected FnException");
        } catch (FnException ex) {
            assertEquals(FailureReason.SERVER_ERROR, ex.reason);
        }
    }

    @Test
    public void bomAndUtf8TextUseNetUtilDecoder() throws Exception {
        server.enqueue(new MockResponse().setBody(new okio.Buffer()
                .write(new byte[]{(byte)0xef, (byte)0xbb, (byte)0xbf})
                .writeUtf8("中文")));
        assertEquals("中文", transport.request("GET", server.url("/text").toString(),
                null, null, 3000, 3000).body);
    }

    private static void assertSanitized(FnException ex, String secret) {
        assertFalse(ex.detail.contains(secret));
        assertFalse(ex.getMessage().contains(secret));
    }
}
