package com.mukuyujuniorschool.portal.provisioning;

import android.content.Context;
import android.os.Build;
import com.mukuyujuniorschool.portal.BuildConfig;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.DeviceEnrolmentEntity;
import com.mukuyujuniorschool.portal.structured.OfflineAuthEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.PermissionSnapshotEntity;
import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import com.mukuyujuniorschool.portal.sync.NativeSyncFlags;
import com.mukuyujuniorschool.portal.sync.SyncEngine;
import com.mukuyujuniorschool.portal.sync.SyncManifestStore;
import com.mukuyujuniorschool.portal.sync.SyncTime;
import java.io.IOException;
import org.json.JSONObject;

/**
 * First-sync provisioning (design sections 1.3, 6): capabilities →
 * online login/enrolment → PIN setup seam → bootstrap with per-module
 * progress → delta reconciliation → integrity verification → READY.
 * READY is reached only when ReadinessVerifier passes against the
 * bootstrap manifest; any failure leaves a distinct resumable state
 * and preserves all local work. Flag-gated: OfflineSetupActivity runs
 * an enrolment attempt with in-memory enabled flags only after the
 * server capabilities handshake and the structured-database encryption
 * gate both allow it, and persists the flags only on READY.
 *
 * Secrets: the password is passed through to the login call only and
 * never stored or logged; the device token is wrapped immediately via
 * the injected TokenWrapper (A4 key material). If no wrapper is
 * available provisioning fails closed with KEY_UNAVAILABLE rather
 * than storing a plaintext token.
 */
public final class FirstSyncCoordinator {
    /** Wraps/unwraps the device token with A4-derived key material. */
    public interface TokenWrapper {
        String wrap(String deviceToken) throws Exception;
        String unwrap(String tokenCipher) throws Exception;
    }

    /** PIN enrolment seam owned by offline auth (A4). */
    public interface PinEnroller {
        boolean isEnrolled(String accountId);
        void enrol(String accountId, String role, String grantValidUntil) throws Exception;
    }

    public interface ProgressListener {
        void onStage(ProvisioningState.Stage stage, String detail);
        void onModuleProgress(String entity, int applied, int expected);
    }

    public static final class Result {
        public boolean ready;
        /** Enrolled account/role once login succeeded; null before that. */
        public String accountId;
        public String role;
        public ReadinessVerifier.ReadyReport report;
        public String failureCode;
        public String failureMessage;
        public String requestId;
        /** True when enroll-session is unavailable server-side and a
         * one-time password confirmation is the honest fallback. */
        public boolean sessionEnrolmentUnavailable;
    }

    private final MukuyuNativeDatabase db;
    private final NativeSyncFlags syncFlags;
    private final ProvisioningFlags provisioningFlags;
    private final NativeSyncClient client;
    private final SyncManifestStore manifestStore;
    private final ProvisioningState state;
    private final TokenWrapper tokenWrapper;
    private final PinEnroller pinEnroller;
    private final Context appContext;
    private final com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager authManager;
    private ProgressListener progressListener;

    public FirstSyncCoordinator(Context context, MukuyuNativeDatabase db,
                                NativeSyncFlags syncFlags,
                                ProvisioningFlags provisioningFlags,
                                NativeSyncClient client,
                                TokenWrapper tokenWrapper, PinEnroller pinEnroller) {
        this(context, db, syncFlags, provisioningFlags, client,
                tokenWrapper, pinEnroller, null);
    }

