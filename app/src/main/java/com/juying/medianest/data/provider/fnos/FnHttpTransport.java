package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FnException;
import com.juying.medianest.data.api.HttpStack;

import java.util.Map;

public interface FnHttpTransport {
    HttpStack.Response request(String method, String url, Map<String, String> headers,
                               byte[] body, int connectMs, int readMs) throws FnException;
    byte[] requestBytes(String url, Map<String, String> headers, int maxBytes,
                        int connectMs, int readMs) throws FnException;
}
