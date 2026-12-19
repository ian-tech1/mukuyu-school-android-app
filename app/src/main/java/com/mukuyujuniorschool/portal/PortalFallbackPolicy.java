package com.mukuyujuniorschool.portal;

/**
 * Pure decision logic for a main-frame portal load failure in
 * MainActivity (network error, HTTP error or SSL error). Kept free of
 * Android types so the routing is unit-tested directly.
 *
 * <p>Why this exists: the portal is a PWA. When its service worker
 * cannot reach the network it can serve its own offline page inside
 * the WebView while Android still reports a validated connection
 * (for example when a VPN routes traffic somewhere the portal is
 * unreachable from). Leaving that dead page on screen, under an
 * "Online" header, tells the user nothing. Instead:
 * <ol>
 *   <li>if the network is validated and this load has not been
 *       retried yet, retry the portal once (transient failures and
 *       service-worker hiccups often clear);</li>
 *   <li>otherwise, if this device already has native offline records
 *       (verified READY enrolment) or a legacy validated workspace,
 *       open the native offline surface instead of the dead page;</li>
 *   <li>otherwise show the native panel with an honest message and
 *       retry / offline-setup actions.</li>
 * </ol>
 * SSL failures never retry automatically: the connection could not be
 * verified, so the app goes straight to the offline surface/panel.
 */
public final class PortalFallbackPolicy {
    public enum Action {
        /** Reload the portal once; the network claims to be up. */
        RETRY_ONCE,
        /** Open native offline (READY shell/setup or legacy workspace). */
        OPEN_NATIVE_OFFLINE,
        /** Show the native honest panel with retry + offline setup. */
        SHOW_PANEL
    }

    private PortalFallbackPolicy() { }

    public static Action decide(boolean alreadyRetried,
                                boolean networkValidated,
                                boolean enrolledReady,
                                boolean hasLegacyWorkspace,
                                boolean retryAllowed) {
        if (retryAllowed && networkValidated && !alreadyRetried) {
            return Action.RETRY_ONCE;
        }
        if (enrolledReady || hasLegacyWorkspace) {
            return Action.OPEN_NATIVE_OFFLINE;
        }
        return Action.SHOW_PANEL;
    }

    /**
     * Honest panel message. Names the VPN possibility explicitly when
     * Android reports a validated connection but the portal still
     * cannot be reached, because that combination is otherwise
     * baffling ("Online" header, offline page).
     */
    public static String unreachableMessage(boolean networkValidated,
                                            boolean enrolledReady) {
        if (networkValidated) {
            return "Your phone reports an internet connection, but the "
                    + "school portal could not be reached. If a VPN is on, "
                    + "try turning it off and tap Try again \\u2014 a VPN can "
                    + "make the portal unreachable while other apps still "
                    + "work. "
                    + (enrolledReady
                            ? "Your offline records on this phone are ready: "
                                    + "tap Open offline app to use them."
                            : "Offline mode is not set up on this phone yet: "
                                    + "once the portal loads, tap Offline to "
                                    + "set it up. Nothing on this device was "
                                    + "erased.");
        }
        return "You are offline and the school portal could not be "
                + "reached. "
                + (enrolledReady
                        ? "Your offline records on this phone are ready: tap "
                                + "Open offline app to use them without "
                                + "internet."
                        : "Offline mode is not set up on this phone yet, so "
                                + "there are no downloaded records to open. "
                                + "Connect to the internet, then tap Try "
                                + "again; once the portal loads, tap Offline "
                                + "to set up offline mode. Nothing on this "
                                + "device was erased.");
    }

    public static String httpErrorMessage(int status, boolean networkValidated,
                                          boolean enrolledReady) {
        String base = status >= 500
                ? "The school portal is temporarily unavailable (HTTP "
                        + status + "). Please retry shortly."
                : "The school portal returned an error (HTTP " + status
                        + "). Check the address or your access, then retry.";
        if (enrolledReady) {
            base += " Your offline records on this phone are ready: tap "
                    + "Open offline app to use them.";
        } else if (networkValidated) {
            base += " If a VPN is on, try turning it off and tap Try again.";
        }
        return base;
    }

    public static String sslErrorMessage(boolean enrolledReady) {
        return "A secure HTTPS connection to the school portal could not "
                + "be verified, so the app stopped this connection. "
                + (enrolledReady
                        ? "Your offline records on this phone are ready: tap "
                                + "Open offline app to use them."
                        : "Check the date/time on this phone and try again on "
                                + "a trusted connection. Nothing on this "
                                + "device was erased.");
    }
}
