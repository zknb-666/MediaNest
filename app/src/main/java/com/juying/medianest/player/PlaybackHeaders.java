package com.juying.medianest.player;

import java.util.LinkedHashMap;
import java.util.Map;

public final class PlaybackHeaders {
    private PlaybackHeaders() {
    }

    public static Map<String, String> merge(String authorization, Map<String, String> required) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (required != null) {
            for (Map.Entry<String, String> entry : required.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null
                        && !"authorization".equalsIgnoreCase(entry.getKey())) {
                    out.put(entry.getKey(), entry.getValue());
                }
            }
        }
        if (authorization != null && authorization.length() > 0) {
            out.put("Authorization", authorization);
        }
        return out;
    }

    public static Map<String, String> forLocalProxy(AuthProxy proxy, String url) {
        return proxy != null && proxy.ownsUrl(url)
                ? new LinkedHashMap<String, String>() : null;
    }
}
