# Reliability audit — 2026-12-22

Branch `fix-reliability-audit-2026-12-22`, based on main commit
`fd126170580269d13e8f21dc4c0141cfe3f19d00` (PR #62: ANR round 2 +
offline marks), is open as PR #63. Its current head is
`bd19888ba72e367701376e1a9a243e41ea5dc5e7`. CI run `51056751216`
attempt 2 succeeded. Attempt 1 was blocked before tests by Maven
Central HTTP 429 dependency-download rate limiting; rerunning the same
commit completed successfully. The successful run includes unit tests,
Android 6 (API 23) connected instrumentation tests, and a debug APK
assembly. Release signing/publication and same-certificate upgrade
checks are skipped for pull requests. PR #63 is **not merged**, and no
release has been published from it. Physical-device acceptance on
Ian's Redmi 14C and live-backend sync have **not** been verified.

## Offline scope actually supported

Offline works only for data already downloaded for the enrolled
account/school/role, after a live offline session (online sign-in or
PIN unlock, 12-hour cached session inside the 30-day staff /
14-day parent-student authorisation window):

- Cached native shell screens backed by the structured replica
  (overview, learners, marks entry/editing, attendance registers,
  timetable, services, documents cache, analysis, report cards,
  mark lists, progress, staff, settings) where the sync registry has
  a verified local model and permission scope. The replica mirrors
  sync registry **v4 (34 entities)**; registry presence means the
  rows can be downloaded and read offline, not that every entity is
  writable offline.
- Supported offline edits queue in the encrypted outbox and sync
  automatically on reconnect; conflicts/blocked items stay visible.
  Queued writes today: marks, subject remarks, daily attendance,
  term notes, learners and guardian contacts, notification
  read-state and compose (non-class audiences), homework tasks and
  progress, school events, textbook assignments, parent meeting
  requests, QR parent feedback replies, and document deletes.
  Everything else in registry v4 (structure, timetable, school
  profile, pathway scores, term assessments, learner year
  placements, …) is read-only offline.
- Settings qualification: synced school setup (profile, streams,
  subjects, exams, CAT selection, grading scale) is read-only
  offline and the portal settings sections are labelled online-only;
  only on-device display/palette preferences change offline.
- Documents qualification: document metadata syncs read-only,
  already-downloaded files open offline, new uploads queue through
  the separate document-upload queue (title carried; category/
  file-type editing is online-only), and deletes queue as outbox
  operations. Document metadata itself is never pushed.
- Everything else — first sign-in/enrolment, password recovery, mail
  sending, live QR/public report links, fees (does not exist online),
  and any module without a verified local model + sync contract —
  requires internet and is labelled as such. The whole website does
  **not** work offline.

## App Check clarification

The Android and portal repositories contain no Firebase App Check
dependency, initialisation, enforcement middleware, or App Check token
handling. The portal has a React state variable named
`nativeAppCheckComplete` in `src/components/school/settings-view.tsx`;
it only waits for desktop/Android detection before displaying the
laptop-pairing card. It is not Firebase App Check. Do not add Firebase
App Check as a speculative fix. No specific App Check error text or
request ID was supplied, so the source of the reported error remains
unconfirmed; capture the exact message, endpoint, and server-side
source before changing the companion `ian-tech1/mukuyujs` backend.

Read-only online smoke check on 2026-12-22: the portal home returned
HTTP 200 and `/api/native/v1/capabilities` returned HTTP 200, protocol
1, registry v4, with native auth, enrollment session, bootstrap, pull,
and push advertised as enabled. This unauthenticated reachability
check does not prove account login, permission-scoped bootstrap,
real-data upload/pull, or successful synchronization for a school
account.

## Findings and fixes

