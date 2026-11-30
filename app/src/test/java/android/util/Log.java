package android.util;

import java.util.ArrayList;
import java.util.List;

/** JVM-only capture for verifying the real L logging boundary. */
public final class Log {
    public static final List<String> entries = new ArrayList<String>();

    private Log() {
    }

    public static int d(String tag, String message) {
        return add(tag, message);
    }

    public static int i(String tag, String message) {
        return add(tag, message);
    }

    public static int w(String tag, String message) {
        return add(tag, message);
    }

    public static int e(String tag, String message) {
        return add(tag, message);
    }

    private static int add(String tag, String message) {
        entries.add(tag + ": " + message);
        return 0;
    }
}
