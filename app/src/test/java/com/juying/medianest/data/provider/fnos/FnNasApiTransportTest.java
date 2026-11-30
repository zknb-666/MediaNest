package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.core.util.Json;
import com.juying.medianest.data.MediaApiFactory;
import com.juying.medianest.data.api.HttpStack;
import com.juying.medianest.domain.model.AuthConfig;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.QueueDispatcher;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class FnNasApiTransportTest {
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private MockWebServer server;
    private final AtomicInteger logins = new AtomicInteger();
    private final AtomicInteger business = new AtomicInteger();

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/v/api/v1/login")) {
                    int n = logins.incrementAndGet();
                    return new MockResponse().setBody("{\"code\":0,\"data\":{\"token\":\"token-" + n + "\"}}");
                }
                if (request.getPath().startsWith("/v/api/v1/server/info")) {
                    int n = business.incrementAndGet();
                    return new MockResponse().setBody(n == 1
                            ? "{\"code\":-2,\"msg\":\"Auth Failed\",\"data\":null}"
                            : "{\"code\":0,\"data\":{\"name\":\"Test\"}}");
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void apiCodeMinus2ReloginsAndReplaysOnce() throws Exception {
        RecordingTransport transport = new RecordingTransport();
        FnNasApi api = new FnNasApi(transport);
        ServerConfig cfg = config();
        api.verify(cfg);
        assertEquals(1, logins.get());
        assertEquals(2, business.get());
        assertEquals("token-1", cfg.token);
        assertEquals(3, transport.requests.size());
        assertEquals("GET", transport.requests.get(0).method);
        assertEquals("POST", transport.requests.get(1).method);
        assertEquals("GET", transport.requests.get(2).method);
    }

    @Test
    public void repeatedMinus2DoesNotLoop() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/v/api/v1/login")) {
                    logins.incrementAndGet();
                    return new MockResponse().setBody("{\"code\":0,\"data\":{\"token\":\"new-token\"}}");
                }
                business.incrementAndGet();
                return new MockResponse().setBody("{\"code\":-2,\"msg\":\"Auth Failed\",\"data\":null}");
            }
        });
        RecordingTransport transport = new RecordingTransport();
        try {
            new FnNasApi(transport).verify(config());
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(-2, expected.apiCode);
        }
        assertEquals(1, logins.get());
        assertEquals(2, business.get());
        assertEquals(3, transport.requests.size());
    }

    @Test
    public void injectedTransportSignsExactUtf8BodyAndSendsExactBytes() throws Exception {
        useQueueDispatcher();
        server.enqueue(new MockResponse().setBody("{\"code\":0,\"data\":null}"));
        ServerConfig cfg = config();
        cfg.token = "runtime-token";
        RecordingTransport transport = new RecordingTransport();
        new FnNasApi(transport).saveUserData(cfg, "中文+ 键", "值 +plus");

        assertEquals(1, transport.requests.size());
        RecordedCall call = transport.requests.get(0);
        assertEquals("POST", call.method);
        assertEquals(server.url(cfg.userDataSetPath).toString(), call.url);
        assertNotNull(call.body);
        assertEquals("{\"key\":\"中文+ 键\",\"value\":\"值 +plus\"}",
                new String(call.body, UTF_8));
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        String body = request.getBody().readUtf8();
        byte[] expectedBody = body.getBytes(UTF_8);
        assertEquals("{\"key\":\"中文+ 键\",\"value\":\"值 +plus\"}", body);
        assertEquals(String.valueOf(expectedBody.length), request.getHeader("Content-Length"));
        assertEquals("值 +plus", Json.str(
                Json.parseObject(body), "value", ""));
        assertEquals("中文+ 键", Json.str(
                Json.parseObject(body), "key", ""));
        assertFalse(body.contains("\\u"));
        assertEquals("runtime-token", request.getHeader("Authorization"));
        assertEquals("close", request.getHeader("Connection"));
        String authx = request.getHeader("authx");
        assertNotNull(authx);
        String nonce = queryValue(authx, "nonce");
        String timestamp = queryValue(authx, "timestamp");
        String expected = CseSigner.signDeterministic(nonce, timestamp, "POST", cfg.userDataSetPath,
                null, body, cfg.signSecret, cfg.signApiKey);
        assertEquals(expected, authx);
    }

    @Test
    public void injectedTransportDownloadsAssThenVtt() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                business.incrementAndGet();
                return request.getPath().contains("fmt=ass")
                        ? new MockResponse().setResponseCode(404)
                        : new MockResponse().setBody("WEBVTT\n\n00:00.000 --> 00:01.000\nHello");
            }
        });
        ServerConfig cfg = config();
        cfg.token = "runtime-token";
        RecordingTransport transport = new RecordingTransport();
        String text = new FnNasApi(transport).subtitleContent(cfg, "subtitle-guid", "ass");
        assertTrue(text.startsWith("WEBVTT"));
        assertEquals(2, business.get());
        assertEquals(2, transport.requests.size());
        assertTrue(transport.requests.get(0).url.contains("fmt=ass"));
        assertFalse(transport.requests.get(1).url.contains("fmt=ass"));
    }

    @Test
    public void malformedJsonDoesNotExposeResponseBody() throws Exception {
        useQueueDispatcher();
        server.enqueue(new MockResponse().setBody("<html>private-response-body</html>"));
        RecordingTransport transport = new RecordingTransport();
        try {
            new FnNasApi(transport).verify(config());
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(FailureReason.SERVER_ERROR, expected.reason);
            assertEquals("响应不是 JSON", expected.detail);
        }
        assertEquals(1, transport.requests.size());
    }

    @Test
    public void missingCodeDoesNotExposeResponseBody() throws Exception {
        useQueueDispatcher();
        server.enqueue(new MockResponse().setBody("{\"html\":\"private-response-body\"}"));
        RecordingTransport transport = new RecordingTransport();
        try {
            new FnNasApi(transport).verify(config());
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(FailureReason.SERVER_ERROR, expected.reason);
            assertEquals("未知服务端错误", expected.detail);
        }
        assertEquals(1, transport.requests.size());
    }

    @Test
    public void webAuthFetcherUsesInjectedTransportForIndexAndScript() throws Exception {
        useQueueDispatcher();
        server.enqueue(new MockResponse().setBody("<script src=\"assets/app.js\"></script>"));
        server.enqueue(new MockResponse().setBody(authxScript()));
        RecordingTransport transport = new RecordingTransport();
        AuthConfig config = WebAuthConfigFetcher.fetch(config().baseUrl, transport);
        assertEquals("test_secret_1234567890", config.secret);
        assertEquals("test_api_key_1234567890", config.apiKey);
        assertEquals(2, server.getRequestCount());
        assertEquals(2, transport.requests.size());
        assertEquals("GET", transport.requests.get(0).method);
        assertEquals(server.url("/v/").toString(), transport.requests.get(0).url);
        assertEquals("GET", transport.requests.get(1).method);
        assertEquals(server.url("/").toString() + "/v/assets/app.js",
                transport.requests.get(1).url);
        assertEquals(5000, transport.requests.get(0).connectMs);
        assertEquals(8000, transport.requests.get(0).readMs);
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS));
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS));
    }

    @Test
    public void webAuthFetcherOneArgStillFindsAuthxAfterAdoptionRejection() throws Exception {
        useQueueDispatcher();
        server.enqueue(new MockResponse().setBody("<script src=\"assets/app.js\"></script>"));
        server.enqueue(new MockResponse().setBody(authxScript()));
        AuthConfig config = WebAuthConfigFetcher.fetch(config().baseUrl);
        assertEquals("test_secret_1234567890", config.secret);
        assertEquals("test_api_key_1234567890", config.apiKey);
        assertEquals(2, server.getRequestCount());
        for (int i = 0; i < 2; i++) {
            RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
            assertNotNull(request);
            assertEquals("close", request.getHeader("Connection"));
        }
    }

    @Test
    public void defaultApiAndFactoryKeepBaselineTransportBeforeAdoption() throws Exception {
        assertSame(HttpStackTransport.INSTANCE, transportOf(new FnNasApi()));
        assertSame(HttpStackTransport.INSTANCE, transportOf(new FnNasApi(null)));
        assertSame(HttpStackTransport.INSTANCE, transportOf(MediaApiFactory.create(config())));
    }

    private static Object transportOf(Object api) throws Exception {
        Field field = FnNasApi.class.getDeclaredField("transport");
        field.setAccessible(true);
        return field.get(api);
    }

    private void useQueueDispatcher() {
        server.setDispatcher(new QueueDispatcher());
    }

    private static String authxScript() {
        StringBuilder key = new StringBuilder();
        for (char c : "test_api_key_1234567890".toCharArray()) {
            key.append((int) c ^ 169).append(',');
        }
        return "const secret=`test_secret_1234567890`.join(`_`);"
                + "const k=new Uint8Array([" + key + "]).map(v=>v^169);";
    }

    private static String queryValue(String query, String name) {
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2 && name.equals(parts[0])) return parts[1];
        }
        throw new AssertionError("missing query parameter " + name);
    }

    private ServerConfig config() {
        ServerConfig cfg = new ServerConfig();
        cfg.baseUrl = server.url("/").toString();
        cfg.username = "test-user";
        cfg.password = "test-password";
        cfg.signSecret = "test_secret_1234567890";
        cfg.signApiKey = "test_api_key_1234567890";
        cfg.token = "expired-token";
        cfg.connectTimeoutMs = 3000;
        cfg.readTimeoutMs = 3000;
        return cfg;
    }

    private static final class RecordingTransport implements FnHttpTransport {
        private final FnHttpTransport delegate = FnOkHttpStack.get();
        private final List<RecordedCall> requests = new ArrayList<RecordedCall>();

        @Override
        public HttpStack.Response request(String method, String url, Map<String, String> headers,
                                          byte[] body, int connectMs, int readMs) throws FnException {
            requests.add(new RecordedCall(method, url, body, connectMs, readMs));
            return delegate.request(method, url, headers, body, connectMs, readMs);
        }

        @Override
        public byte[] requestBytes(String url, Map<String, String> headers, int maxBytes,
                                   int connectMs, int readMs) throws FnException {
            throw new AssertionError("control-plane text requests must use request()");
        }
    }

    private static final class RecordedCall {
        final String method;
        final String url;
        final byte[] body;
        final int connectMs;
        final int readMs;

        RecordedCall(String method, String url, byte[] body, int connectMs, int readMs) {
            this.method = method;
            this.url = url;
            this.body = body;
            this.connectMs = connectMs;
            this.readMs = readMs;
        }
    }
}
