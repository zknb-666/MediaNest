package com.juying.medianest.core.model;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StreamCandidateTest {
    @Test
    public void copyKeepsRuntimeHeadersWithoutSharingMap() {
        StreamCandidate source = new StreamCandidate();
        source.id = "jellyfin:source:original";
        source.directPlayback = true;
        source.requestHeaders.put("X-Playback-Token", "runtime-secret");
        StreamCandidate copy = source.copy();
        copy.requestHeaders.put("X-Other", "value");
        assertEquals(1, source.requestHeaders.size());
        assertTrue(copy.directPlayback);
    }

    @Test
    public void jsonNeverPersistsRuntimeHeadersOrDirectFlags() {
        StreamCandidate candidate = new StreamCandidate();
        candidate.requestHeaders.put("Authorization", "runtime-secret");
        candidate.directPlayback = true;
        candidate.officialPlaybackUrl = true;
        String json = com.juying.medianest.core.util.Json.stringify(candidate.toJson());
        assertFalse(json.contains("runtime-secret"));
        assertFalse(json.contains("requestHeaders"));
        assertFalse(json.contains("directPlayback"));
        assertFalse(json.contains("officialPlaybackUrl"));
    }
}
