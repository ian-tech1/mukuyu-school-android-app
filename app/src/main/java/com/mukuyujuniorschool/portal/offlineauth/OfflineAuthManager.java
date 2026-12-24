package com.mukuyujuniorschool.portal.offlineauth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Offline PIN enrolment and unlock (Phase 1 design section 5, package A4).
 *
 * <p>Enrolment generates a random 256-bit data-encryption key (DEK), wraps
 * it with a key-encryption key derived from the user's 6-digit PIN via
 * PBKDF2-HMAC-SHA256 (128-bit random salt, iterations calibrated to ~700 ms
 * and clamped to 100k-600k, parameters stored with the verifier), then
 * applies the device-bound {@link OuterWrap} (AndroidKeyStore on device).
 * A check value (known constant encrypted under the DEK) lets unlock verify
 * the DEK after unwrapping. No plaintext PIN, password, or server hash is
 * ever stored; a wrong PIN is detected by the AES-GCM tag.
 *
 * <p>Integrity: a SHA-256 digest over account/role/salt/iterations/
 * inner wrapped DEK/check value/last-server-contact, itself wrapped
 * by the device OuterWrap, is stored with the record and verified
 * before verifier status, unlock, session validation and renewal.
 * Tampering with the plaintext fields (e.g. extending last contact)
 * or a legacy record without the digest is CORRUPT: fail closed,
 * no lockout increment, and online re-enrolment repairs it.
 *
 * <p>Lockout: 5 consecutive failures lock unlock for 1 minute, doubling per
 * further failure to a 60-minute cap. Counters are persisted through
 * {@link OfflineAuthStorage} and anchored to both wall-clock and
 * elapsed-realtime, so changing the device clock cannot shorten a lockout
 * within the same boot, and the wall-clock deadline still applies after a
 * reboot. Authorisation expiry: 30 days (staff) / 14 days
 * (parent/student) from last server contact; expiry returns a typed result
 * requiring online re-login and never deletes data.
 *
 * <p>Offline-setup wiring: OfflineSetupActivity enrols the PIN through
 * this class during first sync. PIN enrolment alone makes no claim that
 * offline mode is ready; readiness is ReadinessVerifier's call.
 */
public final class OfflineAuthManager {

    public static final int PIN_LENGTH = 6;
    public static final int MAX_FAILURES_BEFORE_LOCKOUT = 5;
    public static final long BASE_LOCKOUT_MILLIS = 60_000L;
    public static final long MAX_LOCKOUT_MILLIS = 60L * 60_000L;

    private static final String RECORD_KEY = "offline_auth_record_v1";
    private static final String SESSION_KEY = "offline_auth_session_v1";
    /**
     * Cached-session lifetime after a PIN unlock or an authenticated
     * online sign-in. Within it, re-entering the offline app must not
     * demand the PIN/password again; after it (or on logout) the PIN is
     * required again. Never extends past the offline authorisation
     * window (30d staff / 14d parent-student from last server contact).
     */
    public static final long SESSION_TTL_MILLIS = 12L * 60L * 60L * 1000L;
    private static final int RECORD_VERSION = 1;
    private static final int SALT_BYTES = 16; // 128-bit salt
    private static final int DEK_BYTES = 32; // AES-256
    private static final int KEK_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final byte[] CHECK_CONSTANT =
            "mukuyu-offline-auth-check-v1".getBytes(StandardCharsets.UTF_8);

    private final OfflineAuthStorage storage;
    private final OuterWrap outerWrap;
    private final AuthClock clock;
    private final SecureRandom random;

    public OfflineAuthManager(OfflineAuthStorage storage, OuterWrap outerWrap, AuthClock clock) {
        this(storage, outerWrap, clock, new SecureRandom());
    }

    OfflineAuthManager(OfflineAuthStorage storage, OuterWrap outerWrap, AuthClock clock,
                       SecureRandom random) {
        if (storage == null || outerWrap == null || clock == null || random == null) {
            throw new IllegalArgumentException("storage, outerWrap, clock and random are required");
        }
        this.storage = storage;
        this.outerWrap = outerWrap;
        this.clock = clock;
        this.random = random;
    }

    public enum UnlockStatus {
        SUCCESS,
        WRONG_PIN,
        LOCKED_OUT,
        /** Correct PIN, but the offline window has expired: online re-login required. */
        EXPIRED_REQUIRES_ONLINE,
        NOT_ENROLLED,
        INVALID_PIN_FORMAT,
        /** Stored record unreadable/tampered; fail closed, data untouched. */
        CORRUPT_RECORD
    }

    /** Typed unlock outcome. The DEK is present only on {@link UnlockStatus#SUCCESS}. */
    public static final class UnlockResult {
        public final UnlockStatus status;
        public final long lockoutRemainingMillis;
        public final long authorisationExpiresAtMillis;
        private final byte[] dek;

        private UnlockResult(UnlockStatus status, long lockoutRemainingMillis,
                             long authorisationExpiresAtMillis, byte[] dek) {
            this.status = status;
            this.lockoutRemainingMillis = lockoutRemainingMillis;
            this.authorisationExpiresAtMillis = authorisationExpiresAtMillis;
            this.dek = dek;
        }

        /** Copy of the unwrapped DEK on success, otherwise {@code null}. Caller wipes it. */
        public byte[] dek() {
            return dek == null ? null : dek.clone();
        }
    }

