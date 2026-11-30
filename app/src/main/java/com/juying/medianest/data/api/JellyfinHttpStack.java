package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.NetUtil;
import com.juying.medianest.core.util.Sensitive;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.Map;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

public final class JellyfinHttpStack {
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int MAX_CONTROL_BODY = 512 * 1024;

    private JellyfinHttpStack() {
    }

    public static HttpStack.Response request(String method, String url, Map<String, String> headers,
                                             String body, int connectMs, int readMs) throws FnException {
        byte[] bytes = body == null ? null : body.getBytes(UTF_8);
        return execute(newCall(method, url, headers, bytes, connectMs, readMs));
    }

    public static byte[] requestBytes(String url, Map<String, String> headers, int maxBytes,
                                      int connectMs, int readMs) throws FnException {
        return executeBytes(newCall("GET", url, headers, null, connectMs, readMs), maxBytes);
    }

    public static Call newCall(String method, String url, Map<String, String> headers, byte[] body)
            throws FnException {
        return newCall(method, url, headers, body, 5000, 10000);
    }

    private static Call newCall(String method, String url, Map<String, String> headers, byte[] body,
                                int connectMs, int readMs) throws FnException {
        if (url == null || url.length() == 0) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "请求地址为空");
        }
        try {
            Request.Builder builder = new Request.Builder().url(url);
            builder.header("User-Agent", "FnTV/1.0 (Android TV Client)");
            builder.header("Accept", "application/json, */*");
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        builder.header(entry.getKey(), entry.getValue());
                    }
                }
            }
            RequestBody requestBody = null;
            boolean hasBody = body != null || "POST".equalsIgnoreCase(method)
                    || "PUT".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method);
            if (hasBody && !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
                requestBody = RequestBody.create(JSON, body == null ? new byte[0] : body);
            }
            builder.method(method.toUpperCase(java.util.Locale.US), requestBody);
            return OkHttpClients.withTimeouts(connectMs, readMs).newCall(builder.build());
        } catch (RuntimeException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "请求地址无效");
        }
    }

    public static HttpStack.Response execute(Call call) throws FnException {
        try {
            Response response = call.execute();
            try {
                HttpStack.Response out = new HttpStack.Response();
                out.status = response.code();
                for (Map.Entry<String, java.util.List<String>> entry : response.headers().toMultimap().entrySet()) {
                    if (!entry.getValue().isEmpty()) {
                        out.headers.put(entry.getKey().toLowerCase(java.util.Locale.US), entry.getValue().get(0));
                    }
                }
                ResponseBody body = response.body();
                out.body = body == null ? "" : NetUtil.decodeText(readBytes(body, MAX_CONTROL_BODY));
                return out;
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (IOException ex) {
            throw mapIOException(ex, "网络连接失败：");
        }
    }

    static byte[] executeBytes(Call call, int maxBytes) throws FnException {
        try {
            Response response = call.execute();
            try {
                if (response.code() < 200 || response.code() >= 300) {
                    throw new FnException(FailureReason.SERVER_ERROR, "读取媒体数据失败 HTTP " + response.code());
                }
                ResponseBody body = response.body();
                return body == null ? new byte[0] : readBytes(body, maxBytes);
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (IOException ex) {
            throw mapIOException(ex, "读取媒体数据失败：");
        }
    }

    private static FnException mapIOException(IOException error, String genericDetailPrefix) {
        if (error instanceof SocketTimeoutException) {
            return new FnException(FailureReason.TIMEOUT, "请求超时");
        }
        if (error instanceof UnknownHostException) {
            return new FnException(FailureReason.DNS_FAILED, "无法解析服务器地址");
        }
        if (error instanceof ConnectException) {
            return new FnException(FailureReason.CONNECTION_FAILED, "端口未开放或主机不可达");
        }
        String message = error.getMessage() == null
                ? "" : error.getMessage().toLowerCase(java.util.Locale.US);
        FailureReason reason = message.contains("canceled") ? FailureReason.NETWORK_INTERRUPTED
                : FailureReason.CONNECTION_FAILED;
        String detail = reason == FailureReason.NETWORK_INTERRUPTED
                ? "请求已取消" : genericDetailPrefix + error.getClass().getSimpleName();
        return new FnException(reason, detail);
    }

    private static byte[] readBytes(ResponseBody body, int limit) throws IOException, FnException {
        Buffer buffer = new Buffer();
        long total = 0;
        okio.Source source = body.source();
        while (total <= limit) {
            long read = source.read(buffer, Math.min(8192, limit + 1 - total));
            if (read <= 0) break;
            total += read;
        }
        if (total > limit) {
            throw new FnException(FailureReason.SERVER_ERROR, "响应超过 " + limit + " 字节上限");
        }
        return buffer.readByteArray();
    }

    public static HttpStack.Response probe(String url, int timeoutMs) {
        try {
            return request("GET", url, Collections.<String, String>emptyMap(), null, timeoutMs, timeoutMs);
        } catch (FnException ex) {
            HttpStack.Response out = new HttpStack.Response();
            out.status = -1;
            out.body = Sensitive.sanitize(ex.detail);
            return out;
        } catch (RuntimeException ex) {
            HttpStack.Response out = new HttpStack.Response();
            out.status = -1;
            out.body = Sensitive.sanitize("请求地址无效");
            return out;
        }
    }
}
