package com.mukuyujuniorschool.portal;

import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Pure route/host policy for "Open in school portal" and portal Retry.
 *
 * <p>Web contract (mukuyujs {@code src/routes/portal.tsx}): the portal is
 * a single route, {@code /portal?view=<key>}; {@code validateSearch}
 * defaults a missing/non-string view to {@code "home"}, and the page
 * falls back to the first role-visible view when the requested view is
 * not visible for the signed-in role. There are no per-tab paths and no
 * {@code tab} parameter, so a native route key must be translated to
 * that query form, never interpolated into a path.
 *
 * <p>Route keys arrive through an intent extra on an exported activity,
 * so they are untrusted input: only the allowlisted web views below are
 * ever placed in a URL. Anything else yields {@code null} and the
 * caller keeps its existing default instead of navigating somewhere
 * attacker-chosen.
 *
 * <p>Host preservation: the same portal answers on both trusted hosts
 * (see {@link PortalOriginPolicy}) but cookies/local storage are
 * per-host, so switching host silently loses the session -- and with it
 * the requested view, because an unauthenticated {@code /portal} load
 * bounces to sign-in and sign-in navigates to a fixed home/results
 * view. Every URL built here therefore stays on the host of the first
 * trusted hint (current page, then last trusted page, then a persisted
 * host) and only falls back to the canonical primary host when no
 * trusted hint exists. All URLs are https on a trusted host with no
 * user-info or non-default port; this policy never weakens origin or
 * SSL checks (the WebView SSL handler still cancels on error).
 */
public final class PortalRoutePolicy {
    /**
     * Intent extra NativeShellActivity already sends to MainActivity
     * ({@code NativeShellActivity.EXTRA_PORTAL_ROUTE}); kept identical
     * so the shell needs no change.
     */
    public static final String EXTRA_PORTAL_ROUTE = "shell_route_key";

    /** Web views the portal actually renders (portal.tsx LABELS). */
    private static final Set<String> WEB_VIEWS = new HashSet<>(Arrays.asList(
            "home", "results", "textbooks", "learners", "marks",
            "timetable", "services", "parent-feedback", "notifications",
            "newsletters", "documents", "analysis", "reports",
            "marklists", "students-progress", "staff", "mail",
            "settings"));

    private PortalRoutePolicy() { }

    /**
     * Web {@code view} for a native route key, or {@code null} when the
     * key is unknown/untrusted and must not be navigated to.
     *
     * <p>Native-only sections that live inside School Services on the
     * web (attendance, homework, events, meetings) map to
     * {@code services}; native-only shell surfaces with no web
     * counterpart (sync centre, conflicts, first-sync/offline setup,
     * More) map to {@code home}, which is what "Open school portal"
     * from those screens means.
     */
    public static String webViewForRoute(String routeKey) {
        if (routeKey == null) return null;
        String route = routeKey.trim().toLowerCase(Locale.ROOT);
        if (WEB_VIEWS.contains(route)) return route;
        if ("attendance".equals(route) || "homework".equals(route)
                || "events".equals(route) || "meetings".equals(route)) {
            return "services";
        }
        if ("sync-centre".equals(route) || "conflicts".equals(route)
                || "first-sync".equals(route) || "more".equals(route)) {
            return "home";
        }
        return null;
    }

    /** Host of a trusted portal URL, else {@code null} (for persistence). */
    public static String hostOfTrustedUrl(String value) {
        if (!PortalOriginPolicy.isTrustedPortalUrl(value)) return null;
        try {
            String host = new URI(value).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * {@code https://<host>/portal?view=<view>} for a route key on an
     * explicitly persisted host. A missing/untrusted host falls back to
     * the canonical primary host; an unknown route yields {@code null}.
     */
    public static String portalUrlForRouteOnHost(String routeKey,
                                                 String host) {
        String view = webViewForRoute(routeKey);
        if (view == null) return null;
        String safeHost = host != null
                && PortalOriginPolicy.isPortalHost(host.trim())
                ? host.trim().toLowerCase(Locale.ROOT)
                : PortalOriginPolicy.PRIMARY_HOST;
        return "https://" + safeHost + "/portal?view=" + view;
    }

    /**
     * Portal URL for a route key, preserving the host of the first
     * trusted hint URL (pass current page first, then last trusted
     * page). Unknown route yields {@code null}.
     */
    public static String portalUrlForRoute(String routeKey,
                                           String... hostHintUrls) {
        String host = null;
        if (hostHintUrls != null) {
            for (String hint : hostHintUrls) {
                host = hostOfTrustedUrl(hint);
                if (host != null) break;
            }
        }
        return portalUrlForRouteOnHost(routeKey, host);
    }

    /**
     * URL a manual Retry should load, preserving route and host:
     * <ol>
     *   <li>the exact current page, when it is a trusted portal URL
     *       (the page that failed, including its view);</li>
     *   <li>otherwise the requested route, on the last trusted /
     *       persisted host (the load may have failed before the
     *       WebView committed a current URL);</li>
     *   <li>otherwise the exact last trusted page;</li>
     *   <li>otherwise the canonical primary portal root.</li>
     * </ol>
     * Untrusted/current-error URLs are never retried.
     */
    public static String retryUrl(String currentUrl,
                                  String lastTrustedUrl,
                                  String requestedRouteKey,
                                  String persistedHost) {
        if (PortalOriginPolicy.isTrustedPortalUrl(currentUrl)) {
            return currentUrl;
        }
        String host = hostOfTrustedUrl(lastTrustedUrl);
        if (host == null && persistedHost != null
                && PortalOriginPolicy.isPortalHost(persistedHost.trim())) {
            host = persistedHost.trim().toLowerCase(Locale.ROOT);
        }
        String requested = portalUrlForRouteOnHost(requestedRouteKey, host);
        if (requested != null) return requested;
        if (PortalOriginPolicy.isTrustedPortalUrl(lastTrustedUrl)) {
            return lastTrustedUrl;
        }
        if (host != null) return "https://" + host + "/";
        return PortalOriginPolicy.PRIMARY_PORTAL_URL;
    }
}