    public static boolean isValidPinFormat(char[] pin) {
        if (pin == null || pin.length != PIN_LENGTH) return false;
        for (char c : pin) {
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    /** Lockout duration after {@code consecutiveFailures} failures (0 below the threshold). */
    public static long lockoutDurationMillis(int consecutiveFailures) {
        if (consecutiveFailures < MAX_FAILURES_BEFORE_LOCKOUT) return 0L;
        int doublings = consecutiveFailures - MAX_FAILURES_BEFORE_LOCKOUT;
        if (doublings >= 6) return MAX_LOCKOUT_MILLIS; // 1m << 6 = 64m, capped at 60m
        return Math.min(BASE_LOCKOUT_MILLIS << doublings, MAX_LOCKOUT_MILLIS);
    }

    public boolean isEnrolled() {
        return storage.get(RECORD_KEY) != null;
    }

    /** Production PIN-verifier state, without exposing PIN/key material. */
    public enum VerifierStatus {
        VALID,
        /** No production verifier record (a Room marker alone is not one). */
        MISSING,
        /** Record present but undecodable or structurally invalid. */
        CORRUPT,
        /** Verifier belongs to a different account. */
        ACCOUNT_MISMATCH,
        /** Device key-wrap unavailable: wrapped DEK cannot be unwrapped. */
        KEY_UNAVAILABLE
    }

    /**
     * Verify the real account-bound PIN credential exists and its
     * device key-wrap is available. Does not need (or reveal) the PIN:
     * the outer wrap is removed and only the inner wrapped-DEK length
     * is checked, then wiped. Fail-closed on every anomaly.
     */
    public synchronized VerifierStatus verifierStatus(String expectedAccountId) {
        String encoded = storage.get(RECORD_KEY);
        if (encoded == null) return VerifierStatus.MISSING;
        Record record;
        try {
            record = Record.decode(encoded);
        } catch (RuntimeException corrupt) {
            return VerifierStatus.CORRUPT;
        }
        if (expectedAccountId == null || expectedAccountId.isEmpty()
                || !expectedAccountId.equals(record.accountId)) {
            return VerifierStatus.ACCOUNT_MISMATCH;
        }
        Integrity integrity = verifyIntegrity(record);
        if (integrity == Integrity.KEY_UNAVAILABLE) {
            return VerifierStatus.KEY_UNAVAILABLE;
        }
        if (integrity != Integrity.VALID) return VerifierStatus.CORRUPT;
        // checkValue = [ivLen][iv][CHECK_CONSTANT + GCM tag]; the IV
        // length byte itself must be the expected 12, not just the
        // total length coincidentally matching.
        if (record.checkValue == null
                || record.checkValue.length != 1 + IV_BYTES
                        + CHECK_CONSTANT.length + TAG_BITS / 8
                || (record.checkValue[0] & 0xff) != IV_BYTES
                || record.wrappedDek == null || record.wrappedDek.length == 0) {
            return VerifierStatus.CORRUPT;
        }
        byte[] pinWrappedDek = null;
        int pinWrappedLength = -1;
        int pinWrappedIvBytes = -1;
        try {
            pinWrappedDek = outerWrap.unwrap(record.wrappedDek);
            if (pinWrappedDek != null && pinWrappedDek.length > 0) {
                pinWrappedLength = pinWrappedDek.length;
                pinWrappedIvBytes = pinWrappedDek[0] & 0xff;
            }
        } catch (GeneralSecurityException | RuntimeException unavailable) {
            return VerifierStatus.KEY_UNAVAILABLE;
        } finally {
            if (pinWrappedDek != null) Arrays.fill(pinWrappedDek, (byte) 0);
        }
        // Inner value = [ivLen][iv][DEK + GCM tag]; length/IV byte were
        // captured before wiping the unwrapped bytes.
        if (pinWrappedDek == null) return VerifierStatus.KEY_UNAVAILABLE;
        if (pinWrappedLength != 1 + IV_BYTES + DEK_BYTES + TAG_BITS / 8
                || pinWrappedIvBytes != IV_BYTES) {
            return VerifierStatus.CORRUPT;
        }
        return VerifierStatus.VALID;
    }

    /** Account the enrolled PIN belongs to, or null when not enrolled. */
    public String enrolledAccountIdOrNull() {
        String encoded = storage.get(RECORD_KEY);
        if (encoded == null) return null;
        try {
            Record record = Record.decode(encoded);
            // Corrupt/legacy (no integrity digest) reads as not
            // enrolled, so online setup re-enrols the PIN around the
            // existing database DEK instead of trusting the record.
            return verifyIntegrity(record) == Integrity.VALID
                    ? record.accountId : null;
        } catch (RuntimeException corrupt) {
            return null;
        }
    }

    /**
     * Enrols a PIN for {@code accountId}. {@code lastServerContactMillis} is
     * the wall-clock time of the online login that authorised enrolment; the
     * offline window runs from there. Iterations are calibrated on device.
     * Replaces any existing record (single active account per device); the
     * caller is responsible for safe-switch checks before re-enrolling a
     * different account (see {@link AccountLifecycle}).
     */
    public void enrol(char[] pin, String accountId, RoleCategory role,
                      long lastServerContactMillis) throws GeneralSecurityException {
        enrol(pin, accountId, role, lastServerContactMillis, Pbkdf2Sha256.calibrateForDevice());
    }

    /** Enrolment with explicit iteration count (clamped); used by tests. */
    public void enrol(char[] pin, String accountId, RoleCategory role,
                      long lastServerContactMillis, int iterations)
            throws GeneralSecurityException {
        byte[] dek = enrolInternal(pin, accountId, role, lastServerContactMillis,
                iterations, null);
        Arrays.fill(dek, (byte) 0);
    }

    /**
     * Enrols and returns a copy of the generated DEK (caller wipes it).
     * The structured-database encryption tranche uses the DEK as the
     * SQLCipher raw key, so enrolment must be able to hand it to the
     * database key manager instead of wiping it unseen.
     */
    public byte[] enrolAndReturnDek(char[] pin, String accountId, RoleCategory role,
                                    long lastServerContactMillis)
            throws GeneralSecurityException {
        return enrolAndReturnDek(pin, accountId, role, lastServerContactMillis,
                Pbkdf2Sha256.calibrateForDevice());
    }

    /** {@link #enrolAndReturnDek} with explicit iteration count; used by tests. */
    public byte[] enrolAndReturnDek(char[] pin, String accountId, RoleCategory role,
                                    long lastServerContactMillis, int iterations)
            throws GeneralSecurityException {
        return enrolInternal(pin, accountId, role, lastServerContactMillis,
                iterations, null);
    }

    /**
     * Enrols wrapping a caller-supplied existing DEK instead of
     * generating a new one. Re-enrolment must reuse the database DEK
     * (DatabaseKeyManager) so the encrypted structured database is never
     * orphaned by a fresh PIN record. The caller's array is not wiped.
     */
    public void enrolWithExistingDek(char[] pin, String accountId, RoleCategory role,
                                     long lastServerContactMillis, byte[] existingDek)
            throws GeneralSecurityException {
        enrolWithExistingDek(pin, accountId, role, lastServerContactMillis,
                Pbkdf2Sha256.calibrateForDevice(), existingDek);
    }

    /** {@link #enrolWithExistingDek} with explicit iteration count; used by tests. */
    public void enrolWithExistingDek(char[] pin, String accountId, RoleCategory role,
                                     long lastServerContactMillis, int iterations,
                                     byte[] existingDek)
            throws GeneralSecurityException {
        if (existingDek == null || existingDek.length != DEK_BYTES) {
            throw new IllegalArgumentException(
                    "existing DEK must be " + DEK_BYTES + " bytes");
        }
        byte[] dek = enrolInternal(pin, accountId, role, lastServerContactMillis,
                iterations, existingDek.clone());
        Arrays.fill(dek, (byte) 0);
    }

    /**
     * Shared enrolment body. {@code suppliedDekOrNull} is consumed
     * (wiped) by this method; the returned array is a fresh copy the
     * caller owns and wipes.
     */
    private byte[] enrolInternal(char[] pin, String accountId, RoleCategory role,
                                 long lastServerContactMillis, int iterations,
                                 byte[] suppliedDekOrNull)
            throws GeneralSecurityException {
        if (!isValidPinFormat(pin)) {
            if (suppliedDekOrNull != null) Arrays.fill(suppliedDekOrNull, (byte) 0);
            throw new IllegalArgumentException("PIN must be exactly " + PIN_LENGTH + " digits");
        }
        if (accountId == null || accountId.isEmpty() || role == null) {
            if (suppliedDekOrNull != null) Arrays.fill(suppliedDekOrNull, (byte) 0);
            throw new IllegalArgumentException("accountId and role are required");
        }
        int clampedIterations = Pbkdf2Sha256.clampIterations(iterations);
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        byte[] dek = suppliedDekOrNull;
        if (dek == null) {
            dek = new byte[DEK_BYTES];
            random.nextBytes(dek);
        }
        byte[] kek = null;
        try {
            kek = Pbkdf2Sha256.derive(pin, salt, clampedIterations, KEK_BYTES);
            byte[] wrappedDek = outerWrap.wrap(
                    aesGcmEncrypt(kek, dek, aad(accountId, role, clampedIterations)));
            byte[] checkValue = aesGcmEncrypt(dek, CHECK_CONSTANT, aad(accountId, role, clampedIterations));

            Record record = new Record();
            record.accountId = accountId;
            record.role = role;
            record.salt = salt;
            record.iterations = clampedIterations;
            record.wrappedDek = wrappedDek;
            record.checkValue = checkValue;
            record.lastServerContactMillis = lastServerContactMillis;
            record.consecutiveFailures = 0;
            record.lockoutUntilWallMillis = 0L;
            record.lockoutAnchorElapsedMillis = -1L;
            record.lockoutDurationMillis = 0L;
            record.lastObservedWallMillis = clock.wallMillis();
            sealRecord(record);
            storage.put(RECORD_KEY, record.encode());
            storage.remove(SESSION_KEY);
            return dek.clone();
        } finally {
            if (kek != null) Arrays.fill(kek, (byte) 0);
            Arrays.fill(dek, (byte) 0);
        }
    }

    /**
     * Attempts an offline unlock. Never throws for a wrong PIN, lockout, or
     * expiry; those are typed results. Generic outcomes only: callers must
     * not leak counts or data on the lock screen.
     */
    public synchronized UnlockResult unlock(char[] pin) {
        String encoded = storage.get(RECORD_KEY);
        if (encoded == null) {
            return new UnlockResult(UnlockStatus.NOT_ENROLLED, 0L, 0L, null);
        }
        Record record;
        try {
            record = Record.decode(encoded);
        } catch (RuntimeException corrupt) {
            return new UnlockResult(UnlockStatus.CORRUPT_RECORD, 0L, 0L, null);
        }
        long expiresAt = record.lastServerContactMillis + record.role.windowMillis();
        if (verifyIntegrity(record) != Integrity.VALID
                || record.checkValue == null
                || record.checkValue.length != 1 + IV_BYTES
                        + CHECK_CONSTANT.length + TAG_BITS / 8
                || (record.checkValue[0] & 0xff) != IV_BYTES) {
            // Tampered/legacy record: fail closed WITHOUT counting a
            // PIN failure (no lockout for corruption).
            return new UnlockResult(UnlockStatus.CORRUPT_RECORD, 0L,
                    expiresAt, null);
        }
        if (!isValidPinFormat(pin)) {
            return new UnlockResult(UnlockStatus.INVALID_PIN_FORMAT, 0L, expiresAt, null);
        }

        long remaining = lockoutRemainingMillis(record);
        if (remaining > 0L) {
            return new UnlockResult(UnlockStatus.LOCKED_OUT, remaining, expiresAt, null);
        }

        byte[] kek = null;
        byte[] dek = null;
        try {
            kek = Pbkdf2Sha256.derive(pin, record.salt, record.iterations, KEK_BYTES);
            byte[] pinWrappedDek = outerWrap.unwrap(record.wrappedDek);
            if (pinWrappedDek == null
                    || pinWrappedDek.length != 1 + IV_BYTES + DEK_BYTES
                            + TAG_BITS / 8
                    || (pinWrappedDek[0] & 0xff) != IV_BYTES) {
                return new UnlockResult(UnlockStatus.CORRUPT_RECORD, 0L,
                        expiresAt, null);
            }
            dek = aesGcmDecrypt(kek, pinWrappedDek,
                    aad(record.accountId, record.role, record.iterations));
            byte[] check = aesGcmDecrypt(dek, record.checkValue,
                    aad(record.accountId, record.role, record.iterations));
            boolean checkOk = MessageDigest.isEqual(check, CHECK_CONSTANT);
            Arrays.fill(check, (byte) 0);
            if (!checkOk) {
                throw new GeneralSecurityException("Offline-auth check value mismatch");
            }
        } catch (GeneralSecurityException failure) {
            // Wrong PIN (GCM tag failure) and tampered/corrupt material are
            // indistinguishable here by design; both count as a failure so
            // tampering cannot bypass the lockout.
            if (dek != null) Arrays.fill(dek, (byte) 0);
            return registerFailure(record, expiresAt);
        } finally {
            if (kek != null) Arrays.fill(kek, (byte) 0);
        }

        // Correct PIN: reset failure state even if the window has expired.
        record.consecutiveFailures = 0;
        record.lockoutUntilWallMillis = 0L;
        record.lockoutAnchorElapsedMillis = -1L;
        record.lockoutDurationMillis = 0L;
        record.lastObservedWallMillis = Math.max(record.lastObservedWallMillis, clock.wallMillis());
        try {
            sealRecord(record);
        } catch (GeneralSecurityException sealFailure) {
            Arrays.fill(dek, (byte) 0);
            return new UnlockResult(UnlockStatus.CORRUPT_RECORD, 0L,
                    expiresAt, null);
        }
        storage.put(RECORD_KEY, record.encode());

        if (clock.wallMillis() >= expiresAt) {
            Arrays.fill(dek, (byte) 0);
            return new UnlockResult(UnlockStatus.EXPIRED_REQUIRES_ONLINE, 0L, expiresAt, null);
        }
        // PIN verified: cache a scoped, expiring session so moving
        // online<->offline or re-entering the app does not demand the
        // PIN again until the session lapses or the user signs out.
        establishSessionLocked(record, null, null);
        return new UnlockResult(UnlockStatus.SUCCESS, 0L, expiresAt, dek);
    }

    /**
     * Records a fresh server contact (online re-login / successful sync
     * authentication), renewing the offline window without touching data,
     * pending work, or the PIN verifier. Optionally updates the role
     * category if the server grant changed it.
     */
    public synchronized boolean recordServerContact(long wallMillis, RoleCategory roleOrNull) {
        return recordServerContact(null, wallMillis, roleOrNull);
    }

    /**
     * Account-scoped renewal: only the enrolled account's record is
     * renewed, and only when its integrity digest verifies (a
     * corrupt/legacy record must re-enrol online, not be extended).
     */
    public synchronized boolean recordServerContact(String expectedAccountId,
            long wallMillis, RoleCategory roleOrNull) {
        String encoded = storage.get(RECORD_KEY);
        if (encoded == null) return false;
        Record record;
        try {
            record = Record.decode(encoded);
        } catch (RuntimeException corrupt) {
            return false;
        }
        if (expectedAccountId != null
                && !expectedAccountId.equals(record.accountId)) {
            return false;
        }
        if (verifyIntegrity(record) != Integrity.VALID) return false;
        if (wallMillis <= 0) return false;
        // Monotonic: a stale/rolled-back clock reading must never
        // move the authorisation window backwards (or a renewal
        // replay shorten it). Server contact only extends.
        record.lastServerContactMillis = Math.max(
                record.lastServerContactMillis, wallMillis);
        if (roleOrNull != null) record.role = roleOrNull;
        record.lastObservedWallMillis = Math.max(record.lastObservedWallMillis, wallMillis);
        try {
            sealRecord(record);
        } catch (GeneralSecurityException sealFailure) {
            return false;
        }
        storage.put(RECORD_KEY, record.encode());
        // Authenticated server contact renews a live cached session
        // (still capped by the renewed authorisation window); it never
        // creates one for a signed-out device.
        if (validateSessionLocked(record, null, null, null)
                == SessionStatus.VALID) {
            CachedSession live = readSessionLocked();
            establishSessionLocked(record,
                    live == null ? null : live.schoolId,
                    live == null ? null : live.roleName);
        }
        return true;
    }

    /**
     * PIN authorisation expiry (last server contact + role window)
     * for the enrolled account, or -1 when absent/corrupt/mismatched.
     * Readiness requires BOTH the server grant and this window open.
     */
    public synchronized long authorisationExpiresAtMillis(
            String expectedAccountId) {
        Record record = readRecordOrNull();
        if (record == null || expectedAccountId == null
                || !expectedAccountId.equals(record.accountId)) {
            return -1L;
        }
        return record.lastServerContactMillis + record.role.windowMillis();
    }

    /** Remaining lockout in milliseconds, or 0 if unlock may be attempted. */
    public synchronized long currentLockoutRemainingMillis() {
        String encoded = storage.get(RECORD_KEY);
        if (encoded == null) return 0L;
        try {
            Record record = Record.decode(encoded);
            return verifyIntegrity(record) == Integrity.VALID
                    ? lockoutRemainingMillis(record) : 0L;
        } catch (RuntimeException corrupt) {
            return 0L;
        }
    }

    /** Clears session state only (logout). Enrolment, records and pending work are preserved. */
    public synchronized void clearSession() {
        storage.remove(SESSION_KEY);
    }

    /** True only for a live, unexpired cached session (never mere presence). */
    public synchronized boolean hasSession() {
        return validateSession(null, null, null) == SessionStatus.VALID;
    }

    /** Why a cached session may or may not skip the PIN prompt. */
    public enum SessionStatus {
        VALID,
        /** No cached session (signed out / never unlocked): PIN required. */
        NONE,
        /** Session TTL lapsed: PIN required again. */
        EXPIRED,
        /** Offline authorisation window lapsed: online sign-in required. */
        AUTHORISATION_EXPIRED,
        /** Session belongs to a different account than expected/enrolled. */
        ACCOUNT_MISMATCH,
        /** Session school/role scope differs from the expected scope. */
        SCOPE_MISMATCH,
        /** Stored session unreadable/tampered/legacy plaintext: fail closed. */
        CORRUPT
    }

    /** Decoded cached session. Scope fields may be empty when unknown. */
    public static final class CachedSession {
        public final String accountId;
        public final String schoolId;
        public final String roleName;
        public final long issuedAtMillis;
        public final long expiresAtMillis;

        CachedSession(String accountId, String schoolId, String roleName,
                      long issuedAtMillis, long expiresAtMillis) {
            this.accountId = accountId;
            this.schoolId = schoolId;
            this.roleName = roleName;
            this.issuedAtMillis = issuedAtMillis;
            this.expiresAtMillis = expiresAtMillis;
        }
    }

    /**
     * Cache a session for an already-authenticated user (online sign-in
     * or PIN just chosen at enrolment), so no separate offline password
     * is demanded when connectivity drops. Fails closed: returns false
     * unless the account matches the enrolled PIN record and the
     * offline authorisation window is still open. The session blob is
     * {@link OuterWrap}-wrapped (AndroidKeyStore on device), so it
     * cannot be forged or copied to another device; it contains no
     * password, PIN or token.
     */
    public synchronized boolean establishSession(String accountId,
                                                 String schoolId,
                                                 String roleName) {
        Record record = readRecordOrNull();
        if (record == null || accountId == null
                || !record.accountId.equals(accountId)) {
            return false;
        }
        long authorisationExpiresAt =
                record.lastServerContactMillis + record.role.windowMillis();
        if (clock.wallMillis() >= authorisationExpiresAt) return false;
        return establishSessionLocked(record, schoolId, roleName);
    }

    /**
     * Validate the cached session against the expected scope. Account
     * must match the enrolled record exactly and, when supplied, the
     * expected account; school/role are enforced whenever both the
     * session and the expectation carry a value (provisioning does not
     * always know the school id). Expired/corrupt sessions are cleared
     * (locked) as a side effect; enrolment and data are never touched.
     */
    public synchronized SessionStatus validateSession(String expectedAccountId,
                                                      String expectedSchoolId,
                                                      String expectedRoleName) {
        Record record = readRecordOrNull();
        if (record == null) {
            // No enrolled account: a session can never be valid.
            if (storage.get(SESSION_KEY) != null) storage.remove(SESSION_KEY);
            return SessionStatus.NONE;
        }
        return validateSessionLocked(record, expectedAccountId,
                expectedSchoolId, expectedRoleName);
    }

    /** The live cached session, or null unless {@link SessionStatus#VALID}. */
    public synchronized CachedSession currentSessionOrNull() {
        if (validateSession(null, null, null) != SessionStatus.VALID) {
            return null;
        }
        return readSessionLocked();
    }

    private SessionStatus validateSessionLocked(Record record,
                                                String expectedAccountId,
                                                String expectedSchoolId,
                                                String expectedRoleName) {
        String encoded = storage.get(SESSION_KEY);
        if (encoded == null) return SessionStatus.NONE;
        CachedSession session = readSessionLocked();
        if (session == null) {
            storage.remove(SESSION_KEY);
            return SessionStatus.CORRUPT;
        }
        if (!record.accountId.equals(session.accountId)
                || (expectedAccountId != null && !expectedAccountId.isEmpty()
                        && !expectedAccountId.equals(session.accountId))) {
            return SessionStatus.ACCOUNT_MISMATCH;
        }
        if (scopeDiffers(session.schoolId, expectedSchoolId)
                || scopeDiffers(session.roleName, expectedRoleName)) {
            // Clear the stale-scope session: PIN unlock preserves
            // previous scope, so leaving it made a correct PIN loop
            // setup -> shell -> setup forever after a role change.
            storage.remove(SESSION_KEY);
            return SessionStatus.SCOPE_MISMATCH;
        }
        // Clock rollback must not extend a session: judge expiry
        // against the latest wall time this record has observed.
        long now = Math.max(clock.wallMillis(),
                record.lastObservedWallMillis);
        long authorisationExpiresAt =
                record.lastServerContactMillis + record.role.windowMillis();
        if (now >= authorisationExpiresAt) {
            storage.remove(SESSION_KEY);
            return SessionStatus.AUTHORISATION_EXPIRED;
        }
        if (now >= session.expiresAtMillis
                || session.issuedAtMillis > now + SESSION_TTL_MILLIS) {
            storage.remove(SESSION_KEY);
            return SessionStatus.EXPIRED;
        }
        return SessionStatus.VALID;
    }

    private static boolean scopeDiffers(String sessionValue, String expected) {
        return sessionValue != null && !sessionValue.isEmpty()
                && expected != null && !expected.isEmpty()
                && !sessionValue.equals(expected);
    }

    private boolean establishSessionLocked(Record record, String schoolId,
                                           String roleName) {
        long now = clock.wallMillis();
        long authorisationExpiresAt =
                record.lastServerContactMillis + record.role.windowMillis();
        long expiresAt = Math.min(now + SESSION_TTL_MILLIS,
                authorisationExpiresAt);
        if (expiresAt <= now) return false;
        // Preserve known scope across renewals (e.g. PIN unlock knows
        // neither school nor portal role name).
        CachedSession previous = readSessionLocked();
        String school = firstNonEmpty(schoolId,
                previous != null && record.accountId.equals(previous.accountId)
                        ? previous.schoolId : null);
        String role = firstNonEmpty(roleName,
                previous != null && record.accountId.equals(previous.accountId)
                        ? previous.roleName : null);
        String plain = "v2\n"
                + "accountId=" + hex(record.accountId) + "\n"
                + "schoolId=" + hex(school) + "\n"
                + "roleName=" + hex(role) + "\n"
                + "issuedAtMillis=" + now + "\n"
                + "expiresAtMillis=" + expiresAt + "\n";
        try {
            byte[] wrapped = outerWrap.wrap(
                    plain.getBytes(StandardCharsets.UTF_8));
            storage.put(SESSION_KEY, HexCodec.encode(wrapped));
            return true;
        } catch (GeneralSecurityException failure) {
            // Fail closed: no session rather than a plaintext one.
            storage.remove(SESSION_KEY);
            return false;
        }
    }

    private CachedSession readSessionLocked() {
        String encoded = storage.get(SESSION_KEY);
        if (encoded == null) return null;
        try {
            byte[] plain = outerWrap.unwrap(HexCodec.decode(encoded));
            Map<String, String> fields = new HashMap<>();
            String text = new String(plain, StandardCharsets.UTF_8);
            String[] lines = text.split("\n");
            if (lines.length == 0 || !"v2".equals(lines[0].trim())) return null;
            for (String line : lines) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    fields.put(line.substring(0, eq),
                            line.substring(eq + 1).trim());
                }
            }
            return new CachedSession(
                    unhex(fields.get("accountId")),
                    unhex(fields.get("schoolId")),
                    unhex(fields.get("roleName")),
                    Long.parseLong(requiredSessionField(fields,
                            "issuedAtMillis")),
                    Long.parseLong(requiredSessionField(fields,
                            "expiresAtMillis")));
        } catch (RuntimeException | GeneralSecurityException failure) {
            return null;
        }
    }

