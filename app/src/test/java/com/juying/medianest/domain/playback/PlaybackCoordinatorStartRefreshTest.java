package com.juying.medianest.domain.playback;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.port.MediaApi;

import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 起播快照刷新契约：首页/详情页传给播放器的是打开页面时的 item 副本，
 * 服务端进度可能早已前进；起播前不刷新就会从旧位置（常见为 0）重新播放。
 */
public class PlaybackCoordinatorStartRefreshTest {

    @Test
    public void staleSnapshotIsRefreshedBeforeFirstPlan() {
        FakeApi fake = new FakeApi();
        fake.resumeSeconds = 1264;
        MediaItem item = item(0);
        PlaybackCoordinator.refreshStartSnapshot(fake.api(), new ServerConfig(), item, 0L, false);
        assertTrue(fake.loadDetailCalled);
        assertEquals(1264, item.resumeSeconds);
    }

    @Test
    public void explicitResumePositionSkipsRefresh() {
        FakeApi fake = new FakeApi();
        fake.resumeSeconds = 1264;
        MediaItem item = item(0);
        PlaybackCoordinator.refreshStartSnapshot(fake.api(), new ServerConfig(), item, 60000L, false);
        assertFalse(fake.loadDetailCalled);
        assertEquals(0, item.resumeSeconds);
    }

    @Test
    public void livePlaybackSkipsRefresh() {
        FakeApi fake = new FakeApi();
        fake.resumeSeconds = 1264;
        MediaItem item = item(0);
        PlaybackCoordinator.refreshStartSnapshot(fake.api(), new ServerConfig(), item, 0L, true);
        assertFalse(fake.loadDetailCalled);
        assertEquals(0, item.resumeSeconds);
    }

    @Test
    public void detailFailureKeepsSnapshot() {
        FakeApi fake = new FakeApi();
        fake.error = new FnException(FailureReason.SERVER_ERROR, "boom");
        MediaItem item = item(87);
        PlaybackCoordinator.refreshStartSnapshot(fake.api(), new ServerConfig(), item, 0L, false);
        assertTrue(fake.loadDetailCalled);
        assertEquals(87, item.resumeSeconds);
    }

    private static MediaItem item(int resumeSeconds) {
        MediaItem item = new MediaItem();
        item.guid = "item-1";
        item.resumeSeconds = resumeSeconds;
        return item;
    }

    private static final class FakeApi implements InvocationHandler {
        boolean loadDetailCalled;
        FnException error;
        int resumeSeconds;

        MediaApi api() {
            return (MediaApi) Proxy.newProxyInstance(MediaApi.class.getClassLoader(),
                    new Class<?>[]{MediaApi.class}, this);
        }

        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if ("loadDetail".equals(method.getName())) {
                loadDetailCalled = true;
                if (error != null) {
                    throw error;
                }
                ((MediaItem) args[1]).resumeSeconds = resumeSeconds;
                return null;
            }
            Class<?> type = method.getReturnType();
            if (type == boolean.class) return Boolean.FALSE;
            if (type == int.class) return Integer.valueOf(0);
            if (type == long.class) return Long.valueOf(0L);
            return null;
        }
    }
}