    /** Test seam: inject the auth manager readiness must verify. */
    public FirstSyncCoordinator(Context context, MukuyuNativeDatabase db,
                                NativeSyncFlags syncFlags,
                                ProvisioningFlags provisioningFlags,
                                NativeSyncClient client,
                                TokenWrapper tokenWrapper, PinEnroller pinEnroller,
                                com.mukuyujuniorschool.portal.offlineauth
                                        .OfflineAuthManager authManager) {
        this.db = db;
        this.syncFlags = syncFlags;
        this.provisioningFlags = provisioningFlags;
        this.client = client;
        this.manifestStore = new SyncManifestStore(context);
        this.state = new ProvisioningState(context);
        this.tokenWrapper = tokenWrapper;
        this.pinEnroller = pinEnroller;
        this.appContext = context.getApplicationContext();
        this.authManager = authManager != null ? authManager
                : new com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager(
                        new com.mukuyujuniorschool.portal.offlineauth
                                .SharedPreferencesOfflineAuthStorage(appContext),
                        new com.mukuyujuniorschool.portal.offlineauth
                                .KeystoreOuterWrap(),
                        new com.mukuyujuniorschool.portal.offlineauth
                                .AndroidAuthClock());
    }

    public void setProgressListener(ProgressListener listener) {
        this.progressListener = listener;
    }

    public ProvisioningState state() { return state; }

    /**
     * Run or resume first sync. Blocking; background thread only.
     * When a previous run was interrupted after login, pass the same
     * credentials again or resume with {@link #resume(String)} using a
     * token unwrapped by the caller.
     */
    public Result provision(String email, String password, String installationId,
                            String deviceName) {
        return provisionInternal(installationId, deviceName, null,
                () -> client.login(email, password, installationId, deviceName,
                        BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT));
    }

    /**
     * PIN-only first enrolment from the authenticated WebView portal
     * session cookie (no second password). When the server has no
     * enroll-session endpoint yet, the result carries
     * {@code sessionEnrolmentUnavailable} and nothing is stored, so
     * the caller can fall back to one password confirmation honestly.
     * An already-READY / enrolled device is never touched here:
     * callers route those to resume/PIN unlock first, and a session
     * for a different account than {@code expectedAccountId} is
     * refused without overwriting the enrolled account.
     */
    public Result provisionFromSession(String cookieHeader, String installationId,
                                       String deviceName, String expectedAccountId) {
        return provisionInternal(installationId, deviceName, expectedAccountId,
                () -> client.enrollSession(cookieHeader, installationId,
                        deviceName, BuildConfig.VERSION_CODE,
                        Build.VERSION.SDK_INT));
    }

    private interface LoginCall {
        NativeSyncClient.LoginResult run() throws Exception;
    }

