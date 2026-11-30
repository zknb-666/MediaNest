package com.juying.medianest.core.policy;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** seek 后字幕时间轴重置策略：整篇文本字幕保文档，HLS 窗口字幕重建。 */
public final class SubtitleTimelinePolicyTest {
    @Test
    public void externalTextSubtitleDocumentSurvivesTimelineReset() {
        assertTrue(SubtitleTimelinePolicy.keepDocumentOnReset(true, false));
    }

    @Test
    public void hlsWindowSubtitleDocumentIsRebuiltAfterTimelineReset() {
        assertFalse(SubtitleTimelinePolicy.keepDocumentOnReset(true, true));
    }

    @Test
    public void disabledSubtitleLayerIsAlwaysCleared() {
        assertFalse(SubtitleTimelinePolicy.keepDocumentOnReset(false, false));
        assertFalse(SubtitleTimelinePolicy.keepDocumentOnReset(false, true));
    }
}
