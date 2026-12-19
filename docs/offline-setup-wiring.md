# Offline setup wiring

Why the installed app did not work offline: the native shell,
first-sync provisioning, PIN auth and sync engine existed but were
unreachable — nothing in production launched `NativeShellActivity` or
`FirstSyncCoordinator`, and nothing enabled the engine/push/
provisioning/shell flags (all default off). Separately, the server
capabilities handshake reported enrolment closed.

## What is wired now

- **Visible entry:** "Offline" button in `MainActivity`'s bottom bar
  (and the shell's Offline setup retry) launches
  `provisioning/OfflineSetupActivity`.
- **Automatic enrolment attempt:** on open, the setup screen checks
  `GET /api/native/v1/capabilities` automatically.
  - Server gate closed (native auth off, or enrolment open for no
    role): plain status — "Offline sync not enabled by school admin
    yet" plus what is needed. No credential is collected.
  - Server open but the structured-database encryption gate
    (`StructuredDbEncryptionGate.currentMode()`, currently
    `UNDECIDED_PLAINTEXT`) blocks real-account enrolment: that is
    surfaced honestly with the gate's reason; nothing is downloaded.
    The gate is not bypassed.
  - Both gates allow: native sign-in (`ShellLoginView`), offline PIN
    setup (`OfflineAuthManager`, 6 digits, confirmed), then
    `FirstSyncCoordinator` first sync with per-module progress.
    Enrolment for a closed role fails before any token is stored
    (and a token issued for a closed role is logged out best-effort).
- **Flags:** the enrolment attempt runs with in-memory enabled flags.
  Engine/push (`NativeSyncFlags`), first-sync (`ProvisioningFlags`)
  and shell (`ShellFlags`) flags are persisted as enabled **only**
  after first sync verifies READY
  (`OfflineSetupPolicy.enableFlagsAfterEnrolment`). Push still
  requires the server to advertise push on every sync run.
- **Scheduler:** on READY (and on `MainActivity` start for an
  already-enrolled device) `SyncScheduler` periodic + immediate sync
  are scheduled. `NativeSyncWorker` now unwraps the device token via
  `DeviceTokenWrap` (AndroidKeyStore AES-GCM, own alias, fail-closed;
  no plaintext fallback).
- **Already enrolled:** reopening Offline setup shows the ready
  status and "Open offline app", launching `NativeShellActivity`
  with the enrolled account/role.
- Legacy WebView/native-portal behaviour is unchanged while not
  enrolled. Passwords are never stored or logged; the PIN array is
  wiped after the attempt.

## What still gates real offline use

1. Server: capabilities must report native auth + enrolment open for
   the account's role (separate server tranche).
2. Encryption: the structured-database encryption decision and its
   evidence (`docs/structured-db-encryption-decision.md`) must land;
   until then the app honestly refuses real-account enrolment.
3. Acceptance: airplane-mode test on the Redmi 14C after enrolment.
   No purely-offline claim until that passes.

## Test-accounts-only, contrast, bottom bar, portal-unreachable (2026-12-19)

- **Test accounts only:** capabilities now parse
  `enrolmentTestAccountsOnly`. When true, the sign-in screen warns
  before any credential is typed that only designated test accounts
  can enrol and that a real account needs the admin to untick
  "Test accounts only" in portal Settings → Offline sync.
  `OfflineSetupPolicy.failureMessageForCode` gives a distinct honest
  message per failure code (`INVALID_CREDENTIALS` with portal
  password/caps/autocorrect hints, `ENROLMENT_TEST_ACCOUNTS_ONLY`,
  `ENROLMENT_CLOSED_FOR_ROLE`, `RATE_LIMITED` with the wait,
  `PASSWORD_CHANGE_REQUIRED`, `SYNC_DISABLED`, `UPGRADE_REQUIRED`,
  `NETWORK`); a generic server string no longer masks the reason.
- **Contrast:** the setup status screen, PIN dialog and
  `ShellLoginView` fields set explicit navy/card backgrounds and
  white/ink text. Previously the light-theme default dark text sat
  on the navy window background (dark-on-dark).
- **Bottom bar:** all 7 actions share the width equally
  (0dp + weight 1, 9sp); the old fixed 82dp buttons in a horizontal
  scroller clipped Offline/Downloads on ~360dp screens.
- **Portal unreachable while "Online":** `showOfflineError` hid the
  native panel and re-showed the WebView, so the PWA service
  worker's offline page stayed on screen under an Online header.
  Now (`PortalFallbackPolicy`): a main-frame failure retries once
  while the network is validated, then opens native offline when
  enrolled READY (or the legacy workspace), otherwise shows the
  honest native panel with Try again + Offline setup/Open offline
  app. The message names the VPN possibility. SSL failures never
  auto-retry. A service-worker offline page served with HTTP 200
  still cannot be detected natively; the retry/panel covers
  main-frame errors.
