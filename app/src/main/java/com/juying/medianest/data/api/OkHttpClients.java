package com.juying.medianest.data.api;

import com.juying.medianest.core.util.L;

import java.security.Security;
import java.util.Arrays;

import okhttp3.ConnectionSpec;
import okhttp3.OkHttpClient;
import okhttp3.TlsVersion;

public final class OkHttpClients {
    private static final String CONSCRYPT_PROVIDER = "Conscrypt";
    private static volatile boolean conscryptInstallAttempted;

    private static final class BaseClientHolder {
        private static final OkHttpClient BASE = createBaseClient();
    }

    private OkHttpClients() {
    }

    public static void installConscrypt() {
        if (conscryptInstallAttempted) {
            return;
        }
        synchronized (OkHttpClients.class) {
            if (conscryptInstallAttempted) {
                return;
            }
            conscryptInstallAttempted = true;
            try {
                if (Security.getProvider(CONSCRYPT_PROVIDER) == null) {
                    java.security.Provider provider = org.conscrypt.Conscrypt.newProvider();
                    Security.insertProviderAt(provider, 1);
                }
            } catch (Throwable t) {
                L.w("OkHttp", "Conscrypt 初始化失败，使用平台 TLS：" + t.getClass().getSimpleName());
            }
        }
    }

    public static OkHttpClient withTimeouts(int connectMs, int readMs) {
        installConscrypt();
        return BaseClientHolder.BASE.newBuilder()
                .connectTimeout(connectMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .writeTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build();
    }

    private static OkHttpClient createBaseClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .connectionSpecs(Arrays.asList(ConnectionSpec.CLEARTEXT, new ConnectionSpec.Builder(
                        ConnectionSpec.MODERN_TLS).tlsVersions(TlsVersion.TLS_1_2).build()))
                .build();
    }
}
