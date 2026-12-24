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
            // Retryable (transient I/O) failures retry with backoff,
            // capped; permanent key/corruption failures fail closed
            // and do not timer-retry a state only re-enrolment/admin
            // help can resolve. Everything is preserved either way.
            return failure.retryable && mayRetry() ? Result.retry()
                    : Result.success();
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
            // Account isolation: the newest unrevoked enrolment is
            // not enough on its own. While a second account's setup
            // is mid-flight (enrolment stored, PIN/state still the
            // previous account), background sync must not push/pull
            // under the new account behind the old account's PIN.
            String stateAccount = new com.mukuyujuniorschool.portal
                    .provisioning.ProvisioningState(context).accountId;
            String pinAccount = new com.mukuyujuniorschool.portal
                    .offlineauth.OfflineAuthManager(
                    new com.mukuyujuniorschool.portal.offlineauth
                            .SharedPreferencesOfflineAuthStorage(context),
                    new com.mukuyujuniorschool.portal.offlineauth
                            .KeystoreOuterWrap(),
                    new com.mukuyujuniorschool.portal.offlineauth
                            .AndroidAuthClock())
                    .enrolledAccountIdOrNull();
            if (!accountMatchesOwner(accountId, stateAccount, pinAccount)) {
                return Result.success();
            }
            NativeSyncClient client = new NativeSyncClient(
                    new HttpSyncTransport(flags.baseUrl(), BuildConfig.VERSION_CODE));
            SyncEngine engine = new SyncEngine(db, accountId, provider.schoolId(),
                    flags, client, new SyncManifestStore(context));
            engine.setTokenRotator((newToken, expiresAt, deviceId) -> {
                // Persist the rotated token wrapped, only into this
                // account's still-unrevoked enrolment row.
                DeviceEnrolmentEntity row =
                        db.syncDao().deviceEnrolment(accountId);
                if (row == null || row.revokedAt != null) {
                    throw new IllegalStateException(
                            "Enrolment no longer active.");
                }
                row.tokenCipher = new DeviceTokenWrap().wrapToken(newToken);
                if (expiresAt != null) row.tokenExpiresAt = expiresAt;
                if (deviceId != null && !deviceId.isEmpty()) {
                    row.deviceId = deviceId;
                }
                db.syncDao().upsertDeviceEnrolment(row);
            });
            // Queued offline document uploads post before sync so
            // their metadata returns in this run's pull.
            boolean uploadFailed = false;
            try {
                uploadFailed = new com.mukuyujuniorschool.portal.documents
                        .DocumentStore(context, db, accountId)
                        .processUploads(client, token).failed > 0;
            } catch (Exception ignored) {
                // Upload rows keep their own backoff state; sync
                // proceeds, but the run must still retry (below)
                // instead of reporting success over queued uploads.
                uploadFailed = true;
            }
            SyncEngine.SyncOutcome outcome;
            try {
                outcome = engine.syncNow(token);
            } catch (RuntimeException failure) {
                // Unexpected local failure (database I/O, migration):
                // WorkManager retries with the exponential backoff the
                // scheduler set (30s doubling, platform-capped), and
                // every queued operation is preserved meanwhile.
                return mayRetry() ? Result.retry() : Result.success();
            }
            if (outcome.authRequired) provider.onTokenInvalid();
            if (outcome.ran && !outcome.authRequired
                    && outcome.serverContactConfirmed) {
                // Authenticated sync renews the PIN authorisation
                // window so regular syncing never lapses offline
                // access. Account-scoped + integrity-checked inside.
                try {
                    String role = null;
                    com.mukuyujuniorschool.portal.structured
                            .AccountProfileEntity profile =
                            db.accountDao().accountProfile(accountId);
                    if (profile != null) role = profile.role;
                    new com.mukuyujuniorschool.portal.offlineauth
                            .OfflineAuthManager(
                            new com.mukuyujuniorschool.portal.offlineauth
                                    .SharedPreferencesOfflineAuthStorage(
                                            context),
                            new com.mukuyujuniorschool.portal.offlineauth
                                    .KeystoreOuterWrap(),
                            new com.mukuyujuniorschool.portal.offlineauth
                                    .AndroidAuthClock())
                            .recordServerContact(accountId,
                                    System.currentTimeMillis(),
                                    // Null keeps the enrolled role:
                                    // a missing profile must not
                                    // downgrade a staff window.
                                    role == null ? null
                                            : com.mukuyujuniorschool.portal
                                                    .offlineauth.RoleCategory
                                                    .fromRoleName(role));
                } catch (RuntimeException ignored) {
                    // Renewal failure never fails the sync itself;
                    // readiness will name the lapsed window honestly.
                }
            }
            if (outcome.transientFailure
                    || (uploadFailed && !outcome.authRequired)) {
                return mayRetry() ? Result.retry() : Result.success();
            }
            // Belt and braces: a transient push outcome must retry
            // even if a future engine path forgets to flag it.
            if (outcome.push != null
                    && (outcome.push.transientFailures > 0
                            || outcome.push.serverDeferred > 0
                            || outcome.push.moreDueWork)) {
                return mayRetry() ? Result.retry() : Result.success();
            }
            return Result.success();
        } catch (RuntimeException failure) {
            // Enrolment/database read failure: retry with backoff
            // (capped) rather than failing the work request outright.
            return mayRetry() ? Result.retry() : Result.success();
        } finally {
            opened.close();
        }
    }

    /**
     * True when the enrolment the worker picked belongs to the
     * account that owns provisioning state / the offline PIN.
     * Unknown owners (legacy rows, neither recorded) do not block;
     * a recorded different owner always does.
     */
    static boolean accountMatchesOwner(String enrolmentAccountId,
                                       String stateAccountId,
                                       String pinAccountId) {
        if (enrolmentAccountId == null) return false;
        if (stateAccountId != null
                && !stateAccountId.equals(enrolmentAccountId)) {
            return false;
        }
        return pinAccountId == null
                || pinAccountId.equals(enrolmentAccountId);
    }

    /** Retry cap: never timer-retry forever. */
    static final int MAX_RETRY_ATTEMPTS = 5;

    private boolean mayRetry() {
        return getRunAttemptCount() < MAX_RETRY_ATTEMPTS;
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
                                // Single active account: newest
                                // unrevoked enrolment wins. Bare
                                // LIMIT 1 picked an arbitrary (stale)
                                // account after an account switch and
                                // synced its outbox under the wrong
                                // session. Legacy multi-enrolment
                                // rows self-heal at next enrolment,
                                // which revokes the others.
                                "SELECT account_id FROM device_enrolment"
                                        + " WHERE revoked_at IS NULL"
                                        + " ORDER BY enrolled_at DESC,"
                                        + " account_id LIMIT 1",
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
