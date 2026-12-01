package com.juying.medianest.data.update;

import android.content.Context;

import java.io.File;

/** 更新 APK 的本地存放位置：优先外部私有目录，不可用时回退缓存目录。 */
public final class UpdateFiles {

    private static final String DIR = "updates";

    private UpdateFiles() {
    }

    public static File dir(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) {
            base = context.getCacheDir();
        }
        File dir = new File(base, DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static File apk(Context context, String version) {
        return new File(dir(context), "MediaNest-v" + safeName(version) + ".apk");
    }

    /** 只保留文件名安全字符，避免版本号里的异常字符拼出越界路径。 */
    private static String safeName(String version) {
        String s = version == null ? "" : version.trim();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z') || c == '.' || c == '-' || c == '_') {
                out.append(c);
            }
        }
        return out.length() == 0 ? "unknown" : out.toString();
    }
}