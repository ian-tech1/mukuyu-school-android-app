package com.mukuyujuniorschool.portal;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Receives PackageInstaller session results for self-update. */
public final class InstallResultReceiver extends BroadcastReceiver {
    public static final String ACTION =
            "com.mukuyujuniorschool.portal.INSTALL_RESULT";
    public static final String EXTRA_TAG = "update_tag";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        int status = intent.getIntExtra(
                PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Android still requires one confirmation when this app is
            // not yet the installer of record; show its dialog once.
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { context.startActivity(confirm); }
                catch (Exception ignored) { }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            android.util.Log.i("MukuyuUpdate", "Self-update installed");
        } else {
            android.util.Log.w("MukuyuUpdate",
                    "Self-update failed status=" + status);
            // Declined/aborted/failed at the installer: throttle
            // this tag for a day so automatic update does not
            // re-download and re-prompt on every launch. (Download
            // failures never reach here; they cool down briefly.)
            String tag = intent.getStringExtra(EXTRA_TAG);
            if (tag != null && !tag.isEmpty()) {
                context.getSharedPreferences("android_updater",
                                Context.MODE_PRIVATE).edit()
                        .putString("auto_attempted_tag", tag)
                        .putLong("auto_attempted_at",
                                System.currentTimeMillis())
                        .apply();
            }
        }
    }
}
