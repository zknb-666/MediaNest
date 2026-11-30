package com.juying.medianest.data.provider.jellyfin;

import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.core.model.StreamCandidate;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JellyfinPlaybackTest {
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
    public void keepsOfficialTranscodingUrlAndRequiredHeaders() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"MediaSources\":[{"
                + "\"Id\":\"source-1\",\"Container\":\"mkv\",\"Protocol\":\"Http\","
                + "\"SupportsDirectStream\":true,"
                + "\"TranscodingUrl\":\"/Videos/item-1/master.m3u8?PlaySessionId=session-1\","
                + "\"RequiredHttpHeaders\":{\"X-Playback-Token\":\"header-secret\"}}]}"));
        MediaItem item = item("Movie");
        List<StreamCandidate> candidates = new JellyfinApi().getStreams(config(), item, null);
        StreamCandidate tx = find(candidates, ":transcode");
        assertTrue(tx.officialPlaybackUrl);
        assertEquals("/Videos/item-1/master.m3u8?PlaySessionId=session-1",
                tx.url.substring(server.url("/").toString().length() - 1));
        assertEquals("header-secret", tx.requestHeaders.get("X-Playback-Token"));
        assertEquals(tx.url, new JellyfinApi().resolveTranscodeUrl(config(), item, tx));
        assertFalse(tx.toJson().toString().contains("header-secret"));
    }

    @Test
    public void liveUsesLiveStreamIdAndSendsAutoOpen() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"MediaSources\":[{"
                + "\"Id\":\"channel-source\",\"Container\":\"ts\",\"Protocol\":\"Live\","
                + "\"LiveStreamId\":\"live-42\",\"RequiresOpening\":true,"
                + "\"AutoOpenLiveStream\":true}]}"));
        MediaItem item = item("LiveChannel");
        List<StreamCandidate> candidates = new JellyfinApi().getStreams(config(), item, null);
        StreamCandidate original = find(candidates, ":original");
        assertTrue(original.id.startsWith("live:"));
        assertTrue(original.url.contains("/Videos/live-42/stream.ts"));
        assertTrue(original.directPlayback);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Items/item-1/PlaybackInfo", request.getPath().split("\\?")[0]);
        assertTrue(request.getBody().readUtf8().contains("\"AutoOpenLiveStream\":true"));
    }

    private MediaItem item(String type) {
        MediaItem item = new MediaItem();
        item.guid = "item-1";
        item.mediaGuid = "item-1";
        item.mediaType = type;
        item.type = type;
        item.title = "Test item";
        item.container = "mkv";
        return item;
    }

    private ServerConfig config() {
        ServerConfig cfg = new ServerConfig();
        cfg.apiMode = "JELLYFIN";
        cfg.baseUrl = server.url("/").toString();
        cfg.userId = "user-1";
        cfg.token = "runtime-token";
        cfg.deviceId = "test-device";
        cfg.connectTimeoutMs = 3000;
        cfg.readTimeoutMs = 3000;
        return cfg;
    }

    private StreamCandidate find(List<StreamCandidate> candidates, String suffix) {
        for (StreamCandidate candidate : candidates) {
            if (candidate.id.endsWith(suffix)) return candidate;
        }
        throw new AssertionError("missing candidate " + suffix);
    }
}