### 1. Offline authentication gate
Baseline `d91b151`: `MainActivity.openNativeOfflineOrSetup` (READY +
portal failure) opened `NativeShellActivity` directly with account/role
extras, and the shell created its data gateway with no session check —
READY state bypassed the PIN/session gate (`OfflineSetupActivity`
93–109 had the correct check, but that route skipped it).
Fix: READY fallback now routes through `OfflineSetupActivity`
(session-or-PIN), and `NativeShellActivity` itself validates a live
account/school/role-scoped session before creating the gateway,
redirecting to PIN setup otherwise. Legacy cached-workspace fallback
now takes the same device-credential gate as cold start.
Follow-up: `NativeShellActivity.onResume` revalidates the same
account/school/role-scoped session before any sync scheduling,
status refresh or watcher start, so expiry, authorisation lapse or
sign-out while backgrounded hides the rendered shell, invalidates
pending loads and redirects to PIN setup instead of resuming onto
cached data (the onCreate check is not repeated on the immediately
following onResume; no-account and instrumentation-gateway shells
keep their existing behaviour).
Tests: `ShellAuthGateTest` (only VALID opens; absent/expired/
signed-out/invalid/mismatch/corrupt all closed; resume recheck
gates expired/signed-out/lapsed/mismatched/corrupt, keeps
no-account/test-gateway behaviour).

### 2. Readiness verifies the real PIN credential
Baseline: `ReadinessVerifier` checked only the Room
`OfflineAuthEntity` marker (written by `FirstSyncCoordinator`
ensureOfflineAuthMarker); production PIN material lives in
`OfflineAuthManager`/`SharedPreferencesOfflineAuthStorage`.
Fix: `OfflineAuthManager.verifierStatus(account)` decodes the real
record, checks account binding and structure, and proves the device
key-wrap unwraps (without the PIN, nothing exposed).
`ReadinessVerifier` requires `VALID`; marker-only, missing, corrupt,
account-mismatched and key-unavailable states fail with distinct
recovery messages. Production call sites pass the real manager;
the no-manager constructor fails closed.
Tests: `VerifierStatusTest` (missing/corrupt/mismatch/valid/
key-unavailable).

### 3. Crash-safe plaintext-to-SQLCipher conversion
Baseline conversion early-returned when the canonical file was not
plaintext: a crash between the renames (db to `.plaintext.bak`,
`.encrypted.tmp` to db) left no db plus stranded records, and the
next open created a new empty encrypted database. A crash after the
swap left the plaintext backup forever.
Fix: `recoverInterruptedConversion` deterministically resolves every
crash state before anything is created (promote verified tmp, else
restore backup and convert; encrypted db + leftover plaintext is
probed then plaintext deleted; tmp-only/unreadable backup fails
closed preserving everything; never an empty replacement, never
plaintext fallback). WAL checkpoint/journal-mode verified, fsync
around renames, deletion failures fail closed, passphrase zeroed.
Tests: instrumented interrupted-swap/corrupt-tmp/leftover-backup/
tmp-only cases in `EncryptedDatabaseInstrumentedTest`.

### 4. Outbox identity and in-flight edits
Server contract (mukuyujs `native-sync/push.ts`, read-only):
idempotency ledger keys operationId + payload hash; same ID with
different content is rejected `IDEMPOTENCY_KEY_REUSE`.
Baseline coalesced edits into pending **and failed** rows retaining
the ID, ack marked rows clean unconditionally, duplicate-of-conflict
counted as applied, corrupt payloads pushed as `{}`.
Fix: only provably-unsent ops (pending, attempts 0, no claim/error)
coalesce; otherwise the older op stays byte-identical and the newer
edit queues behind it under a fresh UUID with `dependsOn`. Claim/ack/
retry transitions are guarded on exact sent content; ack advances
server version/hash but marks clean only when no op for the record
remains; chained edits rebase onto the acked version; duplicate
replays keep conflict/rejected status; corrupt payload blocked, never
sent. Pull (`RowApplier`) never overwrites a locally dirty row: newer
server version conflicts, base/server echo is skipped.
Tests: `OutboxReliabilityPolicyTest` + `SyncEngineInstrumentedTest`
edit-after-failed-send, ack-vs-newer-edit, duplicate-conflict,
create-then-delete-after-send.

### 5. Retry and sync status
Baseline push transient failures (429/5xx/network) did not set
`transientFailure`, so the engine stamped last-success, cleared the
error and WorkManager never retried.
Fix: transient/server-deferred push sets `transientFailure`, skips
success stamp/error-clear; Retry-After honoured (capped 6h);
`NativeSyncWorker` retries transient outcomes and unexpected runtime
failures with the scheduler's exponential backoff; up to 20 batches
drain per run. `SyncStatus`: unknown states count pending, conflicts
de-duplicated, fully-synced also requires no recorded error — never
"Synced" with pending/failed/blocked/conflicted work.
Tests: 429 push transient/phase PENDING, unknown-state pending.

