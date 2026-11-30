package com.juying.medianest.core.util;

import android.util.Log;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class LTest {
    @Before
    public void clearCapturedLogs() {
        Log.entries.clear();
    }

    @After
    public void avoidLeakingLogsBetweenTests() {
        Log.entries.clear();
    }

    @Test
    public void everyLogLevelSanitizesLocationsAndMessages() {
        String where = "open http://10.0.2.15:8096/Videos/42/stream?token=where-secret";
        String message = "Cookie: sid=abc; auth=xyz; https://example.test/video.ts?token=msg-secret";

        L.d(where, message);
        L.i(where, message);
        L.w(where, message);
        L.e(where, message);

        assertEquals(4, Log.entries.size());
        for (String entry : Log.entries) {
            assertEquals("FnTV: [open http://[HOST]:8096/Videos/42/stream] "
                    + "Cookie: [REDACTED]", entry);
        }
    }

    @Test
    public void throwableLoggingDoesNotLeakExceptionDetails() {
        IOException error = new IOException(
                "failed http://10.0.2.15:8096/stream.m3u8?token=exception-secret "
                        + "at 192.0.2.42; Authorization: Digest response=digest-secret");

        L.e("Player", "open failed", error);

        assertEquals(1, Log.entries.size());
        String entry = Log.entries.get(0);
        assertEquals("FnTV: [Player] open failed java.io.IOException: "
                + "failed http://[HOST]:8096/stream.m3u8 at [HOST]; "
                + "Authorization: [REDACTED]", entry);
        assertFalse(entry.contains("exception-secret"));
        assertFalse(entry.contains("digest-secret"));
        assertFalse(entry.contains("10.0.2.15"));
        assertFalse(entry.contains("192.0.2.42"));
    }
}
