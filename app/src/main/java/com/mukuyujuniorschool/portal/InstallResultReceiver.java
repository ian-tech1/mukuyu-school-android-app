package com.mukuyujuniorschool.portal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

/** Receives PackageInstaller session results for self-update. */
public final class InstallResultReceiver extends BroadcastReceiver {
    public static final String ACTION =
            "com.mukuyujuniorschool.portal.INSTALL_RESULT";
    public static final String EXTRA_TAG = "update_tag";
    static final String CHANNEL_ID = "app_updates";
    static final int NOTIFICATION_ID = 4108;

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        int status = intent.getIntExtra(
                PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        String tag = intent.getStringExtra(EXTRA_TAG);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Android still requires one confirmation when this app is
            // not yet the installer of record (first self-update, or
            // the new build adds permissions). Starting that activity
            // straight from a broadcast receiver is silently blocked
            // by background-activity-launch restrictions on modern
            // Android (the download finishes while the user has moved
            // on / screen off), which presented as "auto-update does
            // nothing and I cannot update the existing app". Always
            // also post a tap-to-confirm notification: its
            // PendingIntent is a user tap, so it is never BAL-blocked.
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                notifyConfirm(context, confirm, tag);
                try { context.startActivity(confirm); }
                catch (Exception ignored) {
                    // Notification above is the reliable path.
                }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            android.util.Log.i("MukuyuUpdate", "Self-update installed");
            cancelConfirm(context);
            context.getSharedPreferences("android_updater",
                            Context.MODE_PRIVATE).edit()
                    .remove("last_install_error")
                    .remove("auto_attempted_tag")
                    .remove("auto_attempted_at")
                    .apply();
        } else {
            String systemMessage = intent.getStringExtra(
                    PackageInstaller.EXTRA_STATUS_MESSAGE);
            String message = UpdaterUtils.installStatusMessage(
                    status, systemMessage);
            android.util.Log.w("MukuyuUpdate",
                    "Self-update failed status=" + status
                            + " message=" + message);
            cancelConfirm(context);
            // Surface the real reason on the Updates screen instead
            // of failing silently, and throttle this tag for a day
            // so automatic update does not re-download and re-prompt
            // on every launch. (Download failures never reach here;
            // they cool down briefly. A commit that merely reached
            // STATUS_PENDING_USER_ACTION is NOT throttled here or in
            // UpdateManager: if the confirmation was never seen, the
            // next launch must be able to offer it again.)
            android.content.SharedPreferences.Editor editor =
                    context.getSharedPreferences("android_updater",
                                    Context.MODE_PRIVATE).edit()
                            .putString("last_install_error", message);
            if (tag != null && !tag.isEmpty()) {
                editor.putString("auto_attempted_tag", tag)
                        .putLong("auto_attempted_at",
                                System.currentTimeMillis());
            }
            editor.apply();
        }
    }

    private void notifyConfirm(Context context, Intent confirm,
            String tag) {
        try {
            NotificationManager manager = (NotificationManager)
                    context.getSystemService(
                            Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                        new NotificationChannel(CHANNEL_ID,
                                "App updates",
                                NotificationManager.IMPORTANCE_HIGH));
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent tap = PendingIntent.getActivity(
                    context, NOTIFICATION_ID, confirm, flags);
            Notification.Builder builder =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            ? new Notification.Builder(context,
                                    CHANNEL_ID)
                            : new Notification.Builder(context);
            Notification notification = builder
                    .setSmallIcon(
                            android.R.drawable.stat_sys_download_done)
                    .setContentTitle("Tap to finish updating Mukuyu")
                    .setContentText("Update "
                            + (tag == null ? "" : tag)
                            + " is downloaded and verified. Tap to "
                            + "install it over the existing app; "
                            + "your data is kept.")
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .setPriority(Notification.PRIORITY_HIGH)
                    .build();
            manager.notify(NOTIFICATION_ID, notification);
        } catch (Exception ignored) {
            // Direct startActivity attempt still runs after this.
        }
    }

    private void cancelConfirm(Context context) {
        try {
            NotificationManager manager = (NotificationManager)
                    context.getSystemService(
                            Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(NOTIFICATION_ID);
        } catch (Exception ignored) { }
    }
}
