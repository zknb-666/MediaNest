package com.juying.medianest.data.api;

import android.content.Context;

import com.juying.medianest.core.util.L;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * 老设备（Android 4.x / API 16-19）的系统 TLS 栈默认只启用 TLS 1.0，
 * 也不支持 ECDHE + AES-GCM 之类现代套件，访问 GitHub 等只接受 TLS 1.2 的服务时
 * 会以 {@code SSL23_GET_SERVER_HELLO:sslv3 alert handshake failure} 直接失败。
 *
 * Conscrypt 自带 BoringSSL，在 API 16 上就能提供 TLS 1.2 + SNI + AES-GCM。
 * 另外 Android 4.x 的信任库早于 GitHub 现在使用的 Sectigo 根证书，直接连仍会报
 * {@code Trust anchor for certification path not found}，因此额外内置这个公共根；
 * 校验依然完整，只是把缺失的根补进信任链，并没有跳过校验。
 */
public final class TlsCompat {

    private static final String TAG = "TLS";
    private static final String PROVIDER_NAME = "Conscrypt";
    private static final String EXTRA_ROOT_ASSET = "certs/extra_roots.pem";

    private static volatile boolean initAttempted;
    private static volatile List<X509Certificate> extraRoots;

    private static volatile boolean resolved;
    private static volatile SSLSocketFactory factory;

    private TlsCompat() {
    }

    /** 主进程启动时调用一次，加载内置补充根证书。 */
    public static void init(Context context) {
        if (initAttempted) {
            return;
        }
        synchronized (TlsCompat.class) {
            if (initAttempted) {
                return;
            }
            initAttempted = true;
            try {
                InputStream in = context.getAssets().open(EXTRA_ROOT_ASSET);
                try {
                    CertificateFactory cf = CertificateFactory.getInstance("X.509");
                    Collection<? extends Certificate> certs = cf.generateCertificates(in);
                    List<X509Certificate> loaded = new ArrayList<X509Certificate>();
                    for (Certificate cert : certs) {
                        if (cert instanceof X509Certificate) {
                            loaded.add((X509Certificate) cert);
                        }
                    }
                    extraRoots = loaded;
                } finally {
                    try {
                        in.close();
                    } catch (Throwable ignored) {
                    }
                }
                L.i(TAG, "已加载补充根证书 " + (extraRoots == null ? 0 : extraRoots.size()) + " 个");
            } catch (Throwable t) {
                L.w(TAG, "补充根证书不可用，仅使用系统根：" + t.getClass().getSimpleName());
            }
        }
    }

    /** 返回兼容老设备的 socket factory；Conscrypt 不可用时返回 null，回退系统实现。 */
    public static SSLSocketFactory socketFactory() {
        if (resolved) {
            return factory;
        }
        synchronized (TlsCompat.class) {
            if (resolved) {
                return factory;
            }
            try {
                Provider provider = conscryptProvider();
                SSLContext context = SSLContext.getInstance("TLS", provider);
                context.init(null, trustManagers(provider), null);
                factory = new ProtocolSafeFactory(context.getSocketFactory());
                L.i(TAG, "HTTPS 已切换到 Conscrypt（老设备补齐 TLS 1.2）");
            } catch (Throwable t) {
                L.w(TAG, "Conscrypt 初始化失败，HTTPS 继续使用系统 TLS：" + t);
            }
            resolved = true;
            return factory;
        }
    }

    /** 给 https 的 HttpURLConnection 换上兼容实现；http 连接原样返回。 */
    public static void apply(HttpURLConnection conn) {
        if (!(conn instanceof HttpsURLConnection)) {
            return;
        }
        SSLSocketFactory f = socketFactory();
        if (f != null) {
            ((HttpsURLConnection) conn).setSSLSocketFactory(f);
        }
    }

    private static Provider conscryptProvider() {
        Provider provider = Security.getProvider(PROVIDER_NAME);
        if (provider != null) {
            return provider;
        }
        return org.conscrypt.Conscrypt.newProvider();
    }

    /** 系统根优先，系统校验失败时再尝试内置补充根。 */
    private static TrustManager[] trustManagers(Provider provider) throws Exception {
        X509TrustManager system = trustManager(null, provider);
        List<X509Certificate> roots = extraRoots;
        if (roots == null || roots.isEmpty()) {
            return new TrustManager[]{system};
        }
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        for (int i = 0; i < roots.size(); i++) {
            store.setCertificateEntry("medianest-extra-root-" + i, roots.get(i));
        }
        X509TrustManager extra = trustManager(store, provider);
        return new TrustManager[]{new CompositeTrustManager(system, extra)};
    }

