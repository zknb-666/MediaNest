package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FnException;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class ProviderImageHttpTest {
    private MockWebServer server;

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void sendsTokenAndReturnsExactBytes() throws Exception {
        byte[] image = new byte[]{1, 2, 3, 4};
        server.enqueue(new MockResponse().setBody(new okio.Buffer().write(image)));
        assertArrayEquals(image, ProviderImageHttp.fetch(server.url("/Items/id/Primary").toString(),
                "MediaBrowser Token=\"runtime-token\"", 2 * 1024 * 1024, 3000, 3000));
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("MediaBrowser Token=\"runtime-token\"", request.getHeader("Authorization"));
    }

    @Test
    public void rejectsOversizeImageWithoutReturningTruncatedBitmap() throws Exception {
        server.enqueue(new MockResponse().setBody(new okio.Buffer().write(new byte[1025])));
        try {
            ProviderImageHttp.fetch(server.url("/image").toString(), null, 1024, 3000, 3000);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(true, expected.detail.contains("1024"));
        }
    }

    @Test
    public void emptyTokenDoesNotSendAuthorization() throws Exception {
        server.enqueue(new MockResponse().setBody(new okio.Buffer().write(new byte[]{1})));
        ProviderImageHttp.fetch(server.url("/image").toString(), "", 1024, 3000, 3000);
        assertEquals(null, server.takeRequest(5, TimeUnit.SECONDS).getHeader("Authorization"));
    }
}