    private Record readRecordOrNull() {
        String encoded = storage.get(RECORD_KEY);
        if (encoded == null) return null;
        try {
            Record record = Record.decode(encoded);
            return verifyIntegrity(record) == Integrity.VALID
                    ? record : null;
        } catch (RuntimeException corrupt) {
            return null;
        }
    }

    private enum Integrity { VALID, CORRUPT, KEY_UNAVAILABLE }

    /** Canonical bytes the integrity digest covers. */
    private static byte[] integrityInput(Record record) {
        String canonical = "mukuyu-offline-auth-integrity-v2\n"
                + "accountId=" + HexCodec.encode(
                        record.accountId.getBytes(StandardCharsets.UTF_8))
                + "\nrole=" + record.role.name()
                + "\nsalt=" + HexCodec.encode(record.salt)
                + "\niterations=" + record.iterations
                + "\nwrappedDek=" + HexCodec.encode(record.wrappedDek)
                + "\ncheckValue=" + HexCodec.encode(record.checkValue)
                + "\nlastServerContactMillis="
                + record.lastServerContactMillis
                + "\nconsecutiveFailures=" + record.consecutiveFailures
                + "\nlockoutUntilWallMillis=" + record.lockoutUntilWallMillis
                + "\nlockoutAnchorElapsedMillis="
                + record.lockoutAnchorElapsedMillis
                + "\nlockoutDurationMillis=" + record.lockoutDurationMillis
                + "\nlastObservedWallMillis=" + record.lastObservedWallMillis
                + "\n";
        return canonical.getBytes(StandardCharsets.UTF_8);
    }

