package com.juying.medianest.player;

/** Startup deadlines for providers that do not use LiveProxy's liveness monitoring. */
public final class PlaybackStartupPolicy {
    private static final long JELLYFIN_DIRECT_LIVE_TIMEOUT_MS = 30000L;
    private static final long JELLYFIN_PROXY_LIVE_TIMEOUT_MS = 60000L;

    private PlaybackStartupPolicy() {
    }

    /** Returns zero for fnOS live, which must retain LiveProxy's existing policy. */
    public static long liveTimeoutMs(boolean jellyfin, boolean usesAuthProxy) {
        if (!jellyfin) {
            return 0L;
        }
        return usesAuthProxy ? JELLYFIN_PROXY_LIVE_TIMEOUT_MS : JELLYFIN_DIRECT_LIVE_TIMEOUT_MS;
    }
}
