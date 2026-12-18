package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.mukuyujuniorschool.portal.BuildConfig;
import com.mukuyujuniorschool.portal.structured.DeviceEnrolmentEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.NativeDatabaseFactory;

/**
 * WorkManager entry point for the native sync engine. Flag-gated: with
 * the engine flag off (the default) this returns success immediately
 * and touches nothing, so scheduling it can never change existing
 * behaviour. Transient failures ask WorkManager to retry with its
 * exponential backoff; auth/protocol/rebootstrap states do not
 * timer-retry and surface through SyncStatus instead.
 */
public final class NativeSyncWorker extends Worker {
    public NativeSyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        NativeSyncFlags flags = NativeSyncFlags.fromContext(context);
        if (!flags.engineEnabled()) return Result.success();

        MukuyuNativeDatabase db = NativeDatabaseFactory.create(context, null);
        try {
            DeviceTokenProvider provider = new EnrolmentTokenProvider(db);
            String accountId = provider.accountIdOrNull();
            String token = provider.deviceTokenOrNull();
            if (accountId == null || token == null) {
                // Not enrolled or token locked: preserve everything,
                // do not retry on a timer.
                return Result.success();
            }
            NativeSyncClient client = new NativeSyncClient(
                    new HttpSyncTransport(flags.baseUrl(), BuildConfig.VERSION_CODE));
            SyncEngine engine = new SyncEngine(db, accountId, provider.schoolId(),
                    flags, client, new SyncManifestStore(context));
            SyncEngine.SyncOutcome outcome = engine.syncNow(token);
            if (outcome.authRequired) provider.onTokenInvalid();
            if (outcome.transientFailure) return Result.retry();
            return Result.success();
        } finally {
            db.close();
        }
    }

    /**
     * Reads enrolment state from the structured DB. Token unwrapping is
     * deliberately not implemented here: token_cipher is wrapped with
     * A4/A7 key material, and inventing a plaintext fallback would be a
     * security regression. Provisioning (A7) supplies the real unwrap;
     * until then this returns null and the worker no-ops.
     */
    static final class EnrolmentTokenProvider implements DeviceTokenProvider {
        private final MukuyuNativeDatabase db;
        private DeviceEnrolmentEntity enrolment;

        EnrolmentTokenProvider(MukuyuNativeDatabase db) {
            this.db = db;
        }

        private DeviceEnrolmentEntity enrolment() {
            if (enrolment == null) {
                android.database.Cursor cursor = db.getOpenHelper()
                        .getWritableDatabase().query(
                                "SELECT account_id FROM device_enrolment"
                                        + " WHERE revoked_at IS NULL LIMIT 1",
                                new Object[0]);
                try {
                    if (cursor.moveToFirst()) {
                        enrolment = db.syncDao().deviceEnrolment(cursor.getString(0));
                    }
                } finally {
                    cursor.close();
                }
            }
            return enrolment;
        }

        @Override public String accountIdOrNull() {
            DeviceEnrolmentEntity row = enrolment();
            return row == null ? null : row.accountId;
        }

        @Override public String schoolId() {
            DeviceEnrolmentEntity row = enrolment();
            return row == null || row.schoolId == null ? "" : row.schoolId;
        }

        @Override public String deviceTokenOrNull() {
            // See class doc: no plaintext fallback. A7 wires unwrapping.
            return null;
        }

        @Override public void onTokenInvalid() {
            // Session clearing is owned by provisioning (A7); the outbox
            // and structured data are never touched here.
        }
    }
}
