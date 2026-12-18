# Offline auth foundation (tranche 2, package A4)

Status: **inert foundation code, not wired into the app.** Nothing calls
this package from `MainActivity` or the login flow, there is no PIN UI, no
provisioning, and no claim that offline mode is ready. It exists so the
security-critical logic is implemented and unit-tested before the
first-sync/lifecycle package (A7) wires it up.

Package: `com.mukuyujuniorschool.portal.offlineauth`
(`native` cannot be a Java package segment, so `offlineauth` is used.)

## What is implemented

- **PIN verifier** (`OfflineAuthManager`): 6-digit PIN, random 128-bit
  salt, PBKDF2-HMAC-SHA256 implemented manually over the platform `Mac`
  (`PBKDF2WithHmacSHA256` factory is API 26+; minSdk is 23). Iterations are
  calibrated on device to ~700 ms and clamped to 100,000-600,000; KDF
  parameters are stored with the verifier for future strengthening.
- **DEK wrap structure**: a random 256-bit data-encryption key is wrapped
  with the PIN-derived KEK (AES-256-GCM, AAD binds account id, role
  category and iteration count), then outer-wrapped by AndroidKeyStore
  (`KeystoreOuterWrap`, own alias `mukuyu.offline.auth.wrap.v1`; the legacy
  offline-cache alias and envelope are untouched). A check value (known
  constant encrypted under the DEK) is verified with a constant-time
  compare after unwrapping. Wrong PIN is detected by the GCM tag. No
  plaintext PIN, password, or server hash is stored.
- **Typed unlock results**: `SUCCESS` (with DEK), `WRONG_PIN`,
  `LOCKED_OUT` (with remaining time), `EXPIRED_REQUIRES_ONLINE`,
  `NOT_ENROLLED`, `INVALID_PIN_FORMAT`, `CORRUPT_RECORD`.
- **Lockout/backoff**: 5 consecutive failures lock unlock for 1 minute,
  doubling per further failure to a 60-minute cap. Counters persist via
  the storage interface. The deadline is anchored to both wall-clock and
  elapsed-realtime: within a boot, moving the device clock in either
  direction cannot shorten the lockout (the larger remainder wins, so a
  clock change can only extend it); after a reboot the persisted
  wall-clock deadline, floored at the last observed wall time, applies.
  Residual risk: reboot plus deliberate wall-clock advance can shorten a
  lockout. The online-login escape stays server-rate-limited; revisit at
  provisioning time.
- **Authorisation expiry**: 30 days staff / 14 days parent-student from
  last server contact, role-aware. Expiry is checked after PIN
  verification, returns `EXPIRED_REQUIRES_ONLINE`, hands out no DEK, and
  deletes nothing. `recordServerContact(...)` renews the window on online
  re-login without touching data or pending work. Unknown role names map
  to the shorter window (fail closed); the authoritative category should
  come from the server offline grant when provisioning lands.
- **Logout** (`AccountLifecycle.logout`): clears session state only,
  preserves records/pending work, and requires explicit confirmation
  (with counts) when pending/conflicted/blocked work exists.
- **Safe-switch** (`AccountLifecycle.evaluateSwitch`): single active
  account; switch is blocked by default while pending/conflicted/blocked
  work exists, returning counts plus options `SYNC_NOW`,
  `EXPORT_PENDING_WORK`, `CANCEL`. There is no discard option, so
  marks/attendance cannot be discarded by a switch flow.

## Storage and the A2 integration point

`OfflineAuthStorage` is a minimal key/value interface. Provided
implementations: `SharedPreferencesOfflineAuthStorage` (dedicated prefs
file, synchronous commit so lockout counters survive process death) and
`InMemoryOfflineAuthStorage` (tests only). The verifier record is a single
opaque string, so when the A2 structured Room database lands, an
auth-table implementation can store it unchanged in one column and the
SharedPreferences implementation can be retired. Nothing here depends on
A2 being merged.

## Tests

JVM unit tests (`app/src/test/.../offlineauth/`), no new dependencies:

- `Pbkdf2Sha256Test`: RFC 7914 known-answer vectors, multi-block
  derivation, clamp and calibration arithmetic.
- `OfflineAuthManagerTest`: enrol/unlock right and wrong PIN, no plaintext
  PIN in the stored record, lockout schedule/persistence/doubling,
  wall-clock tamper forward and backward, reboot via wall deadline,
  expiry boundaries at exactly 30/14 days, renewal, session clearing,
  corrupt-record fail-closed. Fake PINs only.
- `AccountLifecycleTest`: logout warning/confirmation/preservation,
  safe-switch blocking for each count type, absence of any discard option.

## Deliberately not delivered

- No wiring into `MainActivity`, login, or any UI; no PIN entry screen.
- No provisioning/first-sync flow, no server offline-grant consumption.
- No biometric/device-credential gate and no AndroidX Biometric
  dependency this tranche. Follow-up: add Biometric as a convenience gate
  over this PIN verifier (PIN always remains; PIN required after reboot,
  lockout, expiry, or biometric enrolment change).
- No DEK consumption by the database layer (A2/A5 own that), no wipe or
  revocation handling beyond session clearing, no forgotten-PIN flow
  (online re-login + re-enrol is the designed path).
- No offline-ready claim of any kind.
