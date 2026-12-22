package com.mukuyujuniorschool.portal.provisioning;

import android.database.Cursor;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.DeviceEnrolmentEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager;
import com.mukuyujuniorschool.portal.structured.PermissionSnapshotEntity;
import com.mukuyujuniorschool.portal.structured.SyncStateEntity;
import com.mukuyujuniorschool.portal.sync.RowApplier;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncManifestStore;
import com.mukuyujuniorschool.portal.sync.SyncStatus;
import com.mukuyujuniorschool.portal.sync.SyncTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * OFFLINE MODE READY verification (design section 1.3): a verified
 * local state, never a success toast. READY is reported only when
 * account/device binding, permission snapshot, bootstrap manifest
 * agreement, database integrity, scope counts, reference data, outbox
 * readability, offline verifier enrolment, authorisation window,
 * durable cursor and last server-confirmed sync all pass. Every
 * failure is a distinct honest state; nothing is deleted on failure.
 * Works with no network (the "test offline readiness" re-check).
 */
public final class ReadinessVerifier {
    public enum ReadyState {
        NOT_ENROLLED, BOOTSTRAP_INCOMPLETE, READY, READY_WITH_PENDING,
        READY_WITH_CONFLICTS, AUTHORISATION_EXPIRED, ACCOUNT_CHANGED,
        DEVICE_REVOKED, DATABASE_ERROR, KEY_UNAVAILABLE, STORAGE_LOW,
        PROTOCOL_TOO_OLD, PARTIAL_SCOPE, CLOCK_UNTRUSTED
    }

    public static final class ReadyReport {
        public ReadyState state = ReadyState.NOT_ENROLLED;
        public final List<String> failedChecks = new ArrayList<String>();
        public String accountId;
        public String role;
        public String lastSuccessfulSyncAt;
        public String grantValidUntil;
        public int pending;
        public int failed;
        public int conflicts;
        public int blocked;
        public int expectedRows;
        public int localRows;
        /** "guardian contacts 0 of 123" per short record type. */
        public final List<String> scopeMismatches = new ArrayList<String>();

        public boolean isReady() {
            return state == ReadyState.READY
                    || state == ReadyState.READY_WITH_PENDING
                    || state == ReadyState.READY_WITH_CONFLICTS;
        }

        /** The exact banner text, shown only for verified ready states. */
        public String banner() {
            return isReady() ? "OFFLINE MODE READY" : "Offline mode not ready";
        }

        /**
         * Plain-language reason for the failed checks, for the setup
         * screen. Names the actual missing piece and the next step
         * instead of a raw internal code.
         */
        public String detail() {
            if (isReady()) return banner();
            StringBuilder out = new StringBuilder();
            for (String check : failedChecks) {
                if (out.length() > 0) out.append(' ');
                out.append(describeCheck(check));
            }
            if (!scopeMismatches.isEmpty()) {
                if (out.length() > 0) out.append(' ');
                out.append("Missing: ");
                for (int i = 0; i < scopeMismatches.size(); i++) {
                    if (i > 0) out.append(", ");
                    out.append(scopeMismatches.get(i));
                }
                out.append(". Tap Check again while online to repair"
                        + " the download; records and offline work on"
                        + " this phone are kept.");
            }
            if (expectedRows > 0 && localRows < expectedRows) {
                if (out.length() > 0) out.append(' ');
                out.append("Downloaded ").append(localRows).append(" of ")
                        .append(expectedRows).append(" records so far.");
            }
            return out.length() == 0
                    ? "Offline setup is not complete yet (" + state.name() + ")."
                    : out.toString();
        }