    private static X509TrustManager trustManager(KeyStore store, Provider provider) throws Exception {
        TrustManagerFactory tmf = newTrustManagerFactory(provider);
        tmf.init(store);
        TrustManager[] managers = tmf.getTrustManagers();
        for (int i = 0; i < managers.length; i++) {
            if (managers[i] instanceof X509TrustManager) {
                return (X509TrustManager) managers[i];
            }
        }
        throw new IllegalStateException("没有可用的 X509TrustManager");
    }

    /**
     * 优先用系统 JSSE 实现读取系统根证书；Conscrypt 的 TrustManagerFactory
     * 注册的算法名与系统实现不同，逐个回退，避免 NoSuchAlgorithmException。
     */
    private static TrustManagerFactory newTrustManagerFactory(Provider preferred) throws Exception {
        Provider system = Security.getProvider("AndroidOpenSSL");
        TrustManagerFactory tmf = tryTrustManagerFactory("X.509", system);
        if (tmf == null) {
            tmf = tryTrustManagerFactory("X.509", preferred);
        }
        if (tmf == null) {
            tmf = tryTrustManagerFactory("PKIX", system);
        }
        if (tmf == null) {
            tmf = tryTrustManagerFactory("PKIX", preferred);
        }
        if (tmf == null) {
            tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        }
        return tmf;
    }

    private static TrustManagerFactory tryTrustManagerFactory(String algorithm, Provider provider) {
        if (provider == null) {
            return null;
        }
        try {
            return TrustManagerFactory.getInstance(algorithm, provider);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * 包一层：Android 4.x 的 HttpURLConnection 偶尔会把 enabled protocols 设成
     * SSLv3-only，Conscrypt 过滤 SSLv3 后得到空列表并抛
     * "No enabled protocols"，这里显式指定可用的 TLS 版本。
     */
    private static final class ProtocolSafeFactory extends SSLSocketFactory {

        private final SSLSocketFactory delegate;

        ProtocolSafeFactory(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        public Socket createSocket() throws IOException {
            return prepare(delegate.createSocket());
        }

        public Socket createSocket(Socket s, String host, int port, boolean autoClose)
                throws IOException {
            return prepare(delegate.createSocket(s, host, port, autoClose));
        }

        public Socket createSocket(String host, int port) throws IOException {
            return prepare(delegate.createSocket(host, port));
        }

        public Socket createSocket(String host, int port, InetAddress localHost, int localPort)
                throws IOException {
            return prepare(delegate.createSocket(host, port, localHost, localPort));
        }

        public Socket createSocket(InetAddress host, int port) throws IOException {
            return prepare(delegate.createSocket(host, port));
        }

        public Socket createSocket(InetAddress address, int port,
                                   InetAddress localAddress, int localPort) throws IOException {
            return prepare(delegate.createSocket(address, port, localAddress, localPort));
        }

        private Socket prepare(Socket socket) {
            if (!(socket instanceof SSLSocket)) {
                return socket;
            }
            SSLSocket ssl = (SSLSocket) socket;
            String[] supported = ssl.getSupportedProtocols();
            List<String> protocols = new ArrayList<String>();
            for (int i = 0; i < supported.length; i++) {
                String p = supported[i];
                if ("TLSv1.2".equals(p) || "TLSv1.1".equals(p) || "TLSv1".equals(p)) {
                    protocols.add(p);
                }
            }
            if (!protocols.isEmpty()) {
                ssl.setEnabledProtocols(protocols.toArray(new String[protocols.size()]));
            }

            return socket;
        }
    }

    private static final class CompositeTrustManager implements X509TrustManager {

        private final X509TrustManager primary;
        private final X509TrustManager fallback;

        CompositeTrustManager(X509TrustManager primary, X509TrustManager fallback) {
            this.primary = primary;
            this.fallback = fallback;
        }

        public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            primary.checkClientTrusted(chain, authType);
        }

        public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            try {
                primary.checkServerTrusted(chain, authType);
            } catch (CertificateException failed) {
                try {
                    fallback.checkServerTrusted(chain, authType);
                } catch (CertificateException ignored) {
                    throw failed;
                }
            }
        }

        public X509Certificate[] getAcceptedIssuers() {
            X509Certificate[] a = primary.getAcceptedIssuers();
            X509Certificate[] b = fallback.getAcceptedIssuers();
            if (b == null || b.length == 0) {
                return a == null ? new X509Certificate[0] : a;
            }
            if (a == null || a.length == 0) {
                return b;
            }
            X509Certificate[] merged = new X509Certificate[a.length + b.length];
            System.arraycopy(a, 0, merged, 0, a.length);
            System.arraycopy(b, 0, merged, a.length, b.length);
            return merged;
        }
    }
}