package com.juying.medianest.core.policy;

/** seek 后字幕时间轴重置策略。 */
public final class SubtitleTimelinePolicy {
    private SubtitleTimelinePolicy() {
    }

    public static boolean keepDocumentOnReset(boolean subtitlesEnabled, boolean hlsWindowActive) {
        // 整篇外挂文本字幕可任意定位，seek 后保留文档即可重绘；
        // HLS 窗口字幕只含片段 cue，必须清掉随新窗口重载。
        return subtitlesEnabled && !hlsWindowActive;
    }
}
