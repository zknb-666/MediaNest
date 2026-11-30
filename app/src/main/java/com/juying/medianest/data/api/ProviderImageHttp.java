package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.Sensitive;

import java.io.IOException;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

public final class ProviderImageHttp {
    private ProviderImageHttp() {
    }

    public static byte[] fetch(String url, String token, int maxBytes,
                               int connectMs, int readMs) throws FnException {
        if (url == null || url.length() == 0) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "图片地址为空");
        }
        Request.Builder builder = new Request.Builder().url(url)
                .header("User-Agent", "FnTV/1.0 (Android TV Client)")
                .header("Accept-Encoding", "identity");
        if (token != null && token.length() > 0) builder.header("Authorization", token);
        try {
            Response response = OkHttpClients.withTimeouts(connectMs, readMs).newCall(builder.build()).execute();
            try {
                if (response.code() < 200 || response.code() >= 300) {
                    throw new FnException(FailureReason.SERVER_ERROR,
                            "读取图片失败 HTTP " + response.code() + " @ " + Sensitive.safeUrl(url));
                }
                ResponseBody body = response.body();
                if (body == null) return new byte[0];
                Buffer buffer = new Buffer();
                long total = 0;
                while (total <= maxBytes) {
                    long n = body.source().read(buffer, Math.min(8192, maxBytes + 1 - total));
                    if (n <= 0) break;
                    total += n;
                }
                if (total > maxBytes) {
                    throw new FnException(FailureReason.SERVER_ERROR, "图片超过 " + maxBytes + " 字节上限");
                }
                return buffer.readByteArray();
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED,
                    "读取图片失败：" + ex.getClass().getSimpleName());
        }
    }
}