### 6. Portal route and host preservation
Web contract (mukuyujs `src/routes/portal.tsx`): single route
`/portal?view=<key>`, 18 views, no per-tab paths.
Baseline dropped the shell's `shell_route_key` extra entirely and
manual Retry always loaded the primary host root, losing the
per-host session and route.
Fix: `PortalRoutePolicy` allowlists web views (attendance/homework/
events/meetings map to `services`; native-only surfaces to `home`;
unknown/injected keys rejected), builds
`https://<trusted-host>/portal?view=<view>` preserving current →
last trusted → persisted host; `MainActivity` honours the extra in
`onCreate`/`onNewIntent`, persists last trusted host, and Retry
preserves current page/route/host. HTTPS/origin/SSL-cancel handling
unchanged. Residual web gap: unauthenticated `/portal?view=X`
bounces to sign-in and loses the view — host preservation keeps the
session that avoids this; a web-side fix is out of scope here.
Follow-up: the `onNewIntent` persisted-host fallback was dead code
(the hint-only `portalUrlForRoute` returns the primary host for a
valid route, never null), so a new
`portalUrlForRoute(route, currentUrl, lastTrustedUrl, persistedHost)`
overload takes the persisted host in the same call and
`MainActivity` uses it. The requested route is now cleared once
that exact view finishes loading (`routeFulfilledByUrl`), so a
later Retry restores the current page instead of a stale route; a
sign-in bounce keeps the request.
Tests: `PortalRoutePolicyTest` (persisted-host priority and
route-fulfilled clearing covered; run locally OK).

### 7. Build/CI SDK consistency
`compileSdk 36` (SQLCipher AAR metadata) vs workflow installing only
`platforms;android-35`. The workflow now has a single SDK install:
`android-actions/setup-android` with
`platforms;android-36 build-tools;35.0.0 platform-tools` (it also
accepts licences), and the duplicate manual `sdkmanager` step was
removed. `platforms;android-35` was dropped: targetSdk 35 is a
manifest value, not a compile platform, build-tools 35.0.0 is
independent of the platform package, and the Android 6 emulator
image (`system-images;android-23;…`) is installed by its own
separate step. PR #63 run `51056751216` attempt 2 succeeded with
this updated SDK setup.

## Verification gates still open

- Automated PR CI: latest observed head `bd19888ba72e367701376e1a9a243e41ea5dc5e7`
  passed on attempt 2 of run `51056751216`, including
  `testDebugUnitTest`, `connectedDebugAndroidTest` on the Android 6 /
  API 23 emulator, and `assembleDebug`. Attempt 1 failed before tests
  because Maven Central returned HTTP 429; attempt 2 passed. See
  https://github.com/ian-tech1/mukuyu-school-android-app/actions/runs/51056751216.
  This is CI evidence, not evidence from Ian's physical device.
- Pull-request CI skips release signing/publication and the clean
  install/same-certificate upgrade sequence, which are restricted to
  main-branch release workflows. No release has been published from
  PR #63.
- Physical device: install-over keeping data, cold start airplane
  mode, wrong/correct PIN, offline edit → reconnect exactly-once,
  upgrade with pending operations. **Not passed** — awaiting Ian's
  Redmi 14C evidence.
- Fake-transport tests and emulator CI do not prove live backend sync
  or real-network recovery; those remain unverified.

### 8. Second reliability tranche (included in PR #63)

Implemented in the PR #63 branch; it is pushed but not merged and no
release has been published. Screenshots were **not available** for
this tranche and no visual comparison was performed; Redmi 14C device
acceptance is still **pending**. Nothing here claims purely-offline
operation or exact online parity.

- Portal/legacy: the legacy cached workspace never auto-opens under
  any network state or failure kind. It opens only from an explicit
  panel tap after the device-credential gate, online or offline.
  HTTP 401/403 and SSL failures never auto-open or auto-retry
  (`PortalFallbackPolicy.FailureKind`). The `use_native_portal`
  extra and `native_workspace_json` handoff were removed;
  `NativePortalActivity` loads only the encrypted on-device cache.
  The workspace DTO carries no school identifier (checked in
  `NativeWorkspaceDto`/fixtures; none was invented): if
  `schoolId`/`school_id` ever appears it must be a non-empty string,
  the role must be a supported role, and `savedAt` age is enforced
  (staff 30 days, parent/student 14 days, missing/unparseable/
  future-dated fails closed).