        private static String describeCheck(String check) {
            if ("bootstrap_not_complete".equals(check)) {
                return "The first download has not finished yet. Stay"
                        + " online and tap Check again to resume it; it"
                        + " continues where it stopped.";
            }
            if ("manifest_missing".equals(check)) {
                return "The download record is missing on this phone."
                        + " Tap Check again while online to rebuild it.";
            }
            if ("manifest_incomplete".equals(check)) {
                return "The download finished but was not confirmed."
                        + " Tap Check again while online to confirm it.";
            }
            if ("cursor_not_durable".equals(check)) {
                return "The sync position was not saved. Tap Check again"
                        + " while online.";
            }
            if ("last_sync_missing".equals(check)) {
                return "No completed sync has been recorded yet. Tap"
                        + " Check again while online to finish syncing.";
            }
            if ("partial_scope".equals(check)) {
                return "Some record types are missing or do not match the"
                        + " school system yet.";
            }
            if ("reference_data_missing".equals(check)) {
                return "School reference data (grades, terms or subjects)"
                        + " is missing. Tap Check again while online.";
            }
            if ("permission_snapshot_missing".equals(check)) {
                return "Your offline permissions record is missing."
                        + " Sign in again while online to rebuild it.";
            }
            if ("offline_verifier_not_enrolled".equals(check)) {
                return "The offline PIN is not set up yet. Sign in again"
                        + " while online to set it up; downloaded records"
                        + " and offline work are kept.";
            }
            if ("offline_verifier_corrupt".equals(check)) {
                return "The offline PIN record on this phone is damaged."
                        + " Sign in again while online to repair it;"
                        + " downloaded records and offline work are kept.";
            }
            if ("offline_verifier_account_mismatch".equals(check)) {
                return "The offline PIN on this phone belongs to a"
                        + " different account. Sign in again while online"
                        + " with the correct account.";
            }
            if ("key_unavailable".equals(check)) {
                return "The device key that protects offline records is"
                        + " unavailable. Sign in again while online to"
                        + " repair offline access; nothing was erased.";
            }
            if ("not_enrolled".equals(check)) {
                return "Offline mode is not set up on this device yet.";
            }
            return "Offline setup is not complete yet (" + check + ").";
        }
    }

    /** Inputs gathered from durable state; decision logic is pure. */
    static final class Inputs {
        boolean enrolled;
        boolean deviceRevoked;
        boolean accountMatches;
        boolean permissionSnapshotPresent;
        boolean bootstrapComplete;
        boolean manifestPresent;
        boolean manifestComplete;
        boolean countsAgree;
        boolean unmappedScopeRows;
        boolean referenceDataPresent;
        boolean integrityOk;
        boolean foreignKeysOk;
        boolean verifierEnrolled;
        String verifierCheck = "offline_verifier_not_enrolled";
        boolean keyAvailable;
        boolean grantInFuture;
        /** PIN authorisation window (last contact + 30/14d) open. */
        boolean pinWindowInFuture;
        boolean cursorDurable;
        boolean lastSyncPresent;
        boolean storageOk = true;
        boolean protocolOk = true;
        boolean clockTrusted = true;
        int pending;
        int conflicts;
        int blocked;
    }

    static ReadyState decide(Inputs in, List<String> failedChecks) {
        if (!in.enrolled) { failedChecks.add("not_enrolled"); return ReadyState.NOT_ENROLLED; }
        if (in.deviceRevoked) { failedChecks.add("device_revoked"); return ReadyState.DEVICE_REVOKED; }
        if (!in.accountMatches) { failedChecks.add("account_changed"); return ReadyState.ACCOUNT_CHANGED; }
        if (!in.integrityOk || !in.foreignKeysOk) {
            failedChecks.add("database_integrity");
            return ReadyState.DATABASE_ERROR;
        }
        if (!in.keyAvailable) { failedChecks.add("key_unavailable"); return ReadyState.KEY_UNAVAILABLE; }
        if (!in.protocolOk) { failedChecks.add("protocol_too_old"); return ReadyState.PROTOCOL_TOO_OLD; }
        if (!in.storageOk) { failedChecks.add("storage_low"); return ReadyState.STORAGE_LOW; }
        if (!in.clockTrusted) { failedChecks.add("clock_untrusted"); return ReadyState.CLOCK_UNTRUSTED; }
        if (!in.bootstrapComplete || !in.manifestPresent || !in.manifestComplete
                || !in.cursorDurable || !in.lastSyncPresent) {
            // Distinct check per cause: the old single
            // "bootstrap_incomplete" hid whether the download, the
            // manifest stamp, the cursor or the last-sync record was
            // the missing piece, so nobody could tell what to fix.
            if (!in.bootstrapComplete) failedChecks.add("bootstrap_not_complete");
            if (!in.manifestPresent) failedChecks.add("manifest_missing");
            else if (!in.manifestComplete) failedChecks.add("manifest_incomplete");
            if (!in.cursorDurable) failedChecks.add("cursor_not_durable");
            if (!in.lastSyncPresent) failedChecks.add("last_sync_missing");
            return ReadyState.BOOTSTRAP_INCOMPLETE;
        }
        if (!in.countsAgree || in.unmappedScopeRows || !in.referenceDataPresent
                || !in.permissionSnapshotPresent) {
            if (!in.countsAgree || in.unmappedScopeRows) {
                failedChecks.add("partial_scope");
            }
            if (!in.referenceDataPresent) {
                failedChecks.add("reference_data_missing");
            }
            if (!in.permissionSnapshotPresent) {
                failedChecks.add("permission_snapshot_missing");
            }
            return ReadyState.PARTIAL_SCOPE;
        }
        if (!in.verifierEnrolled) {
            failedChecks.add(in.verifierCheck);
            return ReadyState.BOOTSTRAP_INCOMPLETE;
        }
        if (!in.grantInFuture || !in.pinWindowInFuture) {
            // Both must be open: a live server grant with a lapsed
            // PIN window (or vice versa) is not READY.
            failedChecks.add("authorisation_expired");
            return ReadyState.AUTHORISATION_EXPIRED;
        }
        if (in.conflicts > 0 || in.blocked > 0) return ReadyState.READY_WITH_CONFLICTS;
        if (in.pending > 0) return ReadyState.READY_WITH_PENDING;
        return ReadyState.READY;
    }

