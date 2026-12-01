package com.juying.medianest.domain.playback;

import com.juying.medianest.core.model.Capability;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.QualityLevel;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.core.model.StreamCandidate;
import com.juying.medianest.core.model.StreamSource;
import com.juying.medianest.domain.port.MediaApi;

import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlaybackCoordinatorSoftwareAudioTest {

    @Test
    public void ac3OriginalFallsBackToTranscodeWithoutSoftwareAudio() throws FnException {
        PlaybackCoordinator.Result result = build(Collections.<String>emptySet());
        assertFalse(result.plan.directPlayable);
        assertEquals(StreamSource.NAS_TRANSCODE, result.plan.first().source);
    }

    @Test
    public void ac3OriginalIsDirectWhenSoftwareAudioIsAvailable() throws FnException {
        PlaybackCoordinator.Result result = build(Collections.singleton("ac3"));
        assertTrue(result.plan.directPlayable);
        assertEquals(StreamSource.ORIGINAL, result.plan.first().source);
    }

    private static PlaybackCoordinator.Result build(Set<String> extraAudioCodecs) throws FnException {
        Capability cap = Capability.baseline();
        cap.sdkInt = 21;
        cap.protocols.add("hls");
        cap.containers.add("ts");
        cap.maxWidth = 1920;
        cap.maxHeight = 1080;
        cap.maxAudioChannels = 2;
        cap.preferOriginal = true;

        MediaItem item = new MediaItem();
        item.guid = "item-soft-audio";
        item.title = "soft audio";
        item.container = "ts";
        item.videoCodec = "h264";
        item.audioCodec = "ac3";
        item.audioChannels = 2;
        item.width = 1920;
        item.height = 1080;
        item.bitrateKbps = 8000;

        StreamCandidate original = StreamCandidate.original("http://nas/media", item);
        original.protocol = "hls";

        FakeApi fake = new FakeApi(original);
        ServerConfig cfg = new ServerConfig();
        cfg.nasTranscodeCapable = true;
        return PlaybackCoordinator.build(fake.api(), cfg, item, cap,
                Collections.<QualityLevel>emptyList(), 0, null, 0L, 0, false,
                extraAudioCodecs);
    }

    private static final class FakeApi implements InvocationHandler {
        private final StreamCandidate original;

        FakeApi(StreamCandidate original) {
            this.original = original;
        }

        MediaApi api() {
            return (MediaApi) Proxy.newProxyInstance(MediaApi.class.getClassLoader(),
                    new Class<?>[]{MediaApi.class}, this);
        }

        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if ("getStreams".equals(name)) {
                List<StreamCandidate> streams = new ArrayList<StreamCandidate>();
                streams.add(original);
                return streams;
            }
            if ("preferOriginal".equals(name)) {
                return Boolean.TRUE;
            }
            if ("resolveTranscodeUrl".equals(name)) {
                return "http://nas/transcode";
            }
            Class<?> type = method.getReturnType();
            if (type == boolean.class) return Boolean.FALSE;
            if (type == int.class) return Integer.valueOf(0);
            if (type == long.class) return Long.valueOf(0L);
            if (type == List.class) return new ArrayList<Object>();
            return null;
        }
    }
}