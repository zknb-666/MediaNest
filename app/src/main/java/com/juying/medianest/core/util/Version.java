package com.juying.medianest.core.util;

/**
 * 语义化版本比较。
 *
 * GitHub Release 的 tag 形如 {@code v1.2.3}，也可能带预发布后缀
 * （{@code v1.2.3-beta}）。这里只比较点分数字段，忽略前缀与后缀：
 * 应用内更新只需要判断「发布版本是否比当前安装版本新」。
 */
public final class Version {

    private Version() {
    }

    /** 去掉 v/V 前缀与非数字后缀，返回 {@code 1.2.3} 形式；无法识别时返回空串。 */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int end = s.length();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c < '0' || c > '9') && c != '.') {
                end = i;
                break;
            }
        }
        s = s.substring(0, end);
        while (s.endsWith(".")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    /**
     * 逐段比较两个版本号。缺失的段按 0 处理，因此 1.2 == 1.2.0。
     * 返回负数表示 left 更旧，0 表示相同，正数表示 left 更新。
     */
    public static int compare(String left, String right) {
        int[] a = parts(left);
        int[] b = parts(right);
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) {
                return x < y ? -1 : 1;
            }
        }
        return 0;
    }

    public static boolean isNewer(String candidate, String current) {
        return compare(candidate, current) > 0;
    }

    private static int[] parts(String raw) {
        String s = normalize(raw);
        if (s.length() == 0) {
            return new int[0];
        }
        String[] segments = s.split("\\.");
        int[] out = new int[segments.length];
        for (int i = 0; i < segments.length; i++) {
            try {
                out[i] = Integer.parseInt(segments[i]);
            } catch (NumberFormatException ignored) {
                out[i] = 0;
            }
        }
        return out;
    }
}