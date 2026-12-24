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
 *   <li>otherwise, if this device has verified READY enrolment, route
 *       to the PIN/session gate instead of the dead page. A legacy
 *       cached workspace NEVER auto-opens: it is reachable only by an
 *       explicit panel tap plus the device credential, on any network;</li>
 *   <li>otherwise show the native panel with an honest message and
 *       retry / offline-setup actions.</li>
 * </ol>
 * SSL and HTTP 401/403 failures never retry and never auto-open any
 * offline surface: the connection/account could not be verified, so
 * the honest panel is shown and the user chooses.
 */
public final class PortalFallbackPolicy {
    public enum Action {
        /** Reload the portal once; the network claims to be up. */
        RETRY_ONCE,
        /** Open the READY PIN/session gate (never the legacy workspace). */
        OPEN_NATIVE_OFFLINE,
        /** Show the native honest panel with retry + offline setup. */
        SHOW_PANEL
    }

    /** Why the main frame failed; auth/SSL kinds are panel-only. */
    public enum FailureKind {
        NETWORK,
        HTTP_OTHER,
        /** HTTP 401/403: sign-in/access problem, never auto-open. */
        HTTP_AUTH,
        /** HTTP 4xx client error (404/410/...): retrying the same
         *  address cannot fix it and auto-opening offline records
         *  over a wrong/removed page is wrong; panel only. 408
         *  (timeout) and 429 (rate limit) stay retryable. */
        HTTP_CLIENT,
        /** Certificate could not be verified, never auto-open/retry. */
        SSL
    }

    public static FailureKind kindForHttpStatus(int status) {
        if (status == 401 || status == 403) {
            return FailureKind.HTTP_AUTH;
        }
        if (status >= 400 && status < 500
                && status != 408 && status != 429) {
            return FailureKind.HTTP_CLIENT;
        }
        return FailureKind.HTTP_OTHER;
    }

    /** What an SSL error should do; the handler is always cancelled. */
    public enum SslAction {
        /** Popup: close it and tell the user; main page stays. */
        CLOSE_POPUP_WITH_MESSAGE,
        /** Subresource: cancel that load, stay on the page. */
        STAY_ON_PAGE,
        /** Main frame: honest panel (host+cause de-duplicated). */
        SHOW_MAIN_PANEL,
        /** Same host+cause already shown: stay silent. */
        SUPPRESS_DUPLICATE
    }

    public static SslAction sslAction(boolean popup, boolean mainFrame,
                                      String failureKey,
                                      String lastShownKey) {
        if (popup) return SslAction.CLOSE_POPUP_WITH_MESSAGE;
        if (!mainFrame) return SslAction.STAY_ON_PAGE;
        if (failureKey != null && failureKey.equals(lastShownKey)) {
            return SslAction.SUPPRESS_DUPLICATE;
        }
        return SslAction.SHOW_MAIN_PANEL;
    }

    /** De-dupe key for a main-frame SSL panel: host + primary cause. */
    public static String sslFailureKey(String url, int primaryError) {
        String host = PortalRoutePolicy.hostOfTrustedUrl(url);
        return (host == null ? "unknown-host" : host) + "|" + primaryError;
    }

    private PortalFallbackPolicy() { }

    public static Action decide(boolean alreadyRetried,
                                boolean networkValidated,
                                boolean enrolledReady,
                                boolean hasLegacyWorkspace,
                                boolean retryAllowed) {
        return decide(retryAllowed ? FailureKind.NETWORK : FailureKind.SSL,
                alreadyRetried, networkValidated, enrolledReady,
                hasLegacyWorkspace);
    }

    /**
     * Failure-kind-aware routing. {@code hasLegacyWorkspace} is kept
     * for the panel copy only: a legacy workspace never auto-opens,
     * whatever the failure or network state.
     */
    public static Action decide(FailureKind kind,
                                boolean alreadyRetried,
                                boolean networkValidated,
                                boolean enrolledReady,
                                boolean hasLegacyWorkspace) {
        if (kind == FailureKind.HTTP_AUTH || kind == FailureKind.HTTP_CLIENT
                || kind == FailureKind.SSL) {
            return Action.SHOW_PANEL;
        }
        if (networkValidated && !alreadyRetried) {
            return Action.RETRY_ONCE;
        }
        if (enrolledReady) {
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