    private Result provisionInternal(String installationId, String deviceName,
                                     String expectedAccountId, LoginCall loginCall) {
        Result result = new Result();
        if (!provisioningFlags.firstSyncEnabled() || !syncFlags.engineEnabled()) {
            result.failureCode = "DISABLED";
            result.failureMessage = "Offline setup is not enabled yet.";
            return result;
        }
        try {
            transition(ProvisioningState.Stage.CAPABILITIES, null, null,
                    "Checking the school system…");
            NativeSyncClient.Capabilities capabilities = client.capabilities();
            if (!capabilities.featureNativeAuth
                    || !OfflineSetupPolicy.anyEnrolmentOpen(capabilities.enrolment)) {
                // Fail before collecting a device token server-side.
                return fail(result, "SYNC_DISABLED",
                        OfflineSetupPolicy.failureMessageForCode(
                                "SYNC_DISABLED", null, 0));
            }
            if (!capabilities.featureBootstrap || !capabilities.featurePull) {
                return fail(result, "SYNC_DISABLED",
                        OfflineSetupPolicy.failureMessageForCode(
                                "SYNC_DISABLED", null, 0));
            }
            transition(ProvisioningState.Stage.LOGIN, null, null, "Signing in…");
            NativeSyncClient.LoginResult login = loginCall.run();
            String accountId = login.actor == null ? null
                    : optString(login.actor, "id");
            String role = login.actor == null ? null
                    : optString(login.actor, "role");
            if (accountId == null || login.deviceToken == null) {
                return fail(result, "INTERNAL",
                        "Sign-in did not return an account. Please try again.");
            }
            if (expectedAccountId != null
                    && !expectedAccountId.equals(accountId)) {
                try {
                    client.logout(login.deviceToken);
                } catch (Exception ignored) {
                    // Best effort; token never stored.
                }
                return fail(result, "ACCOUNT_MISMATCH",
                        "The signed-in account changed. Offline records on "
                                + "this phone were kept as they were.");
            }
            if (!capabilities.enrolmentOpenFor(role)) {
                // Do not keep a live device token for a closed enrolment.
                try {
                    client.logout(login.deviceToken);
                } catch (Exception ignored) {
                    // Best effort; the token is never stored on this device.
                }
                return fail(result, "ENROLMENT_CLOSED_FOR_ROLE",
                        OfflineSetupPolicy.failureMessageForCode(
                                "ENROLMENT_CLOSED_FOR_ROLE", null, 0));
            }
            result.accountId = accountId;
            result.role = role;
            storeEnrolment(login, accountId, role);
            return continueAfterLogin(result, accountId, role,
                    login.deviceToken, grantValidUntil(login));
        } catch (NativeSyncClient.ApiException e) {
            result.requestId = e.requestId;
            result.sessionEnrolmentUnavailable =
                    NativeSyncClient.isEnrollSessionUnavailable(e);
            // Distinct honest message per code (test-accounts-only,
            // invalid credentials, rate limit, ...); never surface a
            // generic server string that masks the real reason.
            return fail(result, e.code, OfflineSetupPolicy.failureMessageFor(e));
        } catch (IOException e) {
            return fail(result, "NETWORK",
                    OfflineSetupPolicy.failureMessageForCode("NETWORK", null, 0));
        } catch (Exception e) {
            return fail(result, "KEY_UNAVAILABLE",
                    "This device could not secure offline access. Nothing was erased.");
        }
    }

    /** Resume an interrupted first sync with an already-unwrapped token. */
    public Result resume(String deviceToken) {
        Result result = new Result();
        if (!provisioningFlags.firstSyncEnabled() || !syncFlags.engineEnabled()) {
            result.failureCode = "DISABLED";
            result.failureMessage = "Offline setup is not enabled yet.";
            return result;
        }
        if (state.accountId == null || deviceToken == null) {
            return fail(result, "NOT_ENROLLED",
                    "Offline setup has not started on this device.");
        }
        DeviceEnrolmentEntity enrolment = db.syncDao().deviceEnrolment(state.accountId);
        String grant = enrolment == null ? null : enrolment.grantValidUntil;
        result.accountId = state.accountId;
        result.role = state.role;
        return continueAfterLogin(result, state.accountId, state.role, deviceToken, grant);
    }

