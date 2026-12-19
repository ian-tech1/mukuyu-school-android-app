package com.mukuyujuniorschool.portal.provisioning;

import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import java.util.Map;

/**
 * Pure decision logic for the visible offline-setup entry point
 * (OfflineSetupActivity). Kept free of Android types so the gating is
 * unit-tested directly.
 *
 * <p>Two independent gates must both allow enrolment before any
 * credential is collected or any record is downloaded:
 * <ol>
 *   <li>the server capabilities handshake (native auth on and
 *       enrolment open for at least one role), and</li>
 *   <li>the structured-database encryption gate
 *       ({@code StructuredDbEncryptionGate}); real accounts are never
 *       enrolled onto a plaintext structured database.</li>
 * </ol>
 * When either gate is closed the status is shown plainly; the app
 * never reports offline mode as ready and never enables the sync
 * engine/push flags. Those flags are enabled only after a verified
 * READY first sync (see {@link #enableFlagsAfterEnrolment(boolean)}).
 */
public final class OfflineSetupPolicy {
    public enum Decision {
        /** Server open and encryption gate passed: collect sign-in + PIN. */
        READY_TO_ENROL,
        /** Server capabilities say native offline enrolment is closed. */
        SERVER_GATE_CLOSED,
        /** Server open, but real-account enrolment is blocked locally. */
        ENCRYPTION_GATE_BLOCKED
    }

    private OfflineSetupPolicy() { }

    public static Decision decide(NativeSyncClient.Capabilities capabilities,
                                  boolean encryptionGateAllowsRealAccounts) {
        if (capabilities == null || !capabilities.featureNativeAuth
                || !anyEnrolmentOpen(capabilities.enrolment)) {
            return Decision.SERVER_GATE_CLOSED;
        }
        if (!encryptionGateAllowsRealAccounts) {
            return Decision.ENCRYPTION_GATE_BLOCKED;
        }
        return Decision.READY_TO_ENROL;
    }

    /** True when the server advertises enrolment open for any role. */
    public static boolean anyEnrolmentOpen(Map<String, Boolean> enrolment) {
        if (enrolment == null) return false;
        for (Boolean open : enrolment.values()) {
            if (open != null && open) return true;
        }
        return false;
    }

    public static String titleFor(Decision decision) {
        switch (decision) {
            case READY_TO_ENROL:
                return "Set up offline mode";
            case ENCRYPTION_GATE_BLOCKED:
                return "Offline setup cannot enrol this device yet";
            case SERVER_GATE_CLOSED:
            default:
                return "Offline sync not enabled by school admin yet";
        }
    }

    /**
     * Plain-language status: what is missing and what is needed next.
     * {@code encryptionBlockingReason} is the gate's own explanation and
     * is only used for {@link Decision#ENCRYPTION_GATE_BLOCKED}.
     */
    public static String messageFor(Decision decision, String encryptionBlockingReason) {
        switch (decision) {
            case READY_TO_ENROL:
                return "The school system has opened offline enrolment. Sign in "
                        + "once and choose an offline PIN; your records then "
                        + "download to this phone for use without internet.";
            case ENCRYPTION_GATE_BLOCKED:
                return "The school system has opened offline enrolment, but this "
                        + "app cannot enrol real accounts yet: "
                        + (encryptionBlockingReason == null
                                ? "the offline database encryption decision is still pending."
                                : encryptionBlockingReason)
                        + " No records have been downloaded and nothing was erased. "
                        + "Keep using the portal online until the school admin "
                        + "confirms the encryption decision is complete, then "
                        + "open Offline setup again.";
            case SERVER_GATE_CLOSED:
            default:
                return "Offline sync not enabled by school admin yet. The school "
                        + "system has not opened native offline enrolment for "
                        + "your role, so this phone cannot download records for "
                        + "offline use yet. What is needed: the school admin "
                        + "enables offline enrolment on the server, then you open "
                        + "Offline setup again while online and sign in once. "
                        + "Until then, keep using the portal online; nothing on "
                        + "this device was erased.";
        }
    }

    /**
     * Banner shown above the offline sign-in form. When the server
     * restricts enrolment to designated test accounts this must say so
     * before any credential is typed, so a real-account user is not
     * misled into thinking their email/password is wrong.
     */
    public static String signInBanner(NativeSyncClient.Capabilities capabilities) {
        return signInBanner(capabilities != null
                && capabilities.enrolmentTestAccountsOnly);
    }

    public static String signInBanner(boolean enrolmentTestAccountsOnly) {
        if (enrolmentTestAccountsOnly) {
            return "Test accounts only: only designated test accounts can "
                    + "enrol in offline mode right now. If this is a real "
                    + "account, it will be refused here even with the correct "
                    + "password. The school admin must untick 'Test accounts "
                    + "only' in portal Settings \u2192 Offline sync, then open "
                    + "Offline setup again. Designated test accounts: sign in "
                    + "with the same email and password as the portal and "
                    + "choose an offline PIN.";
        }
        return messageFor(Decision.READY_TO_ENROL, null);
    }

