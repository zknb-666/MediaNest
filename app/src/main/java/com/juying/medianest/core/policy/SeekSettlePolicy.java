package com.juying.medianest.core.policy;

/**
 * seek 落地判定策略：系统 MediaPlayer 的 HLS seek 会对齐到分片起点，
 * 落点最多偏离目标一个分片（Jellyfin 分片约 6 秒），不能用小容差硬等。
 */
public final class SeekSettlePolicy {
    static final long SNAP_TOLERANCE_MS = 7000L;

    private SeekSettlePolicy() {
    }

    public static boolean pendingSeekLanded(boolean seekPending, long reportedPos, long pendingTarget) {
        if (!seekPending) {
            return true;
        }
        return reportedPos >= 0L && pendingTarget >= 0L
                && Math.abs(reportedPos - pendingTarget) <= SNAP_TOLERANCE_MS;
    }
}