    private Result continueAfterLogin(Result result, String accountId, String role,
                                      String deviceToken, String grantValidUntil) {
        try {
            if (pinEnroller != null && !pinEnroller.isEnrolled(accountId)) {
                transition(ProvisioningState.Stage.PIN_SETUP, accountId, role,
                        "Setting up your offline PIN…");
                pinEnroller.enrol(accountId, role, grantValidUntil);
            }
            if (pinEnroller != null) {
                ensureOfflineAuthMarker(accountId, grantValidUntil);
            }
            transition(ProvisioningState.Stage.BOOTSTRAP, accountId, role,
                    "Downloading your offline records…");
            SyncEngine engine = new SyncEngine(db, accountId, "", syncFlags, client,
                    manifestStore);
            engine.setProgressListener((stage, applied, expected) -> {
                if (progressListener != null) {
                    progressListener.onModuleProgress(stage, applied, expected);
                }
            });
            ReadinessVerifier verifier = new ReadinessVerifier(db, manifestStore,
                    authManager);
            // At most one repair pass: when verification finds record
            // types locally short of the manifest (PARTIAL_SCOPE),
            // the engine's self-heal resets the download and the
            // second sync re-bootstraps safely (records, pending work
            // and PIN kept) instead of leaving Check again looping on
            // the same incomplete state. A second PARTIAL_SCOPE is
            // reported honestly with the missing types named.
            for (int attempt = 0; attempt < 2; attempt++) {
                SyncEngine.SyncOutcome outcome = engine.syncNow(deviceToken);
                boolean workOutstandingOnly = outcome.ran
                        && !outcome.authRequired
                        && "WORK_OUTSTANDING".equals(outcome.errorCode);
                if (outcome.ran && !outcome.authRequired
                        && (outcome.errorCode == null
                                || workOutstandingOnly)) {
                    // Authenticated sync renews the PIN authorisation
                    // window (account-scoped, integrity-checked).
                    authManager.recordServerContact(accountId,
                            System.currentTimeMillis(),
                            com.mukuyujuniorschool.portal.offlineauth
                                    .RoleCategory.fromRoleName(role));
                }
                // Pending offline work is not unreadiness: bootstrap/
                // pull/checkpoint succeeded and the queued change is
                // preserved (push may be disabled/unavailable). Verify
                // readiness (and repair PARTIAL_SCOPE) instead of
                // failing provisioning with WORK_OUTSTANDING.
                if (outcome.errorCode != null && !workOutstandingOnly) {
                    String message = OfflineSetupPolicy.hasDistinctFailureMessage(
                            outcome.errorCode)
                            ? OfflineSetupPolicy.failureMessageForCode(
                                    outcome.errorCode, outcome.errorMessage, 0)
                            : outcome.errorMessage;
                    return fail(result, outcome.errorCode, message);
                }
                transition(ProvisioningState.Stage.VERIFY, accountId, role,
                        "Checking offline records…");
                ReadinessVerifier.ReadyReport report =
                        verifier.verify(accountId, -1, System.currentTimeMillis());
                result.report = report;
                if (report.isReady()) {
                    transition(ProvisioningState.Stage.READY, accountId, role,
                            report.banner());
                    result.ready = true;
                    return result;
                }
                if (report.state != ReadinessVerifier.ReadyState.PARTIAL_SCOPE
                        || attempt == 1) {
                    return fail(result, report.state.name(), report.detail());
                }
                transition(ProvisioningState.Stage.BOOTSTRAP, accountId, role,
                        "Repairing your offline records…");
            }
            return fail(result, "INTERNAL",
                    "Offline setup did not finish. It can resume; nothing was erased.");
        } catch (Exception e) {
            return fail(result, "INTERNAL",
                    "Offline setup did not finish. It can resume; nothing was erased.");
        }
    }

    /**
     * ReadinessVerifier checks the structured offline_auth row, but
     * the production PIN record lives in OfflineAuthManager storage;
     * nothing wrote the row, so READY was unreachable in production
     * even after a perfect download. Record the enrolment marker
     * (a label, never key material) once the PIN enroller confirms
     * enrolment. This also self-heals devices PIN-enrolled by older
     * builds when they resume.
     */
    private void ensureOfflineAuthMarker(String accountId, String grantValidUntil) {
        OfflineAuthEntity existing = db.syncDao().offlineAuth(accountId);
        if (existing != null && existing.wrappedKey != null) return;
        OfflineAuthEntity auth = new OfflineAuthEntity();
        auth.id = "auth:" + accountId;
        auth.accountId = accountId;
        auth.wrappedKey = "offline-auth-manager-v1";
        auth.grantValidUntil = grantValidUntil;
        auth.enrolledAt = SyncTime.nowIso();
        db.syncDao().upsertOfflineAuth(auth);
    }

