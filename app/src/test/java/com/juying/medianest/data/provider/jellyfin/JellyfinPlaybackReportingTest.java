package com.juying.medianest.data.provider.jellyfin;

import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.ServerConfig;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Jellyfin 播放上报协议契约：官方客户端用 PlaySessionId 关联会话，
 * 退出时携带真实位置；缺位置不得回写 0 抹掉已保存进度。
 */
public class JellyfinPlaybackReportingTest {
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
    public void playbackStartPostsSessionsPlayingWithPlaySessionId() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        new JellyfinApi().reportPlaybackStart(config(), item(), playLink());
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Sessions/Playing", request.getPath());
        String body = request.getBody().readUtf8();
        assertTrue(body.contains("\"ItemId\":\"item-1\""));
        assertTrue(body.contains("\"MediaSourceId\":\"item-1\""));
        assertTrue(body.contains("\"PlaySessionId\":\"ps-1\""));
        assertTrue(body.contains("\"CanSeek\":true"));
        assertTrue(body.contains("\"IsPaused\":false"));
        assertFalse(body.contains("\"SessionId\""));
    }

    @Test
    public void quitCarriesRealPositionInStopped() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        new JellyfinApi().quitPlaySession(config(), playLink(), 3661);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Sessions/Playing/Stopped", request.getPath());
        String body = request.getBody().readUtf8();
        assertTrue(body.contains("\"PlaySessionId\":\"ps-1\""));
        assertFalse(body.contains("\"SessionId\""));
        assertTrue(body.contains("\"PositionTicks\":36610000000"));
        assertFalse(body.contains("\"Played\""));
    }

    @Test
    public void progressUsesPlaySessionIdAndReportsPosition() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        server.enqueue(new MockResponse().setBody("{}"));
        new JellyfinApi().reportProgress(config(), item(), 42, false, playLink());
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Sessions/Playing/Progress", request.getPath());
        String body = request.getBody().readUtf8();
        assertTrue(body.contains("\"PlaySessionId\":\"ps-1\""));
        assertFalse(body.contains("\"SessionId\""));
        assertTrue(body.contains("\"ItemId\":\"item-1\""));
        assertTrue(body.contains("\"PositionTicks\":420000000"));
        assertTrue(body.contains("\"CanSeek\":true"));
    }

    @Test
    public void progressAlsoPersistsPositionInUserData() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        server.enqueue(new MockResponse().setBody("{}"));
        new JellyfinApi().reportProgress(config(), item(), 42, false, playLink());
        RecordedRequest progress = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Sessions/Playing/Progress", progress.getPath());
        RecordedRequest userData = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/UserItems/item-1/UserData", userData.getPath());
        String body = userData.getBody().readUtf8();
        assertTrue(body.contains("\"PlaybackPositionTicks\":420000000"));
        assertFalse(body.contains("\"Played\""));
        assertFalse(body.contains("\"PlaySessionId\""));
    }

    @Test
    public void quitWithItemPersistsPositionAfterStopped() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        server.enqueue(new MockResponse().setBody("{}"));
        new JellyfinApi().quitPlaySession(config(), item(), playLink(), 900);
        RecordedRequest stopped = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Sessions/Playing/Stopped", stopped.getPath());
        String stoppedBody = stopped.getBody().readUtf8();
        assertTrue(stoppedBody.contains("\"PositionTicks\":9000000000"));
        assertTrue(stoppedBody.contains("\"ItemId\":\"item-1\""));
        RecordedRequest userData = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/UserItems/item-1/UserData", userData.getPath());
        assertTrue(userData.getBody().readUtf8()
                .contains("\"PlaybackPositionTicks\":9000000000"));
    }

    @Test
    public void quitWithItemUnknownPositionSkipsUserData() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        new JellyfinApi().quitPlaySession(config(), item(), playLink(), -1);
        RecordedRequest stopped = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Sessions/Playing/Stopped", stopped.getPath());
        assertFalse(stopped.getBody().readUtf8().contains("PositionTicks"));
        assertNull(server.takeRequest(500, TimeUnit.MILLISECONDS));
    }

    @Test
    public void endedProgressMarksPlayedThenStopsWithZeroPosition() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        server.enqueue(new MockResponse().setBody("{}"));
        new JellyfinApi().reportProgress(config(), item(), 60, true, playLink());
        RecordedRequest userData = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/UserItems/item-1/UserData", userData.getPath());
        String userDataBody = userData.getBody().readUtf8();
        assertTrue(userDataBody.contains("\"Played\":true"));
        assertTrue(userDataBody.contains("\"PlaybackPositionTicks\":0"));
        RecordedRequest stopped = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Sessions/Playing/Stopped", stopped.getPath());
        String stoppedBody = stopped.getBody().readUtf8();
        assertTrue(stoppedBody.contains("\"PlaySessionId\":\"ps-1\""));
        assertFalse(stoppedBody.contains("\"SessionId\""));
        assertTrue(stoppedBody.contains("\"PositionTicks\":0"));
    }

    @Test
    public void quitWithoutKnownPositionOmitsTicksInsteadOfZeroing() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        new JellyfinApi().quitPlaySession(config(), playLink());
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Sessions/Playing/Stopped", request.getPath());
        String body = request.getBody().readUtf8();
        assertTrue(body.contains("\"PlaySessionId\":\"ps-1\""));
        assertFalse(body.contains("\"SessionId\""));
        assertFalse(body.contains("PositionTicks"));
    }

    @Test
    public void heartbeatUsesPlaySessionIdWithoutPosition() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        new JellyfinApi().touchPlaySession(config(), playLink());
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Sessions/Playing/Progress", request.getPath());
        String body = request.getBody().readUtf8();
        assertTrue(body.contains("\"PlaySessionId\":\"ps-1\""));
        assertFalse(body.contains("\"SessionId\""));
        assertTrue(body.contains("\"IsPaused\":false"));
        assertFalse(body.contains("PositionTicks"));
    }

    private MediaItem item() {
        MediaItem item = new MediaItem();
        item.guid = "item-1";
        item.mediaGuid = "item-1";
        item.mediaType = "Movie";
        item.type = "Movie";
        item.title = "Test item";
        return item;
    }

    private String playLink() {
        return "http://127.0.0.1:9999/Videos/item-1/master.m3u8"
                + "?MediaSourceId=item-1&PlaySessionId=ps-1";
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
}
