package com.juying.medianest.core.policy;

/** 字幕 UI 能力与调整值策略。 */
public final class SubtitlePolicy {
    public static final int OFFSET = 0;
    public static final int SIZE = 1;
    public static final int POSITION = 2;
    private static final float[] SIZES = {0.9f, 1f, 1.25f, 1.5f, 2f};

    private SubtitlePolicy() {
    }

    public static boolean supportsPositionAdjustment(String format) {
        return format != null && "vtt".equalsIgnoreCase(format.trim());
    }

    /** 当前行的值按档位调整；只修改该行对应的状态，并保持原有上下限。 */
    public static Values step(int kind, int direction, Values current) {
        if (kind == OFFSET) {
            long value = Math.max(-30000L, Math.min(30000L, current.offsetMs + direction * 100L));
            return new Values(value, current.scale, current.yOffset);
        }
        if (kind == SIZE) {
            int index = 1;
            float best = Float.MAX_VALUE;
            for (int i = 0; i < SIZES.length; i++) {
                float distance = Math.abs(SIZES[i] - current.scale);
                if (distance < best) {
                    best = distance;
                    index = i;
                }
            }
            int next = Math.max(0, Math.min(SIZES.length - 1, index + direction));
            return new Values(current.offsetMs, SIZES[next], current.yOffset);
        }
        int position = Math.max(-400, Math.min(400, current.yOffset + direction * 24));
        return new Values(current.offsetMs, current.scale, position);
    }

    public static final class Values {
        public final long offsetMs;
        public final float scale;
        public final int yOffset;

        public Values(long offsetMs, float scale, int yOffset) {
            this.offsetMs = offsetMs;
            this.scale = scale;
            this.yOffset = yOffset;
        }
    }
}
