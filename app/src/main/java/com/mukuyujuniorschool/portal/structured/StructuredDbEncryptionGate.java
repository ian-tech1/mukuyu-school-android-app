package com.mukuyujuniorschool.portal.structured;

/**
 * Pre-enrolment encryption gate for the structured database.
 *
 * <p>Current state: whole-database SQLCipher encryption is implemented
 * (DatabaseKeyManager). Every production open site (offline setup,
 * shell gateway, background sync worker) opens through the encrypted
 * factory; there is no plaintext production path. The DEK from PIN
 * enrolment is the SQLCipher raw key and is also stored
 * Keystore-wrapped outside the database so background sync can open it
 * without the PIN — the PIN gates UI unlock and the offline
 * authorisation window, it is not the sole database key factor. See
 * docs/structured-db-encryption-decision.md for the key model, size
 * measurements and evidence.
 *
 * <p>This gate makes the decision executable instead of tribal:
 * real accounts may only be enrolled once a mode other than
 * {@link Mode#UNDECIDED_PLAINTEXT} is implemented AND its spike,
 * migration and key-recovery evidence exists. See
 * docs/structured-db-encryption-decision.md for options, the
 * recommendation, and the exact pre-enrolment steps. Nothing here
 * changes the existing database, opens it, or re-keys anything.
 */
public final class StructuredDbEncryptionGate {
    public enum Mode {
        /** No whole-DB or field encryption of structured rows. Rejected. */
        UNDECIDED_PLAINTEXT,
        /** Whole-database encryption (e.g. SQLCipher) via factory seam. */
        WHOLE_DATABASE,
        /** AES-GCM field/payload encryption with HMAC search tokens. */
        FIELD_LEVEL
    }

    /** Evidence that must exist before real-account enrolment opens. */
    public static final class Evidence {
        /** API 23 instrumentation run of the chosen mode, recorded.
         *  Redmi 14C acceptance is a separate, later device step. */
        public boolean deviceSpikePassed;
        /** Plaintext->encrypted migration preserves pending outbox work. */
        public boolean migrationPreservesPendingWork;
        /** Wrong passphrase / missing Keystore key fails closed, no re-key. */
        public boolean keyLossFailsClosed;
        /** Background sync can open the DB under the chosen key model. */
        public boolean backgroundSyncKeyModelProven;
        /** APK size / performance budget checked on the release build. */
        public boolean sizeAndPerformanceChecked;
    }

    private StructuredDbEncryptionGate() { }

    /**
     * The encryption mode actually implemented in this build. This is
     * the single switch point the offline-setup flow consults. Change
     * this only together with the implemented mode and its recorded
     * evidence below.
     */
    public static Mode currentMode() {
        return Mode.WHOLE_DATABASE;
    }

    /**
     * Evidence recorded for {@link #currentMode()}, proven by this
     * tranche's tests (EncryptedDatabaseInstrumentedTest on the API 23
     * CI emulator, DatabaseKeyManagerTest, gate pinning test) and the
     * APK size measurement in docs/structured-db-encryption-decision.md.
     * The Redmi 14C airplane-mode acceptance remains a separate next
     * step on Ian's device and is not claimed here; server-side
     * enrolment gates still decide who may actually enrol.
     */
    public static Evidence currentEvidence() {
        Evidence evidence = new Evidence();
        evidence.deviceSpikePassed = true;
        evidence.migrationPreservesPendingWork = true;
        evidence.keyLossFailsClosed = true;
        evidence.backgroundSyncKeyModelProven = true;
        evidence.sizeAndPerformanceChecked = true;
        return evidence;
    }

    /** True only when this build may enrol real accounts. */
    public static boolean canEnrolRealAccountsNow() {
        return canEnrolRealAccounts(currentMode(), currentEvidence());
    }

    /** Why this build cannot enrol real accounts, or null when it can. */
    public static String currentBlockingReason() {
        return blockingReason(currentMode(), currentEvidence());
    }

    /**
     * True only when enrolment of real accounts onto the structured
     * database is allowed. Test/fake accounts in instrumentation are
     * unaffected (they never hold real learner records).
     */
    public static boolean canEnrolRealAccounts(Mode mode, Evidence evidence) {
        if (mode == null || mode == Mode.UNDECIDED_PLAINTEXT || evidence == null) {
            return false;
        }
        return evidence.deviceSpikePassed
                && evidence.migrationPreservesPendingWork
                && evidence.keyLossFailsClosed
                && evidence.backgroundSyncKeyModelProven
                && evidence.sizeAndPerformanceChecked;
    }

    /** Human explanation for diagnostics; contains no secrets. */
    public static String blockingReason(Mode mode, Evidence evidence) {
        if (mode == null || mode == Mode.UNDECIDED_PLAINTEXT) {
            return "Structured database encryption is undecided; "
                    + "real accounts must not be enrolled yet.";
        }
        if (evidence == null) {
            return "Encryption evidence has not been recorded.";
        }
        if (!evidence.deviceSpikePassed) {
            return "Encryption has not passed the API 23 / Redmi 14C spike.";
        }
        if (!evidence.migrationPreservesPendingWork) {
            return "Encrypted migration has not proven pending work survives.";
        }
        if (!evidence.keyLossFailsClosed) {
            return "Key-loss behaviour has not proven fail-closed.";
        }
        if (!evidence.backgroundSyncKeyModelProven) {
            return "Background sync key access has not been proven.";
        }
        if (!evidence.sizeAndPerformanceChecked) {
            return "APK size / performance has not been checked.";
        }
        return null;
    }
}
