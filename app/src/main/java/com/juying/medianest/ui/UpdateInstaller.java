package com.juying.medianest.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import com.juying.medianest.data.update.ApkFileProvider;

import java.io.File;
import java.lang.reflect.Method;

/** APK 安装兼容层：处理 Android 8.0 未知来源授权与 7.0 的 file:// 限制。 */
public final class UpdateInstaller {

    private UpdateInstaller() {
    }

    /**
     * Android 8.0+ 需要用户为应用单独开启「安装未知应用」。
     * 该方法本身是 API 26 引入的，低版本通过反射规避类校验。
     */
    public static boolean needsInstallPermission(Context context) {
        if (Build.VERSION.SDK_INT < 26) {
            return false;
        }
        try {
            Object pm = context.getPackageManager();
            Method method = pm.getClass().getMethod("canRequestPackageInstalls");
            Object value = method.invoke(pm);
            return value instanceof Boolean && !((Boolean) value).booleanValue();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void openInstallPermissionSettings(Activity activity) {
        Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
        intent.setData(Uri.parse("package:" + activity.getPackageName()));
        try {
            activity.startActivity(intent);
        } catch (Throwable ignored) {
            activity.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
        }
    }

    public static void install(Activity activity, File apk) {
        Uri uri = Build.VERSION.SDK_INT >= 24
                ? ApkFileProvider.uriFor(activity, apk)
                : Uri.fromFile(apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
    }
}