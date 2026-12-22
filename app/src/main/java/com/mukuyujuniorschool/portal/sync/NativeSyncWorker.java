package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.mukuyujuniorschool.portal.BuildConfig;
import com.mukuyujuniorschool.portal.offlineauth.DeviceTokenWrap;
import com.mukuyujuniorschool.portal.structured.DeviceEnrolmentEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.DatabaseKeyManager;

/**
 * WorkManager entry point for the native sync engine. Flag-gated: with
 * the engine flag off (the default) this returns success immediately
 * and touches nothing, so scheduling it can never change existing
 * behaviour. Transient failures ask WorkManager to retry with its
 * exponential backoff; auth/protocol/rebootstrap states do not
 * timer-retry and surface through SyncStatus instead.
 *
 * <p>Encryption: the database is opened through
 * {@link DatabaseKeyManager}; the Keystore-wrapped DEK lets background
 * sync open it without the PIN (the PIN gates UI unlock, it is not the
 * sole database key factor). No key record (not enrolled) is an honest
 * no-op and creates nothing; a key that cannot open the database fails
 * closed, preserving every record and pending outbox row.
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

        if (!DatabaseKeyManager.hasKeyRecord(context)) {
            // Not enrolled: honest no-op, never create a database here.
            return Result.success();
        }
        DatabaseKeyManager.OpenedDatabase opened;
        try {
            opened = DatabaseKeyManager.openEncryptedDatabase(context);
        } catch (DatabaseKeyManager.KeyUnavailableException failure) {
            // Key missing/corrupt or database unreadable: fail closed,
            // preserve everything, do not timer-retry a state only
            // re-enrolment/admin help can resolve.
            return Result.success();
        }
        MukuyuNativeDatabase db = opened.db;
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
            // Queued offline document uploads post before sync so
            // their metadata returns in this run's pull.
            try {
                new com.mukuyujuniorschool.portal.documents.DocumentStore(
                        context, db, accountId).processUploads(client, token);
            } catch (Exception ignored) {
                // Upload rows keep their own backoff state; sync proceeds.
            }
            SyncEngine.SyncOutcome outcome;
            try {
                outcome = engine.syncNow(token);
            } catch (RuntimeException failure) {
                // Unexpected local failure (database I/O, migration):
                // WorkManager retries with the exponential backoff the
                // scheduler set (30s doubling, platform-capped), and
                // every queued operation is preserved meanwhile.
                return Result.retry();
            }
            if (outcome.authRequired) provider.onTokenInvalid();
            if (outcome.transientFailure) return Result.retry();
            // Belt and braces: a transient push outcome must retry
            // even if a future engine path forgets to flag it.
            if (outcome.push != null
                    && (outcome.push.transientFailures > 0
                            || outcome.push.serverDeferred > 0)) {
                return Result.retry();
            }
            return Result.success();
        } catch (RuntimeException failure) {
            // Enrolment/database read failure: retry with backoff
            // rather than failing the work request outright.
            return Result.retry();
        } finally {
            opened.close();
        }
    }

    /**
     * Reads enrolment state from the structured DB and unwraps the
     * device token with the Keystore wrap provisioning used at enrolment
     * (DeviceTokenWrap). Fail-closed: any unwrap failure returns null
     * and the worker no-ops, preserving all local work; there is no
     * plaintext fallback and the token is never logged.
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
            DeviceEnrolmentEntity row = enrolment();
            if (row == null || row.tokenCipher == null) return null;
            try {
                return new DeviceTokenWrap().unwrapToken(row.tokenCipher);
            } catch (Exception failure) {
                // Key missing/corrupt: fail closed, keep everything.
                return null;
            }
        }

        @Override public void onTokenInvalid() {
            // Never delete the enrolment row or outbox here: the user
            // re-enrols from Offline setup, which replaces the token.
            // Structured data and queued work are preserved.
        }
    }
}
