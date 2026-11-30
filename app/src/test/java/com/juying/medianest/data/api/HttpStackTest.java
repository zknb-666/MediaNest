package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

public class HttpStackTest {
    @Test
    public void ioExceptionDetailsAreSanitizedBeforeEnteringFnException() {
        IOException error = new IOException(
                "read failed http://10.0.2.15:8096/stream.ts?token=io-secret "
                        + "at 192.0.2.42; Cookie: sid=abc; auth=xyz");

        FnException failure = HttpStack.connectionFailure(error,
                "http://10.0.2.15:8096/Items?api_key=url-secret");

        assertEquals(FailureReason.CONNECTION_FAILED, failure.reason);
        assertEquals("read failed http://[HOST]:8096/stream.ts at [HOST]"
                + "; Cookie: [REDACTED] @ http://[HOST]:8096/Items", failure.detail);
        assertFalse(failure.getMessage().contains("io-secret"));
        assertFalse(failure.getMessage().contains("url-secret"));
        assertFalse(failure.userMessage().contains("10.0.2.15"));
        assertNull(failure.getCause());
    }

    @Test
    public void tlsIOExceptionDetailsAreSanitizedBeforeEnteringFnException() {
        IOException error = new IOException(
                "SSL handshake failed for https://nas.local/Items?token=tls-secret");

        FnException failure = HttpStack.connectionFailure(error,
                "https://nas.local/Items?token=url-secret");

        assertEquals(FailureReason.CONNECTION_FAILED, failure.reason);
        assertEquals("HTTPS 握手失败（老设备可能不支持 TLS 1.2）："
                + "SSL handshake failed for https://[HOST]/Items", failure.detail);
        assertFalse(failure.getMessage().contains("tls-secret"));
        assertFalse(failure.getMessage().contains("url-secret"));
        assertNull(failure.getCause());
    }
}
