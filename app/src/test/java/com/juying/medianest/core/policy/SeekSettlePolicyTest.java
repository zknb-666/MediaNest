package com.juying.medianest.core.policy;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** seek 落地判定：HLS 内核会把目标对齐到分片起点，容差需覆盖一个分片。 */
public final class SeekSettlePolicyTest {
    @Test
    public void snappedSegmentStartCountsAsLanded() {
        assertTrue(SeekSettlePolicy.pendingSeekLanded(true, 42042L, 44081L));
    }

    @Test
    public void farAwayPositionDoesNotClearPending() {
        assertFalse(SeekSettlePolicy.pendingSeekLanded(true, 30000L, 44081L));
    }

    @Test
    public void noPendingSeekAlwaysLanded() {
        assertTrue(SeekSettlePolicy.pendingSeekLanded(false, -1L, -1L));
    }

    @Test
    public void unknownPositionDoesNotClearPending() {
        assertFalse(SeekSettlePolicy.pendingSeekLanded(true, -1L, 44081L));
        assertFalse(SeekSettlePolicy.pendingSeekLanded(true, 42042L, -1L));
    }
}
