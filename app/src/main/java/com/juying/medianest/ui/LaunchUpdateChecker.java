package com.juying.medianest.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;

import com.juying.medianest.app.BuildConfig;
import com.juying.medianest.app.R;
import com.juying.medianest.core.util.L;
import com.juying.medianest.data.update.UpdateChecker;

import java.lang.ref.WeakReference;

public final class LaunchUpdateChecker {
    private static boolean checked;
    private static volatile boolean checking;
    private static AlertDialog dialog;
    private static WeakReference<Activity> current;

    private LaunchUpdateChecker() {
    }

    public static void onActivityResumed(Activity activity) {
        if (activity == null) {
            return;
        }
        if (isEligible(activity)) {
            current = new WeakReference<Activity>(activity);
        }
        if (checked || checking || !isEligible(activity)) {
            return;
        }
        if (dialog != null && dialog.isShowing()) {
            checked = true;
            return;
        }
        checked = true;
        checking = true;
        final Activity host = activity;
        new Thread(new Runnable() {
            public void run() {
                try {
                    final UpdateChecker.Release release =
                            UpdateChecker.latest(BuildConfig.GITHUB_REPO);
                    if (!release.isNewerThan(BuildConfig.VERSION_NAME)) {
                        return;
                    }
                    Activity target = current == null ? null : current.get();
                    if (target == null || target.isFinishing() || !isEligible(target)) {
                        target = host;
                    }
                    final Activity ui = target;
                    ui.runOnUiThread(new Runnable() {
                        public void run() {
                            try {
                                if (ui.isFinishing()) {
                                    checked = false;
                                    return;
                                }
                                show(ui, release);
                            } catch (Throwable t) {
                                L.w("UpdatePrompter", "显示更新提示失败：" + t);
                            }
                        }
                    });
                } catch (Throwable t) {
                    L.w("UpdatePrompter", "启动检查更新失败：" + t);
                } finally {
                    checking = false;
                }
            }
        }).start();
    }

    public static void reset() {
        checked = false;
    }

    private static boolean isEligible(Activity activity) {
        return !(activity instanceof BootstrapActivity)
                && !(activity instanceof OfficialScanDeviceActivity)
                && !(activity instanceof OfficialLoginActivity)
                && !(activity instanceof OfficialAddServerActivity)
                && !(activity instanceof OfficialSettingsActivity);
    }

    private static void show(final Activity activity, final UpdateChecker.Release release) {
        if (dialog != null && dialog.isShowing()) {
            return;
        }
        String notes = release.notes == null ? "" : release.notes.trim();
        if (notes.length() > 1200) {
            notes = notes.substring(0, 1200) + "…";
        }
        if (notes.length() == 0) {
            notes = activity.getString(R.string.update_default_notes);
        }
        dialog = new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.update_found_title, release.version))
                .setMessage(notes)
                .setPositiveButton(R.string.update_now, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        Intent i = new Intent(activity, OfficialSettingsActivity.class);
                        i.putExtra(OfficialSettingsActivity.EXTRA_PENDING_UPDATE, release);
                        i.putExtra(OfficialSettingsActivity.EXTRA_AUTO_UPDATE, true);
                        activity.startActivity(i);
                    }
                })
                .setNegativeButton(R.string.update_later, null)
                .create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface d) {
                dialog = null;
            }
        });
        dialog.show();
    }
}