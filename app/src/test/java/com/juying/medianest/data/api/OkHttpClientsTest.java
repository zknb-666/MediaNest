package com.juying.medianest.data.api;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyManagementException;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLContextSpi;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSessionContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;

import okhttp3.OkHttpClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class OkHttpClientsTest {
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
        final ClassLoader parent = OkHttpClientsTest.class.getClassLoader();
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
}