    private void sealRecord(Record record) throws GeneralSecurityException {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(integrityInput(record));
        try {
            record.integrity = outerWrap.wrap(digest);
        } finally {
            Arrays.fill(digest, (byte) 0);
        }
    }

    private Integrity verifyIntegrity(Record record) {
        if (record == null || record.integrity == null
                || record.integrity.length == 0) {
            return Integrity.CORRUPT;
        }
        byte[] unwrapped = null;
        try {
            unwrapped = outerWrap.unwrap(record.integrity);
            byte[] expected = MessageDigest.getInstance("SHA-256")
                    .digest(integrityInput(record));
            boolean valid = unwrapped != null
                    && MessageDigest.isEqual(unwrapped, expected);
            Arrays.fill(expected, (byte) 0);
            return valid ? Integrity.VALID : Integrity.CORRUPT;
        } catch (GeneralSecurityException | RuntimeException failure) {
            return Integrity.KEY_UNAVAILABLE;
        } finally {
            if (unwrapped != null) Arrays.fill(unwrapped, (byte) 0);
        }
    }

    private static String firstNonEmpty(String first, String second) {
        if (first != null && !first.isEmpty()) return first;
        return second == null ? "" : second;
    }

    private static String hex(String value) {
        return HexCodec.encode((value == null ? "" : value)
                .getBytes(StandardCharsets.UTF_8));
    }