    private final MukuyuNativeDatabase db;
    private final SyncManifestStore manifestStore;
    private final OfflineAuthManager authManager;
    private final long minFreeBytes;

    /**
     * Without the production auth manager readiness fails closed:
     * a Room offline-auth marker alone never proves a usable PIN.
     */
    public ReadinessVerifier(MukuyuNativeDatabase db, SyncManifestStore manifestStore) {
        this(db, manifestStore, null, 20L * 1024 * 1024);
    }

    public ReadinessVerifier(MukuyuNativeDatabase db, SyncManifestStore manifestStore,
                             OfflineAuthManager authManager) {
        this(db, manifestStore, authManager, 20L * 1024 * 1024);
    }

    ReadinessVerifier(MukuyuNativeDatabase db, SyncManifestStore manifestStore,
                      OfflineAuthManager authManager, long minFreeBytes) {
        this.db = db;
        this.manifestStore = manifestStore;
        this.authManager = authManager;
        this.minFreeBytes = minFreeBytes;
    }

    /**
     * @param expectedAccountId account the UI believes is signed in
     * @param freeBytes available storage, or -1 when unknown (treated ok)
     * @param nowMs current time for grant-expiry evaluation
     */
    public ReadyReport verify(String expectedAccountId, long freeBytes, long nowMs) {
        ReadyReport report = new ReadyReport();
        Inputs in = new Inputs();
        try {
            DeviceEnrolmentEntity enrolment = expectedAccountId == null ? null
                    : db.syncDao().deviceEnrolment(expectedAccountId);
            in.enrolled = enrolment != null && enrolment.deviceId != null
                    && !enrolment.deviceId.trim().isEmpty();
            in.deviceRevoked = enrolment != null && enrolment.revokedAt != null;
            in.accountMatches = enrolment != null
                    && expectedAccountId != null
                    && expectedAccountId.equals(enrolment.accountId);
            report.accountId = expectedAccountId;
            if (enrolment != null) report.grantValidUntil = enrolment.grantValidUntil;

            AccountProfileEntity profile = expectedAccountId == null ? null
                    : db.accountDao().accountProfile(expectedAccountId);
            if (profile != null) report.role = profile.role;
            PermissionSnapshotEntity snapshot = expectedAccountId == null ? null
                    : db.accountDao().permissionSnapshot(expectedAccountId);
            in.permissionSnapshotPresent = snapshot != null;

            SyncStateEntity state = expectedAccountId == null ? null
                    : db.syncDao().syncState(expectedAccountId);
            in.bootstrapComplete = state != null && state.bootstrapComplete;
            in.cursorDurable = state != null && state.epoch != null;
            in.lastSyncPresent = state != null && state.lastSuccessfulSyncAt != null;
            if (state != null) report.lastSuccessfulSyncAt = state.lastSuccessfulSyncAt;

            SyncManifestStore.Manifest manifest = expectedAccountId == null ? null
                    : manifestStore.load(expectedAccountId);
            in.manifestPresent = manifest != null;
            // completedAt is only stamped after pagesComplete +
            // counts were validated (or by an older build after its
            // checkpoint); local count agreement below still guards
            // against a premature stamp.
            in.manifestComplete = manifest != null
                    && manifest.completedAt != null
                    && manifest.pagesComplete && manifest.isValid();
            if (manifest != null) {
                report.expectedRows = manifest.totalExpected();
                RowApplier applier = new RowApplier(db, expectedAccountId, "");
                in.countsAgree = true;
                in.referenceDataPresent = true;
                for (Map.Entry<String, Integer> entry : manifest.counts.entrySet()) {
                    SyncEntityRegistry.EntityDef def =
                            SyncEntityRegistry.get(entry.getKey());
                    if (def == null || !def.isMapped()) {
                        // A record type this build cannot store. Name
                        // it instead of looping on a download that can
                        // never satisfy the manifest.
                        if (entry.getValue() > 0) {
                            in.unmappedScopeRows = true;
                            report.scopeMismatches.add(friendlyName(entry.getKey())
                                    + " 0 of " + entry.getValue()
                                    + " (app update needed)");
                        }
                        continue;
                    }
                    int local = applier.localCount(entry.getKey());
                    report.localRows += Math.max(0, local);
                    // At-least, not exact: pending local inserts,
                    // guardian phone/email split rows and delta
                    // additions legitimately exceed the snapshot
                    // count, and tombstoned rows still count as
                    // downloaded (see RowApplier.localCount). Exact
                    // equality made READY unreachable for staff
                    // accounts (login snapshot + role policy rows).
                    if (local < entry.getValue()) {
                        in.countsAgree = false;
                        report.scopeMismatches.add(friendlyName(entry.getKey())
                                + " " + Math.max(0, local) + " of "
                                + entry.getValue());
                    }
                    if (isReferenceEntity(entry.getKey())
                            && entry.getValue() > 0 && local == 0) {
                        in.referenceDataPresent = false;
                    }
                }
            }

            SupportSQLiteDatabase sql = db.getOpenHelper().getWritableDatabase();
            in.integrityOk = pragmaOk(sql, "PRAGMA integrity_check", "ok");
            in.foreignKeysOk = pragmaEmpty(sql, "PRAGMA foreign_key_check");

            // READY requires the real account-bound PIN verifier in
            // OfflineAuthManager storage plus its device key-wrap.
            // The Room OfflineAuthEntity row is only a marker written
            // at enrolment; marker-only state must not report READY.
            OfflineAuthManager.VerifierStatus verifier = authManager == null
                    ? OfflineAuthManager.VerifierStatus.MISSING
                    : authManager.verifierStatus(expectedAccountId);
            in.verifierEnrolled =
                    verifier == OfflineAuthManager.VerifierStatus.VALID;
            in.keyAvailable =
                    verifier != OfflineAuthManager.VerifierStatus.KEY_UNAVAILABLE;
            switch (verifier) {
                case CORRUPT:
                    in.verifierCheck = "offline_verifier_corrupt";
                    break;
                case ACCOUNT_MISMATCH:
                    in.verifierCheck = "offline_verifier_account_mismatch";
                    break;
                default:
                    in.verifierCheck = "offline_verifier_not_enrolled";
                    break;
            }

            long grantUntil = SyncTime.parseIso(report.grantValidUntil);
            in.grantInFuture = grantUntil > nowMs;
            long pinUntil = authManager == null ? -1L
                    : authManager.authorisationExpiresAtMillis(
                            expectedAccountId);
            in.pinWindowInFuture = pinUntil > nowMs;
            in.storageOk = freeBytes < 0 || freeBytes >= minFreeBytes;

            SyncStatus status = SyncStatus.read(db, expectedAccountId, true, in.enrolled);
            report.pending = status.pending;
            report.failed = status.failed;
            report.conflicts = status.conflicts;
            report.blocked = status.blocked;
            in.pending = status.outstanding();
            in.conflicts = status.conflicts;
            in.blocked = status.blocked;
        } catch (RuntimeException e) {
            report.state = ReadyState.DATABASE_ERROR;
            report.failedChecks.add("database_error");
            return report;
        }
        report.state = decide(in, report.failedChecks);
        return report;
    }

    /** Plain-language record-type name for the setup screen. */
    static String friendlyName(String entity) {
        return entity.replace('_', ' ');
    }

    private static boolean isReferenceEntity(String entity) {
        return "grades".equals(entity) || "terms".equals(entity)
                || "academic_years".equals(entity) || "subjects".equals(entity);
    }

    private static boolean pragmaOk(SupportSQLiteDatabase sql, String pragma, String expected) {
        Cursor cursor = sql.query(pragma, new Object[0]);
        try {
            return cursor.moveToFirst() && expected.equalsIgnoreCase(cursor.getString(0));
        } finally {
            cursor.close();
        }
    }

    private static boolean pragmaEmpty(SupportSQLiteDatabase sql, String pragma) {
        Cursor cursor = sql.query(pragma, new Object[0]);
        try {
            return !cursor.moveToFirst();
        } finally {
            cursor.close();
        }
    }
}
