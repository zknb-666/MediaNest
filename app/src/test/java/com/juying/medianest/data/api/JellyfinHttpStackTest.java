package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.KeyManagementException;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLContextSpi;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSessionContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Timeout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class JellyfinHttpStackTest {
    private MockWebServer server;

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void sendsAuthorizationAndUtf8FixedBody() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"ok\":true}"));
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Authorization", "MediaBrowser Token=\"runtime-token\"");
        HttpStack.Response r = JellyfinHttpStack.request("POST", server.url("/Items").toString(),
                headers, "{\"name\":\"中文\"}", 3000, 3000);
        assertTrue(r.ok());
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("POST", request.getMethod());
        assertEquals("MediaBrowser Token=\"runtime-token\"", request.getHeader("Authorization"));
        assertEquals("{\"name\":\"中文\"}", request.getBody().readUtf8());
        assertEquals(17, request.getBodySize());
    }

    @Test
    public void transparentlyDecodesGzipAndLowercasesHeaders() throws Exception {
        okio.Buffer compressed = new okio.Buffer();
        okio.Okio.buffer(new okio.GzipSink(compressed)).writeUtf8("{\"ok\":true}").close();
        server.enqueue(new MockResponse().addHeader("Content-Encoding", "gzip")
                .addHeader("Content-Type", "application/json").setBody(compressed));
        HttpStack.Response r = JellyfinHttpStack.request("GET", server.url("/Items").toString(),
                null, null, 3000, 3000);
        assertEquals("{\"ok\":true}", r.body);
        assertTrue(r.headers.containsKey("content-type"));
        assertFalse(r.headers.containsKey("Content-Type"));
    }

    @Test
    public void rejectsBodyLargerThanLimit() throws Exception {
        server.enqueue(new MockResponse().setBody(repeat('x', 1024)));
        try {
            JellyfinHttpStack.requestBytes(server.url("/large").toString(), null, 512, 3000, 3000);
            fail("expected FnException");
        } catch (FnException ex) {
            assertEquals(FailureReason.SERVER_ERROR, ex.reason);
            assertFalse(ex.detail.contains(server.url("/").toString()));
        }
    }

    @Test
    public void malformedRequestUrlIsSanitized() throws Exception {
        String url = "http://[ malformed-host ]/Items?token=request-secret";
        try {
            JellyfinHttpStack.request("GET", url, null, null, 100, 100);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(FailureReason.CONNECTION_FAILED, expected.reason);
            assertEquals("请求地址无效", expected.detail);
            assertFalse(expected.getMessage().contains("malformed-host"));
            assertFalse(expected.getMessage().contains("request-secret"));
            assertFalse(expected.userMessage().contains("malformed-host"));
            assertFalse(expected.userMessage().contains("request-secret"));
            assertNull(expected.getCause());
        }
    }

    @Test
    public void callCanBeCancelledBeforeExecute() throws Exception {
        server.enqueue(new MockResponse().setBodyDelay(2, TimeUnit.SECONDS));
        Call call = JellyfinHttpStack.newCall("GET", server.url("/slow").toString(), null, null);
        call.cancel();
        assertTrue(call.isCanceled());
        try {
            JellyfinHttpStack.execute(call);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(FailureReason.NETWORK_INTERRUPTED, expected.reason);
            assertEquals("请求已取消", expected.detail);
        }
    }

    @Test
    public void genericIOExceptionDoesNotRetainRawCauseOrUrl() throws Exception {
        IOException error = new IOException(
                "read failed http://10.0.2.15:8096/Items?token=io-secret");
        try {
            JellyfinHttpStack.execute(failingCall(error));
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(FailureReason.CONNECTION_FAILED, expected.reason);
            assertFalse(expected.detail.contains("10.0.2.15"));
            assertFalse(expected.detail.contains("io-secret"));
            assertFalse(expected.getMessage().contains("10.0.2.15"));
            assertFalse(expected.getMessage().contains("io-secret"));
            assertNull(expected.getCause());
        }
    }

    @Test
    public void requestBytesMapsTimeout() throws Exception {
        assertRequestBytesFailure(new SocketTimeoutException("timeout"),
                FailureReason.TIMEOUT, "请求超时");
    }

    @Test
    public void requestBytesMapsDnsFailure() throws Exception {
        assertRequestBytesFailure(new UnknownHostException("private-host"),
                FailureReason.DNS_FAILED, "无法解析服务器地址");
    }

    @Test
    public void requestBytesMapsConnectionFailure() throws Exception {
        assertRequestBytesFailure(new ConnectException("connection refused"),
                FailureReason.CONNECTION_FAILED, "端口未开放或主机不可达");
    }

    @Test
    public void requestBytesMapsCancellation() throws Exception {
        assertRequestBytesFailure(new IOException("Canceled"),
                FailureReason.NETWORK_INTERRUPTED, "请求已取消");
    }

    @Test
    public void probeNeverThrows() {
        HttpStack.Response r = JellyfinHttpStack.probe("http://127.0.0.1:1/unreachable", 100);
        assertEquals(-1, r.status);
        assertFalse(r.body.contains("127.0.0.1:1"));
    }

    @Test
    public void probeHandlesMalformedUrlWithoutThrowingOrLeaking() {
        HttpStack.Response r = JellyfinHttpStack.probe(
                "http://[ malformed-host ]/Items?token=probe-secret", 100);
        assertEquals(-1, r.status);
        assertFalse(r.body.contains("malformed-host"));
        assertFalse(r.body.contains("probe-secret"));
    }

    @Test
    public void probeHandlesUnsupportedSchemeWithoutThrowingOrLeaking() {
        HttpStack.Response r = JellyfinHttpStack.probe(
                "ftp://private-host/Items?token=probe-secret", 100);
        assertEquals(-1, r.status);
        assertFalse(r.body.contains("private-host"));
        assertFalse(r.body.contains("probe-secret"));
    }

    @Test
    public void clientUsesTlsProviderInstalledAfterClassLoading() throws Exception {
        ClassLoader loader = freshOkHttpClientsLoader();
        Class<?> clients = Class.forName(OkHttpClients.class.getName(), true, loader);
        Provider provider = new TestTlsProvider();
        assertEquals(1, Security.insertProviderAt(provider, 1));
        try {
            clients.getMethod("installConscrypt").invoke(null);
            OkHttpClient client = (OkHttpClient) clients.getMethod("withTimeouts", int.class, int.class)
                    .invoke(null, 1000, 1000);
            assertSame(TestTlsProvider.SOCKET_FACTORY, client.sslSocketFactory());
        } finally {
            Security.removeProvider(provider.getName());
        }
    }

    private static ClassLoader freshOkHttpClientsLoader() {
        final ClassLoader parent = JellyfinHttpStackTest.class.getClassLoader();
        final String className = OkHttpClients.class.getName();
        return new ClassLoader(parent) {
            @Override
            protected synchronized Class<?> loadClass(String name, boolean resolve)
                    throws ClassNotFoundException {
                if (!className.equals(name) && !name.startsWith(className + "$")) {
                    return super.loadClass(name, resolve);
                }
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                    InputStream in = parent.getResourceAsStream(name.replace('.', '/') + ".class");
                    if (in == null) {
                        throw new ClassNotFoundException(name);
                    }
                    try {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buffer = new byte[4096];
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            out.write(buffer, 0, read);
                        }
                        byte[] bytes = out.toByteArray();
                        type = defineClass(name, bytes, 0, bytes.length);
                    } catch (IOException ex) {
                        throw new ClassNotFoundException(name, ex);
                    } finally {
                        try {
                            in.close();
                        } catch (IOException ignored) {
                        }
                    }
                }
                if (resolve) {
                    resolveClass(type);
                }
                return type;
            }
        };
    }

    public static final class TestTlsProvider extends Provider {
        private static final SSLContext DELEGATE = createDelegate();
        private static final SSLSocketFactory SOCKET_FACTORY = DELEGATE.getSocketFactory();

        public TestTlsProvider() {
            super("MediaNestTestTLS", 1.0, "JVM TLS provider ordering test");
            put("SSLContext.TLS", TestTlsContextSpi.class.getName());
        }

        private static SSLContext createDelegate() {
            try {
                SSLContext context = SSLContext.getInstance("TLSv1.2");
                context.init(null, null, null);
                return context;
            } catch (Exception ex) {
                throw new ExceptionInInitializerError(ex);
            }
        }
    }

    public static final class TestTlsContextSpi extends SSLContextSpi {
        @Override
        protected void engineInit(KeyManager[] keyManagers, TrustManager[] trustManagers,
                                  SecureRandom secureRandom) throws KeyManagementException {
            TestTlsProvider.DELEGATE.init(keyManagers, trustManagers, secureRandom);
        }

        @Override
        protected SSLSocketFactory engineGetSocketFactory() {
            return TestTlsProvider.SOCKET_FACTORY;
        }

        @Override
        protected SSLServerSocketFactory engineGetServerSocketFactory() {
            return TestTlsProvider.DELEGATE.getServerSocketFactory();
        }

        @Override
        protected SSLEngine engineCreateSSLEngine() {
            return TestTlsProvider.DELEGATE.createSSLEngine();
        }

        @Override
        protected SSLEngine engineCreateSSLEngine(String host, int port) {
            return TestTlsProvider.DELEGATE.createSSLEngine(host, port);
        }

        @Override
        protected SSLSessionContext engineGetServerSessionContext() {
            return TestTlsProvider.DELEGATE.getServerSessionContext();
        }

        @Override
        protected SSLSessionContext engineGetClientSessionContext() {
            return TestTlsProvider.DELEGATE.getClientSessionContext();
        }

        @Override
        protected SSLParameters engineGetDefaultSSLParameters() {
            return TestTlsProvider.DELEGATE.getDefaultSSLParameters();
        }

        @Override
        protected SSLParameters engineGetSupportedSSLParameters() {
            return TestTlsProvider.DELEGATE.getSupportedSSLParameters();
        }
    }

    private static void assertRequestBytesFailure(IOException error, FailureReason reason,
                                                  String detail) throws Exception {
        try {
            JellyfinHttpStack.executeBytes(failingCall(error), 1024);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(reason, expected.reason);
            assertEquals(detail, expected.detail);
            assertNull(expected.getCause());
        }
    }

    private static Call failingCall(final IOException failure) {
        return new Call() {
            @Override
            public Request request() {
                return new Request.Builder().url("http://example.invalid/").build();
            }

            @Override
            public Response execute() throws IOException {
                throw failure;
            }

            @Override
            public void enqueue(Callback callback) {
                callback.onFailure(this, failure);
            }

            @Override
            public void cancel() {
            }

            @Override
            public boolean isExecuted() {
                return false;
            }

            @Override
            public boolean isCanceled() {
                return false;
            }

            @Override
            public Timeout timeout() {
                return new Timeout();
            }

            @Override
            public Call clone() {
                return this;
            }
        };
    }

    private static String repeat(char c, int n) {
        StringBuilder b = new StringBuilder(n);
        for (int i = 0; i < n; i++) b.append(c);
        return b.toString();
    }
}