    private static String unhex(String value) {
        if (value == null || value.isEmpty()) return "";
        return new String(HexCodec.decode(value), StandardCharsets.UTF_8);
    }

    private static String requiredSessionField(Map<String, String> fields,
                                               String key) {
        String value = fields.get(key);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("Missing session field: " + key);
        }
        return value;
    }

    private UnlockResult registerFailure(Record record, long expiresAt) {
        record.consecutiveFailures++;
        long duration = lockoutDurationMillis(record.consecutiveFailures);
        long nowWall = clock.wallMillis();
        record.lastObservedWallMillis = Math.max(record.lastObservedWallMillis, nowWall);
        if (duration > 0L) {
            record.lockoutDurationMillis = duration;
            record.lockoutUntilWallMillis = nowWall + duration;
            record.lockoutAnchorElapsedMillis = clock.elapsedRealtimeMillis();
        }
        try {
            sealRecord(record);
        } catch (GeneralSecurityException sealFailure) {
            // Do not leave an older valid digest on a record whose lockout
            // state changed. Invalidate it so a later attempt fails closed.
            record.integrity = null;
            storage.put(RECORD_KEY, record.encode());
            return new UnlockResult(UnlockStatus.CORRUPT_RECORD, 0L,
                    expiresAt, null);
        }
        storage.put(RECORD_KEY, record.encode());
        if (duration > 0L) {
            return new UnlockResult(UnlockStatus.LOCKED_OUT, duration, expiresAt, null);
        }
        return new UnlockResult(UnlockStatus.WRONG_PIN, 0L, expiresAt, null);
    }

    /**
     * Lockout remaining from both clocks. Within the same boot the
     * elapsed-realtime anchor is authoritative against wall-clock jumps in
     * either direction (taking the maximum of the two remainders means a
     * clock change can only ever extend, never shorten, the lockout). After
     * a reboot the anchor is in the future relative to the reset
     * elapsed-realtime and is ignored; the persisted wall-clock deadline
     * (floored at the last observed wall time) then applies. Residual risk:
     * reboot plus deliberate wall-clock advance can shorten a lockout; the
     * online-login escape remains server-rate-limited, and this is
     * documented for the provisioning tranche.
     */
    private long lockoutRemainingMillis(Record record) {
        if (record.lockoutDurationMillis <= 0L) return 0L;
        long nowWall = clock.wallMillis();
        long effectiveWall = Math.max(nowWall, record.lastObservedWallMillis);
        long wallRemaining = record.lockoutUntilWallMillis - effectiveWall;
        long remaining = wallRemaining;
        long anchor = record.lockoutAnchorElapsedMillis;
        long elapsed = clock.elapsedRealtimeMillis();
        if (anchor >= 0L && elapsed >= anchor) {
            long elapsedRemaining = record.lockoutDurationMillis - (elapsed - anchor);
            remaining = Math.max(remaining, elapsedRemaining);
        }
        return Math.max(remaining, 0L);
    }

    private static byte[] aad(String accountId, RoleCategory role, int iterations) {
        return ("mukuyu-offline-auth-v1|" + accountId + "|" + role.name() + "|" + iterations)
                .getBytes(StandardCharsets.UTF_8);
    }

    private byte[] aesGcmEncrypt(byte[] key, byte[] plaintext, byte[] aad)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
        cipher.updateAAD(aad);
        byte[] iv = cipher.getIV();
        if (iv == null || iv.length != IV_BYTES) {
            throw new GeneralSecurityException("Unexpected IV from cipher");
        }
        byte[] ciphertext = cipher.doFinal(plaintext);
        byte[] combined = new byte[1 + iv.length + ciphertext.length];
        combined[0] = (byte) iv.length;
        System.arraycopy(iv, 0, combined, 1, iv.length);
        System.arraycopy(ciphertext, 0, combined, 1 + iv.length, ciphertext.length);
        return combined;
    }

    private static byte[] aesGcmDecrypt(byte[] key, byte[] combined, byte[] aad)
            throws GeneralSecurityException {
        if (combined == null || combined.length < 1 + IV_BYTES + TAG_BITS / 8) {
            throw new GeneralSecurityException("Wrapped value is incomplete");
        }
        int ivLength = combined[0] & 0xff;
        if (ivLength != IV_BYTES) {
            throw new GeneralSecurityException("Invalid wrapped-value IV");
        }
        byte[] iv = Arrays.copyOfRange(combined, 1, 1 + ivLength);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(aad);
        return cipher.doFinal(combined, 1 + ivLength, combined.length - 1 - ivLength);
    }

    /**
     * Stored verifier record: one {@code key=value} per line, binary fields
     * hex-encoded. Deliberately a single opaque string so the A2 database
     * can store it unchanged in one column.
     */
    static final class Record {
        String accountId;
        RoleCategory role;
        byte[] salt;
        int iterations;
        byte[] wrappedDek;
        byte[] checkValue;
        long lastServerContactMillis;
        int consecutiveFailures;
        long lockoutUntilWallMillis;
        long lockoutAnchorElapsedMillis;
        long lockoutDurationMillis;
        long lastObservedWallMillis;
        /** OuterWrap-wrapped SHA-256 over the security fields. */
        byte[] integrity;

        String encode() {
            StringBuilder out = new StringBuilder();
            append(out, "version", Integer.toString(RECORD_VERSION));
            append(out, "kdf", "PBKDF2-HMAC-SHA256");
            append(out, "accountId", HexCodec.encode(accountId.getBytes(StandardCharsets.UTF_8)));
            append(out, "role", role.name());
            append(out, "salt", HexCodec.encode(salt));
            append(out, "iterations", Integer.toString(iterations));
            append(out, "wrappedDek", HexCodec.encode(wrappedDek));
            append(out, "checkValue", HexCodec.encode(checkValue));
            append(out, "lastServerContactMillis", Long.toString(lastServerContactMillis));
            append(out, "consecutiveFailures", Integer.toString(consecutiveFailures));
            append(out, "lockoutUntilWallMillis", Long.toString(lockoutUntilWallMillis));
            append(out, "lockoutAnchorElapsedMillis", Long.toString(lockoutAnchorElapsedMillis));
            append(out, "lockoutDurationMillis", Long.toString(lockoutDurationMillis));
            append(out, "lastObservedWallMillis", Long.toString(lastObservedWallMillis));
            if (integrity != null) {
                append(out, "integrity", HexCodec.encode(integrity));
            }
            return out.toString();
        }

        private static void append(StringBuilder out, String key, String value) {
            out.append(key).append('=').append(value).append('\n');
        }

        static Record decode(String encoded) {
            Map<String, String> fields = new HashMap<>();
            for (String line : encoded.split("\n")) {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                fields.put(line.substring(0, eq), line.substring(eq + 1).trim());
            }
            if (!Integer.toString(RECORD_VERSION).equals(fields.get("version"))
                    || !"PBKDF2-HMAC-SHA256".equals(fields.get("kdf"))) {
                throw new IllegalArgumentException("Unsupported offline-auth record");
            }
            Record record = new Record();
            record.accountId = new String(HexCodec.decode(required(fields, "accountId")),
                    StandardCharsets.UTF_8);
            record.role = RoleCategory.valueOf(required(fields, "role"));
            record.salt = HexCodec.decode(required(fields, "salt"));
            record.iterations = Integer.parseInt(required(fields, "iterations"));
            if (record.salt.length != SALT_BYTES
                    || record.iterations < Pbkdf2Sha256.MIN_ITERATIONS
                    || record.iterations > Pbkdf2Sha256.MAX_ITERATIONS) {
                throw new IllegalArgumentException("Offline-auth KDF parameters out of range");
            }
            record.wrappedDek = HexCodec.decode(required(fields, "wrappedDek"));
            record.checkValue = HexCodec.decode(required(fields, "checkValue"));
            record.lastServerContactMillis = Long.parseLong(required(fields, "lastServerContactMillis"));
            record.consecutiveFailures = Integer.parseInt(required(fields, "consecutiveFailures"));
            record.lockoutUntilWallMillis = Long.parseLong(required(fields, "lockoutUntilWallMillis"));
            record.lockoutAnchorElapsedMillis = Long.parseLong(required(fields, "lockoutAnchorElapsedMillis"));
            record.lockoutDurationMillis = Long.parseLong(required(fields, "lockoutDurationMillis"));
            record.lastObservedWallMillis = Long.parseLong(required(fields, "lastObservedWallMillis"));
            String integrity = fields.get("integrity");
            record.integrity = integrity == null || integrity.isEmpty()
                    ? null : HexCodec.decode(integrity);
            return record;
        }

        private static String required(Map<String, String> fields, String key) {
            String value = fields.get(key);
            if (value == null || value.isEmpty()) {
                throw new IllegalArgumentException("Missing offline-auth field: " + key);
            }
            return value;
        }
    }
}