- Routing: Home/Retry/reconnect preserve current, last-trusted or
  persisted host plus the requested route; the route, canonical
  last-trusted URL and pending deep link survive rotation via
  `savedInstanceState`; a failed reconnect restore shows the panel
  once instead of looping. `onNewIntent` strips external extras,
  resets failure flags, gives visible feedback for invalid routes,
  and queues offline deep links for reconnect. Deep links are
  sanitised to `/` or `/portal?view=<allowlisted>` only; extra
  query parameters and fragments are dropped, and only canonical
  URLs are stored as last-trusted. SSL errors always cancel (never
  proceed): popup closes with a message, subresource stays on the
  page, main frame shows the panel once per host+cause.
- Sync/conflicts: pull-side conflicts with queued operations now
  resolve correctly — keep-mine rebases the earliest queued
  operation under a fresh ID preserving kind (a queued delete stays
  a delete), use-server deletes the queued operations, and an
  in-flight operation refuses both. `SyncEngine` refuses the
  success stamp while any outbox work (pending/in-flight/failed/
  conflicted/blocked/unknown) remains, and a push drain that hits
  the 20×50 bound with due work left reports transient
  `moreDueWork` instead of success. Whole-batch push refusals are
  classified by HTTP status as well as typed code: 401 auth,
  403/404/501 push-unavailable, 409 needs-rebootstrap (bootstrap
  reset, queue preserved, no stamp), 426 upgrade-required (queue
  preserved, error persisted, no stamp).
- Auth/database: the PIN record carries an OuterWrap-wrapped
  SHA-256 integrity digest over account/role/salt/iterations/
  inner wrapped DEK/check value/last server contact, verified on
  status and unlock; tampered or legacy (digest-less) records are
  corrupt, fail closed, do not count toward lockout, and force
  online re-enrolment. IV length bytes are validated. Readiness
  requires both the server grant and the PIN authorisation window
  in the future; the window renews after authenticated sync
  (first-sync coordinator and background worker). Manifest
  validation is shared and strict (pagesComplete/completedAt
  consistency, non-empty counts, total > 0 when complete,
  non-negative counts, reference entities grades/academic_years/
  terms/subjects when complete, 64-hex hash, registry version in
  range); invalid stored manifests are rejected and re-bootstrap
  with rows/outbox preserved. A legacy manifest with `completedAt`
  but no `pagesComplete` now loads as missing and re-bootstraps
  rather than backfilling. After enrolment, a missing or
  zero-length database file fails closed instead of silently
  creating an empty replacement; key failures carry a retryable
  classification and the worker caps retries at 5. The plaintext
  conversion backup is deleted only after the encrypted database
  verifies against it (integrity, table row counts, user_version),
  and sidecar deletion failures throw instead of being ignored.
- Desktop presentation (canvas preserved, no narrow redesign):
  the viewport script observes the document subtree so a replaced
  `<head>` or mutated viewport meta is re-pinned, and reapplies on
  page-commit-visible. `NativeShellActivity` and
  `OfflineSetupActivity` preserve state across rotation via
  `configChanges`; `MainActivity.onConfigurationChanged` refits the
  desktop viewport. Marks table header/body align at 424dp (the
  Level column was clipped by 12dp); learners header/body share
  fixed column widths (696dp total); dense-table header and body
  scroll together with no independent header desync and no
  scrollbar width mismatch. Geometry is proven by pure tests at
  360/390/412dp widths only — no screenshots exist for this
  tranche, so visual parity at phone width is unverified.

The Manus sandbox used for this follow-up has no configured Android
SDK (`ANDROID_HOME`/`sdk.dir` absent), so a local Gradle test attempt
stops before compilation with “SDK location not found.” This is an
environment limitation, not a project test result. The latest PR CI
run above is the verified build/test evidence. Instrumented tests ran
on the CI API 23 emulator; handset-specific UI, airplane-mode,
upgrade-with-pending-work, and live-backend acceptance remain open.
