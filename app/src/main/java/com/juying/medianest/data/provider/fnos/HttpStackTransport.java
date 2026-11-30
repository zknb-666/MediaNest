package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FnException;
import com.juying.medianest.data.api.HttpStack;

import java.nio.charset.Charset;
import java.util.Map;

public final class HttpStackTransport implements FnHttpTransport {
    public static final HttpStackTransport INSTANCE = new HttpStackTransport();
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private HttpStackTransport() {
    }

    @Override
    public HttpStack.Response request(String method, String url, Map<String, String> headers,
                                      byte[] body, int connectMs, int readMs) throws FnException {
        return HttpStack.request(method, url, headers, body == null ? null : new String(body, UTF_8),
                connectMs, readMs);
    }

    @Override
    public byte[] requestBytes(String url, Map<String, String> headers, int maxBytes,
                               int connectMs, int readMs) throws FnException {
        return HttpStack.requestBytes(url, headers, maxBytes, connectMs, readMs);
    }
}
