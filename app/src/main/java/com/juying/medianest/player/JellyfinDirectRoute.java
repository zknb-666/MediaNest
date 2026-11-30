package com.juying.medianest.player;

import com.juying.medianest.core.model.StreamCandidate;

import java.net.URI;
import java.util.HashSet;
import java.util.Set;

public final class JellyfinDirectRoute {
    private final Set<String> proxyAttempted = new HashSet<String>();

    public boolean requiresProxy(StreamCandidate candidate, String serverBaseUrl,
                                 boolean externalPlayer, boolean sendsHeadersOnSegments) {
        if (candidate == null || !candidate.directPlayback || candidate.requestHeaders.isEmpty()
                || !sameOrigin(candidate.url, serverBaseUrl)) {
            return false;
        }
        return externalPlayer || ("hls".equalsIgnoreCase(candidate.protocol) && !sendsHeadersOnSegments);
    }

    public boolean requiresProxyForExternal(StreamCandidate candidate, String serverBaseUrl) {
        return requiresProxy(candidate, serverBaseUrl, true, false);
    }

    public boolean fallbackOnce(StreamCandidate candidate, String serverBaseUrl, int directFailures) {
        if (candidate == null || !candidate.directPlayback || directFailures < 2
                || !sameOrigin(candidate.url, serverBaseUrl)
                || !proxyAttempted.add(candidate.id)) {
            return false;
        }
        return true;
    }

    public void reset() {
        proxyAttempted.clear();
    }

    public int proxyFallbackCount() {
        return proxyAttempted.size();
    }

    private static boolean sameOrigin(String first, String second) {
        try {
            URI a = new URI(first);
            URI b = new URI(second);
            return a.getScheme().equalsIgnoreCase(b.getScheme())
                    && host(a).equalsIgnoreCase(host(b)) && port(a) == port(b);
        } catch (Exception e) {
            return false;
        }
    }

    private static String host(URI uri) {
        return uri.getHost() == null ? "" : uri.getHost();
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
    }
}
