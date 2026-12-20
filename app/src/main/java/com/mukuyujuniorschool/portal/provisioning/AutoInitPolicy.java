package com.mukuyujuniorschool.portal.provisioning;

/**
 * Automatic offline initialisation decision (rebuild tranche A).
 *
 * <p>Defect this closes: after a WebView online login the portal only
 * handed the app a legacy workspace snapshot + legacy sync token
 * (MainActivity bridge {@code cacheWorkspaceSnapshot} /
 * {@code saveOfflineSyncToken}). Nothing started native structured
 * enrolment, so the user had to find and tap "Offline", then sign in
 * a second time and choose a PIN before any bootstrap download ran.
 *
 * <p>Now a successful trusted workspace handoff (proof of an online
 * login for {@code detectedAccountId}) is the trigger, and this pure
 * policy decides what happens with no manual tap:
 * <ul>
 *   <li>READY for the same account: nothing to set up; background
 *       sync is scheduled by the caller. No PIN/password prompt.</li>
 *   <li>Enrolled but bootstrap unfinished for the same account:
 *       resume automatically with the stored device token. No
 *       password, no PIN prompt (PIN was set at enrolment).</li>
 *   <li>Never enrolled (or failed before enrolment): open setup
 *       automatically. A PIN must be chosen once (it wraps the
 *       database key for offline unlock; it cannot be derived from
 *       the portal password), and the password is needed once
 *       because the native device token is issued only by
 *       {@code POST /api/native/v1/auth/login} — the WebView session
 *       cookie cannot be exchanged for one (no session-enrol
 *       endpoint exists server-side). If the server later adds a
 *       cookie-authenticated enrol endpoint, this branch becomes
 *       PIN-only; the trigger and resume paths do not change.</li>
 *   <li>A different account is enrolled/READY on this device: do
 *       nothing. Single active account per device; existing READY
 *       data, PIN and outbox are preserved untouched.</li>
 *   <li>Offline: do nothing; enrolment/bootstrap need the network.
 *       The next online login re-triggers.</li>
 * </ul>
 * Pure logic, no Android types, unit-tested directly.
 */
public final class AutoInitPolicy {
    public enum Action {
        /** READY, same account: schedule sync only, show nothing. */
        ALREADY_READY,
        /** Same account enrolled, download unfinished: auto-resume. */
        RESUME_BOOTSTRAP,
        /** Not enrolled: open setup automatically (PIN + password once). */
        OPEN_SETUP,
        /** Another account owns this device: preserve it, do nothing. */
        ACCOUNT_MISMATCH,
        /** No network or no detected login: wait for next online login. */
        WAIT
    }

    private AutoInitPolicy() { }

    public static Action decide(ProvisioningState.Stage stage,
                                String enrolledAccountId,
                                String detectedAccountId,
                                boolean online) {
        if (detectedAccountId == null || detectedAccountId.trim().isEmpty()) {
            return Action.WAIT;
        }
        if (!online) return Action.WAIT;
        boolean sameAccount = enrolledAccountId != null
                && enrolledAccountId.equals(detectedAccountId);
        if (enrolledAccountId != null && !sameAccount
                && stage != ProvisioningState.Stage.NOT_STARTED) {
            // A previous enrolment (any stage past NOT_STARTED, incl.
            // READY/FAILED with an account) owns the local database.
            return Action.ACCOUNT_MISMATCH;
        }
        if (stage == ProvisioningState.Stage.READY && sameAccount) {
            return Action.ALREADY_READY;
        }
        if (sameAccount && (stage == ProvisioningState.Stage.BOOTSTRAP
                || stage == ProvisioningState.Stage.DELTA
                || stage == ProvisioningState.Stage.VERIFY
                || stage == ProvisioningState.Stage.FAILED
                || stage == ProvisioningState.Stage.PIN_SETUP)) {
            return Action.RESUME_BOOTSTRAP;
        }
        // NOT_STARTED, CAPABILITIES/LOGIN without a stored enrolment,
        // or FAILED before any account was recorded.
        return Action.OPEN_SETUP;
    }

    /**
     * True when the action needs the user to type anything. Only the
     * first-ever enrolment does (PIN choice + password once, see
     * class doc); READY and resume are fully automatic.
     */
    public static boolean needsUserInput(Action action) {
        return action == Action.OPEN_SETUP;
    }
}
