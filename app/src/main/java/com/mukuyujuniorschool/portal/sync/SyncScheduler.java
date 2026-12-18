package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import java.util.concurrent.TimeUnit;

/**
 * WorkManager scheduling for native sync (design section 7): triggers
 * on edit/foreground/manual via one-time work, plus a 30-minute
 * periodic backstop. One-time work uses APPEND_OR_REPLACE so edits made
 * while a sync is running schedule a follow-up instead of being dropped
 * (the legacy KEEP dirty-edit issue). Mark upload is not blocked by a
 * battery constraint; correctness never depends on background execution
 * because foreground triggers use the same path. Flag-gated: scheduling
 * while disabled cancels nothing and enqueues nothing.
 */
public final class SyncScheduler {
    static final String UNIQUE_ONE_TIME = "mukuyu-native-sync-once";
    static final String UNIQUE_PERIODIC = "mukuyu-native-sync-periodic";

    private SyncScheduler() { }

    public static void scheduleSyncSoon(Context context) {
        if (!NativeSyncFlags.fromContext(context).engineEnabled()) return;
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(NativeSyncWorker.class)
                .setConstraints(connectedConstraints())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(UNIQUE_ONE_TIME)
                .build();
        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniqueWork(UNIQUE_ONE_TIME, ExistingWorkPolicy.APPEND_OR_REPLACE, request);
    }

    public static void schedulePeriodic(Context context) {
        if (!NativeSyncFlags.fromContext(context).engineEnabled()) return;
        PeriodicWorkRequest request =
                new PeriodicWorkRequest.Builder(NativeSyncWorker.class, 30, TimeUnit.MINUTES)
                        .setConstraints(connectedConstraints())
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                        .addTag(UNIQUE_PERIODIC)
                        .build();
        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniquePeriodicWork(UNIQUE_PERIODIC,
                        ExistingPeriodicWorkPolicy.KEEP, request);
    }

    public static void cancelAll(Context context) {
        WorkManager workManager = WorkManager.getInstance(context.getApplicationContext());
        workManager.cancelUniqueWork(UNIQUE_ONE_TIME);
        workManager.cancelUniqueWork(UNIQUE_PERIODIC);
    }

    private static Constraints connectedConstraints() {
        return new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
    }
}
