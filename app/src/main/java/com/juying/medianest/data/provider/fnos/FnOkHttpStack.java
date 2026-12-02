package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.NetUtil;
import com.juying.medianest.data.api.HttpStack;
import com.juying.medianest.data.api.OkHttpClients;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

import okhttp3.CookieJar;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

public final class FnOkHttpStack implements FnHttpTransport {
    public static final FnHttpTransport INSTANCE = new FnOkHttpStack();
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int LIMIT = 8 * 1024 * 1024;
    private static final OkHttpClient CLIENT = OkHttpClients.withTimeouts(5000, 10000).newBuilder()
            .protocols(Collections.singletonList(Protocol.HTTP_1_1))
            .cookieJar(CookieJar.NO_COOKIES)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    private FnOkHttpStack() {
    }

    public static FnHttpTransport get() {
        return INSTANCE;
    }

    @Override
    public HttpStack.Response request(String method, String url, Map<String, String> headers,
                                      byte[] body, int connectMs, int readMs) throws FnException {
        try {
            OkHttpClient client = CLIENT.newBuilder()
                    .connectTimeout(connectMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .readTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .writeTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .build();
            Request.Builder builder = new Request.Builder().url(url)
                    .header("User-Agent", "FnTV/1.0 (Android TV Client)");
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    builder.header(entry.getKey(), entry.getValue());
                }
            }
            builder.header("Accept", "application/json, */*")
                    .header("Content-Type", "application/json")
                    .header("Accept-Encoding", "identity")
                    .header("Connection", "close");
            String requestMethod = method.toUpperCase(Locale.US);
            byte[] wireBody = body;
            if ((wireBody == null || wireBody.length == 0)
                    && !"GET".equals(requestMethod) && !"HEAD".equals(requestMethod)) {
                wireBody = "{}".getBytes(UTF_8);
            }
            RequestBody requestBody = wireBody == null ? null : RequestBody.create(JSON, wireBody);
            builder.method(requestMethod, requestBody);
            Response response = client.newCall(builder.build()).execute();
            try {
                HttpStack.Response out = new HttpStack.Response();
                out.status = response.code();
                for (Map.Entry<String, java.util.List<String>> entry : response.headers().toMultimap().entrySet()) {
                    if (!entry.getValue().isEmpty()) {
                        out.headers.put(entry.getKey().toLowerCase(Locale.US), entry.getValue().get(0));
                    }
                }
                ResponseBody responseBody = response.body();
                out.body = responseBody == null ? "" : NetUtil.decodeText(read(responseBody, LIMIT));
                return out;
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (SocketTimeoutException ex) {
            throw new FnException(FailureReason.TIMEOUT, "请求超时");
        } catch (UnknownHostException ex) {
            throw new FnException(FailureReason.DNS_FAILED, "无法解析服务器地址");
        } catch (ConnectException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "端口未开放或主机不可达");
        } catch (IOException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED,
                    "网络连接失败：" + ex.getClass().getSimpleName());
        } catch (RuntimeException ex) {
            throw invalidRequest(ex);
        }
    }

    @Override
    public byte[] requestBytes(String url, Map<String, String> headers, int maxBytes,
                               int connectMs, int readMs) throws FnException {
        try {
            Request.Builder builder = new Request.Builder().url(url)
                    .header("User-Agent", "FnTV/1.0 (Android TV Client)");
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    builder.header(entry.getKey(), entry.getValue());
                }
            }
            builder.header("Accept-Encoding", "identity")
                    .header("Connection", "close")
                    .header("Range", "bytes=0-" + (maxBytes - 1));
            OkHttpClient client = CLIENT.newBuilder()
                    .connectTimeout(connectMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .readTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .build();
            Response response = client.newCall(builder.build()).execute();
            try {
                if (response.code() < 200 || response.code() >= 300) {
                    throw new FnException(FailureReason.SERVER_ERROR,
                            "读取媒体分片失败 HTTP " + response.code());
                }
                ResponseBody body = response.body();
                return body == null ? new byte[0] : read(body, maxBytes);
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (SocketTimeoutException ex) {
            throw new FnException(FailureReason.TIMEOUT, "媒体分片读取超时");
        } catch (IOException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED,
                    "读取媒体分片失败：" + ex.getClass().getSimpleName());
        } catch (RuntimeException ex) {
            throw invalidRequest(ex);
        }
    }

    private static FnException invalidRequest(RuntimeException error) {
        return new FnException(FailureReason.CONNECTION_FAILED,
                "请求参数无效（" + error.getClass().getSimpleName() + "）");
    }

    private static byte[] read(ResponseBody body, int limit) throws IOException, FnException {
        Buffer buffer = new Buffer();
        long total = 0;
        while (total <= limit) {
            long n = body.source().read(buffer, Math.min(8192, limit + 1 - total));
            if (n <= 0) break;
            total += n;
        }
        if (total > limit) {
            throw new FnException(FailureReason.SERVER_ERROR, "响应超过 " + limit + " 字节上限");
        }
        return buffer.readByteArray();
    }
}
