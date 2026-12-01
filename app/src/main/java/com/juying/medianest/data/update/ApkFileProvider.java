package com.juying.medianest.data.update;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 只读 APK 共享 Provider。
 *
 * Android 7.0 起禁止通过 file:// URI 触发 APK 安装，必须使用 content://。
 * 项目不依赖 androidx，因此不引入 FileProvider，这里只暴露更新目录下的 APK，
 * 路径限定为单个文件名，杜绝目录穿越。
 */
public final class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY_SUFFIX = ".apk";

    public static Uri uriFor(Context context, File apk) {
        return new Uri.Builder()
                .scheme("content")
                .authority(context.getPackageName() + AUTHORITY_SUFFIX)
                .appendPath(apk.getName())
                .build();
    }

    public boolean onCreate() {
        return true;
    }

    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolve(uri);
        if (file == null || !file.isFile()) {
            throw new FileNotFoundException("APK 不存在：" + uri);
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file = resolve(uri);
        String[] columns = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) {
                row[i] = file == null ? "" : file.getName();
            } else if (OpenableColumns.SIZE.equals(columns[i])) {
                row[i] = Long.valueOf(file == null ? 0 : file.length());
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read-only provider");
    }

    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    private File resolve(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name == null || name.length() == 0
                || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0
                || name.indexOf("..") >= 0) {
            return null;
        }
        Context context = getContext();
        if (context == null) {
            return null;
        }
        return new File(UpdateFiles.dir(context), name);
    }
}