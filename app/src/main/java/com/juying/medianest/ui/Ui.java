package com.juying.medianest.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.TextView;
import android.widget.Toast;

import com.juying.medianest.app.R;
import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;

/** 电视上可读的错误呈现：大字号、明确原因、可执行的下一步按钮。 */
public final class Ui {

    public interface Action {
        void run();
    }

    private Ui() {
    }

    public static void toast(Context ctx, String text) {
        Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show();
    }

    public static TextView qualityBadge(Context ctx, String label) {
        return HoloWidgets.badge(ctx, label);
    }

    public static void info(Context ctx, String title, String message) {
        info(ctx, title, message, null);
    }

    /**
     * 带「知道了」回调的提示框，返回 dialog 引用。
     * 调用方必须在 onDestroy 里 dismiss —— 否则 Activity 被 finish 时
     * 对话框仍挂在 WindowManager 上，会抛 WindowLeaked（真机实测 API 17 复现）。
     */
    public static AlertDialog info(Context ctx, final String title, String message, final Action onOk) {
        AlertDialog dialog = HoloWidgets.dialog(ctx, android.R.string.untitled, message,
                R.string.dialog_known, onOk == null ? null : new Runnable() {
                    @Override
                    public void run() {
                        onOk.run();
                    }
                }, 0, null);
        dialog.setTitle(title);
        return dialog;
    }

    /** 统一异常入口：连接失败 / 格式不支持 / 播放失败都走这里。 */
    public static AlertDialog error(Context ctx, final FnException ex, final Action retry) {
        FailureReason reason = ex == null ? FailureReason.UNKNOWN : ex.reason;
        String message = ex == null ? FailureReason.UNKNOWN.friendly("") : ex.userMessage();
        AlertDialog dialog = HoloWidgets.dialog(ctx, android.R.string.untitled, message,
                R.string.dialog_retry, retry == null ? null : new Runnable() {
                    @Override
                    public void run() {
                        retry.run();
                    }
                }, R.string.dialog_settings, new Runnable() {
                    @Override
                    public void run() {
                        ctx.startActivity(new android.content.Intent(ctx, OfficialScanDeviceActivity.class));
                    }
                });
        dialog.setTitle(reason.title());
        return dialog;
    }

    public static AlertDialog fatal(Context ctx, final FailureReason reason, String detail,
                                    final Action retry) {
        AlertDialog dialog = HoloWidgets.dialog(ctx, android.R.string.untitled,
                reason.friendly(detail), R.string.dialog_retry,
                retry == null ? null : new Runnable() {
                    @Override
                    public void run() {
                        retry.run();
                    }
                }, R.string.dialog_back, null);
        dialog.setTitle(reason.title());
        return dialog;
    }

    public static void confirm(Context ctx, final String title, String message, final Action yes) {
        AlertDialog dialog = HoloWidgets.dialog(ctx, android.R.string.untitled, message,
                R.string.dialog_confirm, yes == null ? null : new Runnable() {
                    @Override
                    public void run() {
                        yes.run();
                    }
                }, R.string.dialog_cancel, null);
        dialog.setTitle(title);
    }
}
