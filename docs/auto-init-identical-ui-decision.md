# Auto-init + identical UI — decision (rebuild tranche A)

## Defect audit: what happened after WebView online login

1. Portal JS handed the app a legacy authorized-workspace snapshot
   (`cacheWorkspaceSnapshot`) and enrolled a legacy sync token
   (`POST /api/offline-sync/enroll` → `saveOfflineSyncToken`).
2. Nothing started native structured enrolment. The only entry was
   the manual "Offline" button → `OfflineSetupActivity` → a second
   sign-in (email + password) + PIN choice → bootstrap.
3. An interrupted bootstrap showed a "Resume download" screen that
   also needed a tap, and READY cold start went PIN → intermediate
   "Open offline app" tap → shell.

## Fix in this tranche

- A committed trusted workspace handoff (proof of online login)
  triggers `MainActivity.maybeAutoInitOffline`, decided by the pure
  `AutoInitPolicy`: READY/same account → schedule sync silently;
  enrolled-but-unfinished → auto-resume with the stored device
  token (no password/PIN); never enrolled → setup opens by itself;
  different enrolled account → do nothing (READY data/PIN/outbox
  preserved); offline → wait for next online login. Once per
  account per process, so portal refreshes never nag.
- PIN choice is needed once at first enrolment (it wraps the
  database key; it cannot be derived from the portal password).
  The password is also needed once because the native device token
  is issued only by `POST /api/native/v1/auth/login`; there is no
  cookie/session enrol endpoint server-side (verified by code
  search, 2026-12-20), so the WebView session cannot be exchanged.
  A server `auth/enroll-session` (cookie-authenticated, same
  LoginResult payload) would reduce first enrolment to PIN-only
  with no Android trigger changes — recommended mukuyujs exception.
- READY cold start: PIN unlock goes straight into the native shell
  at Overview, core tabs native offline (home, learners, marks,
  timetable, services, notifications, analysis, reports, settings
  for staff; results/timetable/services/notifications/settings for
  family). Mail log + Parents Feedback remain internet-required
  (no native surface yet) and say so honestly.

## Architecture decision: native PortalUi, not bundled portal frontend

Evidence from the mukuyujs tree (read-only reference): TanStack
Start SSR + Nitro server (`tanstackStart()` + `nitro()` in
vite.config), data through `createServerFn` handlers
(`src/lib/school/api.ts`) and `/api/*` routes with session-cookie
auth, ~10.9k LOC of school components + 858-line `portal.tsx` +
2,309-line `styles.css`, `src` 2.9 MB, `public` 2.2 MB, no SPA/
static build mode. Bundling that frontend in the APK would require
inventing a client-only build, replacing every server function and
fetch with a local bridge backed by the structured DB (i.e.
re-implementing each module's data layer anyway), reworking auth,
and would still run in a WebView on minSdk 23. It cannot be made
truly identical-and-offline in one tranche, and the data-layer
rewrite is the same work the native shell already does.

The native shell already reuses the portal's identity exactly
where it counts: bundled Source Sans/Serif fonts, BrandTokens from
the portal palette, animated portal background, portal drawer
order/titles, dense tables. Decision: continue native PortalUi
screens over the encrypted structured DB + outbox; keep the
WebView only for not-yet-native tabs online. Identical appearance
is pursued by token/font/layout parity per screen, verified
against the portal, not by shipping the SSR bundle.
