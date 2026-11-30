package com.juying.medianest.data.provider.jellyfin;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.ServerConfig;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class JellyfinApiTest {
    private MockWebServer server;
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<RecordedRequest>();

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                requests.add(request);
                String path = request.getPath();
                if (path.startsWith("/Users/AuthenticateByName")) {
                    return new MockResponse().setBody("{\"AccessToken\":\"new-token\",\"User\":{\"Id\":\"user-1\"}}");
                }
                if (path.startsWith("/UserViews")) {
                    String auth = request.getHeader("Authorization");
                    if ("MediaBrowser Token=\"old-token\"".equals(auth)) {
                        return new MockResponse().setResponseCode(401).setBody("unauthorized");
                    }
                    return new MockResponse().setBody("{\"Items\":[]}");
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void unauthorizedRequestReloginsAndReplaysOnce() throws Exception {
        ServerConfig cfg = config();
        cfg.token = "old-token";
        cfg.userId = "user-1";
        new JellyfinApi().listLibraries(cfg);
        assertEquals("new-token", cfg.token);
        assertEquals(2, countPath("/UserViews"));
        assertEquals(1, countPath("/Users/AuthenticateByName"));
        RecordedRequest replay = requests.get(2);
        assertEquals("MediaBrowser Token=\"new-token\"", replay.getHeader("Authorization"));
        RecordedRequest login = requests.get(1);
        assertTrue(login.getHeader("Authorization").contains("DeviceId="));
        assertFalse(login.getHeader("Authorization").contains("new-token"));
        assertLegacyTransport(requests.get(0));
        assertLegacyTransport(login);
        assertLegacyTransport(replay);
    }

    @Test
    public void secondUnauthorizedResponseIsNotRetriedAgain() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                requests.add(request);
                if (request.getPath().startsWith("/Users/AuthenticateByName")) {
                    return new MockResponse().setBody("{\"AccessToken\":\"new-token\",\"User\":{\"Id\":\"user-1\"}}");
                }
                return new MockResponse().setResponseCode(401);
            }
        });
        ServerConfig cfg = config();
        cfg.token = "old-token";
        cfg.userId = "user-1";
        try {
            new JellyfinApi().listLibraries(cfg);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(401, expected.httpCode);
        }
        assertEquals(1, countPath("/Users/AuthenticateByName"));
        assertEquals(2, countPath("/UserViews"));
    }

    @Test
    public void malformedSubtitleUrlIsSanitized() throws Exception {
        String guid = "http://[ malformed-host ]/Videos/item/private-source/Subtitles/0/"
                + "Stream.srt?token=subtitle-secret";
        try {
            new JellyfinApi().subtitleContent(config(), guid, "srt");
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(FailureReason.CONNECTION_FAILED, expected.reason);
            assertEquals("请求地址无效", expected.detail);
            assertFalse(expected.getMessage().contains("malformed-host"));
            assertFalse(expected.getMessage().contains("subtitle-secret"));
            assertFalse(expected.userMessage().contains("malformed-host"));
            assertFalse(expected.userMessage().contains("subtitle-secret"));
            assertNull(expected.getCause());
        }
    }

    @Test
    public void subtitleHttpErrorDoesNotExposeUrl() throws Exception {
        String guid = server.url("/Videos/item/private-source/Subtitles/0/Stream.srt")
                .newBuilder().addQueryParameter("token", "subtitle-secret").build().toString();
        try {
            new JellyfinApi().subtitleContent(config(), guid, "srt");
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(404, expected.httpCode);
            assertEquals(FailureReason.SERVER_ERROR, expected.reason);
            assertFalse(expected.detail.contains("127.0.0.1"));
            assertFalse(expected.detail.contains("private-source"));
            assertFalse(expected.detail.contains("subtitle-secret"));
            assertFalse(expected.getMessage().contains("127.0.0.1"));
            assertFalse(expected.getMessage().contains("private-source"));
            assertFalse(expected.getMessage().contains("subtitle-secret"));
            assertFalse(expected.userMessage().contains("127.0.0.1"));
            assertFalse(expected.userMessage().contains("private-source"));
            assertFalse(expected.userMessage().contains("subtitle-secret"));
        }
        assertLegacyTransport(server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS));
    }

    @Test
    public void probeUsesLegacyTransport() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                requests.add(request);
                return new MockResponse().setBody(
                        "{\"ProductName\":\"Jellyfin Server\",\"ServerName\":\"test\"}");
            }
        });
        assertTrue(JellyfinApi.probe(server.url("/").toString()) != null);
        RecordedRequest request = server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals("/System/Info/Public", request.getPath());
        assertLegacyTransport(request);
    }

    @Test
    public void resumeMoviesExposeWebThumbArtwork() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                requests.add(request);
                if (request.getPath().startsWith("/UserItems/Resume")) {
                    return new MockResponse().setBody("{\"Items\":[{"
                            + "\"Id\":\"m1\",\"Name\":\"电影\",\"Type\":\"Movie\","
                            + "\"ImageTags\":{\"Primary\":\"ptag\",\"Thumb\":\"ttag\"},"
                            + "\"BackdropImageTags\":[\"btag\"],\"UserData\":{}}]}");
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        List<MediaItem> items = new JellyfinApi().listContinue(authenticatedConfig());
        assertEquals(1, items.size());
        MediaItem movie = items.get(0);
        assertEquals("/Items/m1/Images/Primary", movie.posterPath);
        assertEquals("/Items/m1/Images/Thumb", movie.thumbPath);
        assertEquals("/Items/m1/Images/Backdrop", movie.backdropPath);
    }

    @Test
    public void episodeResumeMapsSeasonNumberFromParentIndexNumber() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                requests.add(request);
                if (request.getPath().startsWith("/UserItems/Resume")) {
                    return new MockResponse().setBody("{\"Items\":[{"
                            + "\"Id\":\"e19\",\"Name\":\"白鲸攻略战\",\"Type\":\"Episode\","
                            + "\"ParentIndexNumber\":1,\"IndexNumber\":19,"
                            + "\"SeriesName\":\"Re:Zero\",\"UserData\":{}}]}");
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        List<MediaItem> items = new JellyfinApi().listContinue(authenticatedConfig());
        assertEquals(1, items.size());
        MediaItem episode = items.get(0);
        assertEquals(1, episode.seasonCount);
        assertEquals(19, episode.episodeCount);
    }

    @Test
    public void seasonListMapsSeasonNumberOfEachSeason() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                requests.add(request);
                if (request.getPath().startsWith("/Shows/show-1/Seasons")) {
                    return new MockResponse().setBody("{\"Items\":[{"
                            + "\"Id\":\"s2\",\"Name\":\"第 2 季\",\"Type\":\"Season\","
                            + "\"IndexNumber\":2,\"ChildCount\":12}]}");
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        List<MediaItem> seasons = new JellyfinApi().listSeasons(authenticatedConfig(), "show-1");
        assertEquals(1, seasons.size());
        assertEquals(2, seasons.get(0).seasonCount);
    }

    private static void assertLegacyTransport(RecordedRequest request) {
        assertEquals("close", request.getHeader("Connection"));
        assertEquals("identity", request.getHeader("Accept-Encoding"));
    }

    private ServerConfig config() {
        ServerConfig cfg = new ServerConfig();
        cfg.apiMode = "JELLYFIN";
        cfg.baseUrl = server.url("/").toString();
        cfg.username = "test-user";
        cfg.password = "test-password";
        cfg.deviceId = "test-device";
        cfg.connectTimeoutMs = 3000;
        cfg.readTimeoutMs = 3000;
        return cfg;
    }

    private ServerConfig authenticatedConfig() {
        ServerConfig cfg = config();
        cfg.token = "test-token";
        cfg.userId = "user-1";
        return cfg;
    }

    private int countPath(String prefix) {
        int n = 0;
        for (RecordedRequest request : requests) {
            if (request.getPath().startsWith(prefix)) n++;
        }
        return n;
    }
}
