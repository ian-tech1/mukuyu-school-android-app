# Reliability audit — 2026-12-22

Branch `fix-reliability-audit-2026-12-22`, based on the PR #62 local state
(ANR round 2 + offline marks, on main `d91b151`). Local only: not pushed,
no release published. Device acceptance on Ian's Redmi 14C has **not**
passed yet; nothing below claims it has.

## Offline scope actually supported

Offline works only for data already downloaded for the enrolled
account/school/role, after a live offline session (online sign-in or
PIN unlock, 12-hour cached session inside the 30-day staff /
14-day parent-student authorisation window):

- Cached native shell screens backed by the structured replica
  (overview, learners, marks entry/editing, attendance registers,
  timetable, services, documents cache, analysis, report cards,
  mark lists, progress, staff, settings) where the sync registry has
  a verified local model and permission scope.
- Supported offline edits queue in the encrypted outbox and sync
  automatically on reconnect; conflicts/blocked items stay visible.
- Everything else — first sign-in/enrolment, password recovery, mail
  sending, live QR/public report links, fees (does not exist online),
  and any module without a verified local model + sync contract —
  requires internet and is labelled as such. The whole website does
  **not** work offline.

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
Tests: `ShellAuthGateTest` (only VALID opens; absent/expired/
signed-out/invalid/mismatch/corrupt all closed).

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

### 7. Build/CI SDK consistency
`compileSdk 36` (SQLCipher AAR metadata) vs workflow installing only
`platforms;android-35`. Workflow now sets up the SDK and installs
`platforms;android-36` (35 kept for the Android 6 emulator tooling
compatibility), build-tools 35.0.0 unchanged. Local change only.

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
Tests: `PortalRoutePolicyTest` (8 tests, run locally OK).

## Verification gates still open

- PR CI (unit + Android 6 instrumented + debug/release assembly):
  not run for this branch yet; local SDK has platform 35 only, so
  Gradle cannot compile `compileSdk 36` here.
- Physical device: install-over keeping data, cold start airplane
  mode, wrong/correct PIN, offline edit → reconnect exactly-once,
  upgrade with pending operations. **Not passed** — awaiting Ian's
  Redmi 14C evidence.
- Fake-transport tests do not prove live backend sync.