    private void storeEnrolment(NativeSyncClient.LoginResult login, String accountId,
                                String role) throws Exception {
        if (tokenWrapper == null) {
            throw new IllegalStateException("No token wrapper available.");
        }
        if (login.deviceId == null || login.deviceId.trim().isEmpty()) {
            throw new IllegalStateException("Server returned no device identifier.");
        }
        String tokenCipher = tokenWrapper.wrap(login.deviceToken);
        DeviceEnrolmentEntity enrolment = new DeviceEnrolmentEntity();
        enrolment.id = "enrolment:" + accountId;
        enrolment.accountId = accountId;
        enrolment.schoolId = login.schoolId == null ? "" : login.schoolId;
        enrolment.deviceId = login.deviceId;
        enrolment.tokenCipher = tokenCipher;
        enrolment.tokenExpiresAt = login.tokenExpiresAt;
        enrolment.grantId = login.offlineGrant == null ? null
                : optString(login.offlineGrant, "grantId");
        enrolment.grantValidUntil = grantValidUntil(login);
        enrolment.enrolledAt = SyncTime.nowIso();
        enrolment.revokedAt = null;
        db.syncDao().upsertDeviceEnrolment(enrolment);
        // Single active account per device: enrolling this account
        // revokes every other account's enrolment, so background
        // sync can never pick a previous account's token/outbox.
        // Their structured rows and queued work are preserved, just
        // not synced until that account re-enrols.
        db.getOpenHelper().getWritableDatabase().execSQL(
                "UPDATE device_enrolment SET revoked_at = ?"
                        + " WHERE account_id <> ?"
                        + " AND revoked_at IS NULL",
                new Object[]{SyncTime.nowIso(), accountId});

        AccountProfileEntity profile = new AccountProfileEntity();
        profile.id = accountId;
        profile.accountId = accountId;
        profile.schoolId = login.schoolId == null ? "" : login.schoolId;
        profile.fullName = login.actor == null ? ""
                : valueOrEmpty(optString(login.actor, "fullName"));
        profile.role = role == null ? "" : role;
        profile.email = login.actor == null ? null
                : optString(login.actor, "email");
        profile.learnerId = login.actor == null ? null
                : optString(login.actor, "learnerId");
        profile.isDeputy = login.actor != null
                && login.actor.optBoolean("isDeputy", false);
        profile.syncState = "clean";
        profile.lastSyncedAt = SyncTime.nowIso();
        db.accountDao().upsertAccountProfile(profile);

        PermissionSnapshotEntity snapshot = new PermissionSnapshotEntity();
        snapshot.id = "permissions:" + accountId;
        snapshot.accountId = accountId;
        snapshot.schoolId = login.schoolId == null ? "" : login.schoolId;
        snapshot.capabilitiesJson =
                login.capabilities == null ? "{}" : login.capabilities.toString();
        snapshot.dataScopeVersion = valueOrEmpty(login.dataScopeVersion);
        snapshot.capabilityVersion = valueOrEmpty(login.capabilityVersion);
        snapshot.capturedAt = SyncTime.nowIso();
        snapshot.expiresAt = grantValidUntil(login);
        snapshot.syncState = "clean";
        snapshot.lastSyncedAt = SyncTime.nowIso();
        db.accountDao().upsertPermissionSnapshot(snapshot);
    }

    private static String grantValidUntil(NativeSyncClient.LoginResult login) {
        JSONObject grant = login.offlineGrant;
        return grant == null ? null : optString(grant, "validUntil");
    }

    /** Null-safe string field: missing, JSON null or empty becomes null. */
    private static String optString(JSONObject object, String key) {
        if (object == null || object.isNull(key)) return null;
        String value = object.optString(key, null);
        return value == null || value.isEmpty() ? null : value;
    }

    private static String valueOrEmpty(String value) {
        return value == null ? "" : value;
    }

    private void transition(ProvisioningState.Stage stage, String accountId, String role,
                            String detail) {
        state.transition(stage, accountId, role);
        if (progressListener != null) progressListener.onStage(stage, detail);
    }

    private Result fail(Result result, String code, String message) {
        state.fail(code, message);
        result.failureCode = code;
        result.failureMessage = message;
        result.ready = false;
        return result;
    }
}
