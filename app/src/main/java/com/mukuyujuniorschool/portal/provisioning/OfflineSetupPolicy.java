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
     * Engine/push/shell/provisioning flags may be persisted as enabled
     * only after first sync verified READY — never before enrolment,
     * never on a failed or partial setup.
     */
    public static boolean enableFlagsAfterEnrolment(boolean firstSyncReady) {
        return firstSyncReady;
    }
}