    /** True for failure codes with a distinct, honest user message. */
    public static boolean hasDistinctFailureMessage(String code) {
        if (code == null) return false;
        switch (code) {
            case "INVALID_CREDENTIALS":
            case "ENROLMENT_TEST_ACCOUNTS_ONLY":
            case "ENROLMENT_CLOSED_FOR_ROLE":
            case "RATE_LIMITED":
            case "PASSWORD_CHANGE_REQUIRED":
            case "SYNC_DISABLED":
            case "UPGRADE_REQUIRED":
            case "NETWORK":
                return true;
            default:
                return false;
        }
    }

    public static String failureMessageFor(NativeSyncClient.ApiException failure) {
        if (failure == null) return failureMessageForCode(null, null, 0);
        return failureMessageForCode(failure.code, failure.getMessage(),
                failure.retryAfterSeconds);
    }

    /**
     * Distinct plain-language message per failure code. The server
     * message is only used for codes without a distinct mapping, so a
     * generic server string can never mask the real reason (for
     * example a test-accounts-only refusal reading as a wrong
     * password).
     */
    public static String failureMessageForCode(String code, String serverMessage,
                                               long retryAfterSeconds) {
        if (code == null) code = "";
        switch (code) {
            case "INVALID_CREDENTIALS":
                return "Email or password is not correct. Use the same email "
                        + "and password as the portal. Check caps lock and "
                        + "autocorrect, and make sure there are no extra spaces. "
                        + "If your password was changed recently, use the new "
                        + "password. Nothing was downloaded or erased.";
            case "ENROLMENT_TEST_ACCOUNTS_ONLY":
                return "This account cannot enrol yet: offline enrolment is "
                        + "set to test accounts only, so only designated test "
                        + "accounts can enrol right now. This is not a wrong "
                        + "password. The school admin must untick 'Test "
                        + "accounts only' in portal Settings \u2192 Offline "
                        + "sync, then open Offline setup again and sign in. "
                        + "Nothing was downloaded or erased.";
            case "ENROLMENT_CLOSED_FOR_ROLE":
                return "Offline sync is not enabled by the school admin yet "
                        + "for your role. Ask the school admin to enable "
                        + "offline enrolment for your role in portal Settings "
                        + "\u2192 Offline sync, then open Offline setup again "
                        + "while online. Nothing was downloaded or erased.";
            case "RATE_LIMITED":
                return "Too many sign-in attempts. Please wait "
                        + waitText(retryAfterSeconds)
                        + " before trying again; repeated attempts can extend "
                        + "the wait. Nothing was downloaded or erased.";
            case "PASSWORD_CHANGE_REQUIRED":
                return "Your password must be changed before offline setup "
                        + "can continue. Sign in to the portal, change your "
                        + "password there, then open Offline setup again and "
                        + "sign in with the new password. Nothing was "
                        + "downloaded or erased.";
            case "SYNC_DISABLED":
                return "Offline sync is not enabled by the school admin yet. "
                        + "The school admin must enable offline enrolment in "
                        + "portal Settings \u2192 Offline sync, then open "
                        + "Offline setup again while online. Nothing was "
                        + "downloaded or erased.";
            case "UPGRADE_REQUIRED":
                return "This app version is too old for offline sync. Update "
                        + "the app using the Updates button, then open Offline "
                        + "setup again. Nothing was downloaded or erased.";
            case "NETWORK":
                return "No connection to the school system. Offline setup "
                        + "needs an internet connection for the first download. "
                        + "Check your connection (if a VPN is on, try turning "
                        + "it off, as it can block the school portal), then try "
                        + "again. Nothing on this device was erased.";
            default:
                if (serverMessage != null && !serverMessage.trim().isEmpty()) {
                    return serverMessage;
                }
                return "Offline setup did not finish. It can resume; nothing "
                        + "was erased. Please try again while online.";
        }
    }

    private static String waitText(long retryAfterSeconds) {
        if (retryAfterSeconds <= 0) return "a few minutes";
        if (retryAfterSeconds < 60) {
            return retryAfterSeconds + (retryAfterSeconds == 1
                    ? " second" : " seconds");
        }
        long minutes = (retryAfterSeconds + 59) / 60;
        return "about " + minutes + (minutes == 1 ? " minute" : " minutes");
    }

    /**
     * Engine/push/shell/provisioning flags may be persisted as enabled
     * only after first sync verified READY — never before enrolment,
     * never on a failed or partial setup.
     */
    public static boolean enableFlagsAfterEnrolment(boolean firstSyncReady) {
        return firstSyncReady;
    }
}
