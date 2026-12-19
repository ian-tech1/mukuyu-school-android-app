# Structured-database encryption: decision record

Status: **decided and implemented (Ian, 2026-12-19): option A,
whole-database SQLCipher encryption.** The sections below the
implementation record are the original decision analysis, kept for
history. Server-side enrolment gates still decide who may actually
enrol (test accounts first); the Redmi 14C airplane-mode acceptance
remains a separate device step and is not claimed by this tranche.

## Implementation record (2026-12-19 tranche)

- Dependency: `net.zetetic:sqlcipher-android:4.22.0` (maintained
  artifact, minSdk 23) plus explicit `androidx.sqlite:sqlite:2.5.1`
  per the SQLCipher README, pinned to the version Room 2.7.2 already
  used. SQLCipher's transitive kotlin-stdlib 2.2.10 / sqlite 2.7.0
  upgrades are excluded: its Java classes do not reference
  kotlin-stdlib (verified in the AAR) and its factory only needs the
  SupportSQLite surface already in sqlite 2.5.1, so this tranche
  avoids unrelated transitive upgrades on API 23. Every stable release from 4.19.0 to
  4.22.0 declares `minCompileSdk=36` in its AAR metadata (verified by
  inspecting 4.19.1/4.20.0/4.21.0/4.22.0), so `compileSdk` moved
  35 -> 36 and CI installs `platforms;android-36`. `minSdk` stays 23
  and `targetSdk` stays 35.
- Key model (key-model candidate 1, Ian's choice): the 256-bit DEK
  from PIN enrolment is the SQLCipher raw key (`x'<64 hex>'`, no
  PBKDF2 on open). The same DEK is also wrapped by a dedicated
  AndroidKeyStore key (`mukuyu.native.db.key.v1`) and stored in
  SharedPreferences outside the database, so background sync can open
  the database without the PIN. Honest consequence: the PIN is not
  the sole database key factor. An extracted database file alone is
  unreadable (Keystore keys are non-exportable); code running as this
  app on the device can unwrap the DEK. The PIN gates UI unlock and
  the offline authorisation window.
- Wiring: `DatabaseKeyManager` is the only production opener.
  Offline setup establishes/loads the DEK and opens encrypted before
  login/first write, then PIN enrolment wraps that same DEK
  (`enrolWithExistingDek`), so re-enrolment reuses the database key
  and can never orphan an existing encrypted database. The shell
  gateway and `NativeSyncWorker` open through the key manager; with
  no key record they fail/no-op honestly and create nothing (never a
  plaintext database).
- Fail-closed: preflight probe before Room opens (wrong key surfaces
  as `SQLiteNotADatabaseException` at first query, no `onCorruption`
  callback); wrong key / missing or corrupt wrap preserves the file
  and outbox, never deletes, re-keys or falls back to plaintext. A
  fresh key is refused over existing ciphertext whose key record is
  missing.
- Plaintext conversion: a pre-encryption pilot database is converted
  via `ATTACH` + `sqlcipher_export`, preserving every row (including
  pending outbox) and `user_version`; per-table row counts and
  integrity are verified on the encrypted copy before the plaintext
  original is deleted, with restore-on-failure.
- Size: SQLCipher ships four ABIs. Native libraries are 7.8 MB
  uncompressed / 4.0 MB compressed in the AAR (arm64-v8a 2.15 MB,
  armeabi-v7a 1.08 MB, x86 2.30 MB, x86_64 2.28 MB uncompressed).
  `packaging.jniLibs.useLegacyPackaging = true` compresses them in
  the universal APK (extracted at install), keeping x86_64 for the
  API 23 CI emulator and arm ABIs for school devices; expected APK
  growth is ~4.1 MB plus small dex deltas (kotlin-stdlib and
  androidx.sqlite were already transitive via Room), inside the 6 MB
  budget. Final growth is measured from the signed release assets.
- Evidence: `EncryptedDatabaseInstrumentedTest` on the API 23 CI
  emulator (encrypted create/reopen, non-plaintext header, payload
  not readable in file, wrong-key fail-closed + correct-key recovery,
  plaintext conversion preserving outbox, missing-key refusal,
  Keystore wrap round-trip, restart persistence, bulk insert/query
  timing with generous bound), `DatabaseKeyManagerTest` and gate
  pinning unit tests. `StructuredDbEncryptionGate` now reports
  `WHOLE_DATABASE` with all evidence items recorded;
  `deviceSpikePassed` means the API 23 instrumentation evidence, not
  the Redmi 14C run.
- Licence: SQLCipher BSD notice is shown in-app on the offline setup
  screen (`DatabaseKeyManager.LICENCE_NOTICE`).
- Still outstanding after this tranche: Ian enables test sync in the
  portal, updates the app, and runs the Redmi 14C airplane-mode
  acceptance; real-account enrolment follows that evidence.

## Verified current state (read in source)

- `MukuyuNativeDatabase` (`mukuyu_native.db`, Room v1, 30 entities,
  schema `1.json` committed) has **no SQLCipher dependency**;
  `app/build.gradle` has no encryption library. Its own class comment
  says: if populated it would be plaintext at rest in app-private
  storage; it is inert/unpopulated in production, which is the
  current mitigation; do not enrol real accounts before the decision.
- `NativeDatabaseFactory.create(context, openHelperFactory)` already
  has the seam: pass a `SupportSQLiteOpenHelper.Factory` (e.g.
  SQLCipher `SupportFactory`) later without changing callers. Passing
  null (today's callers, including the new shell gateway) uses
  platform SQLite = plaintext. No main-thread queries, no destructive
  migration fallback — both must be preserved.
- Sensitive structured content if populated: learner names, admission
  numbers, gender, date of birth (`learners`); guardian names/
  relationships and contact values (`guardians`, `guardian_contacts`);
  marks, attendance, term notes, subject remarks; account profile
  (name/email/role); permission snapshot JSON; outbox `payload_json`
  (full-row payloads incl. marks/learner ids); conflict
  base/local/server JSON; device token is ciphertext only
  (`token_cipher`, wrapped by provisioning), offline-auth verifier
  material is wrapped (`wrapped_key`). Metadata (ids, statuses,
  timestamps, entity keys) would be plaintext under field-level
  encryption and is plaintext today.
- Existing crypto patterns to reuse, not reinvent:
  - Legacy cache: Keystore alias `mukuyu.offline.cache.v1`,
    AES-256-GCM, versioned envelope, fail-closed on missing key.
  - Offline auth (A4): random 256-bit DEK wrapped by PIN-derived KEK
    (PBKDF2-HMAC-SHA256, calibrated, clamped 100k–600k) **and**
    Keystore outer wrap (`mukuyu.offline.auth.wrap.v1`), check value,
    lockout, 30/14-day windows. `OfflineAuthManager.unlock` returns
    the DEK only on success.
- `allowBackup=false` + backup/data-extraction rules already exclude
  app data from backup/transfer. That limits, but does not remove,
  extracted-device / rooted-device / forensic exposure of plaintext
  minors' records. The Phase 1 design (§4.3) is explicit: structured
  records of minors must not become plaintext SQLite.

## Why not just implement field-level encryption now?

It is implementable in code but not safely decidable in this tranche:

1. It changes every read/write path: DAOs, raw-SQL repositories
   (marks merit, attendance register/history, conflict row rebuild),
   `RowApplier` hash verification (hash is over plaintext canonical
   JSON — encrypt-after-hash vs hash-of-ciphertext must be specified),
   outbox payloads, conflict JSON, search (`LIKE` on name/admission
   breaks; needs HMAC search tokens + normalisation rules), sorting
   by name, and indexes. A partial rollout orphans rows written in
   one format and read in another.
2. Key availability is unresolved: if fields encrypt under the
   PIN-unwrapped DEK, background sync (WorkManager) cannot read/
   write while locked; if under a Keystore-only key, the PIN adds no
   data protection and the design's double-wrap requirement is not
   met. That is a product/security decision, not a local one.
3. No local build/test/device run is available in this tranche, so
   migration tests could be written but not executed; shipping
   unexecuted crypto migration code over the only copy of pending
   marks is exactly the data-loss failure mode the design forbids.

The same applies a fortiori to SQLCipher adoption today: new native
dependency, APK size across ABIs, API 23 + Redmi 14C performance,
Room migration testing with an encrypted database, passphrase
lifecycle (who unwraps it, when, for background sync), and
plaintext→encrypted conversion of any already-populated pilot DB.
None of that can be evidenced from a staging directory.

## Options

### A. Whole-database encryption (SQLCipher) — recommended, pending spike

- Passphrase = random 256-bit key, wrapped by Keystore key and the
  offline-auth factor per design §4.3; injected via the existing
  `NativeDatabaseFactory` factory seam. All tables, indexes, outbox
  and conflict JSON encrypted; DAOs/repositories/search unchanged.
- Costs/risks: native library size (design budget: universal APK
  growth ≤6 MB), API 23 support in the chosen SQLCipher version,
  performance on Redmi 14C (bootstrap apply, class sheet, search),
  Room `MigrationTestHelper` with encrypted DB, licence/maintenance,
  passphrase availability for background sync vs locked state,
  conversion path for any plaintext pilot database (export/import or
  `sqlcipher_export`, never in-place guessing), fail-closed behaviour
  on wrong passphrase/corruption with no silent re-key.

### B. Field/payload AES-GCM + HMAC search tokens — fallback

- Encrypt sensitive columns/payloads with the existing envelope
  pattern; HMAC tokens for name/admission search; metadata remains
  plaintext (accepted leak, documented). No native dependency, APK
  growth ~0.
- Costs/risks: pervasive code change (above), search/sort
  degradation, token normalisation parity with server search,
  hash/conflict semantics, future entities must remember to encrypt
  (registry-enforced test needed), metadata + record-count leakage.

### C. Stay plaintext in app-private storage — rejected for real data

- Only acceptable while enrolment is OFF and no real learner records
  are in the structured DB (today). Rejected as the enrolment state:
  it regresses from today's encrypted legacy blobs and contradicts
  design §4.3. `StructuredDbEncryptionGate` encodes this rejection.

## Recommendation

Adopt **A (SQLCipher whole-database)** if the time-boxed spike below
passes; otherwise implement **B** fully (not partially) before
enrolment. Either way, enrolment of real accounts stays OFF until
`StructuredDbEncryptionGate.canEnrolRealAccounts(mode, evidence)`
would return true with recorded evidence. Ian decides after spike
evidence (design §11.2 already lists this as his decision).

Key-model decision required with the spike (applies to A and B):
how background sync opens the database while the app is locked.
Candidates: (1) Keystore-wrapped DB key available to the app process
without PIN (PIN gates UI/unlock only; extracted DB + Keystore
extraction still required to read); (2) PIN-unwrapped DEK required
(sync only while unlocked/foreground; honest "sync paused until
unlock" status). Design §4.3's "wrapped by Keystore **and**
offline-auth factor" reads as (2); the sync design's background
triggers read as (1). Record Ian's choice; do not silently pick.

## Exact pre-enrolment steps

1. **Spike (time-boxed, branch only):** add SQLCipher dependency;
   prove API 23 emulator + Redmi 14C open/migrate/query; measure APK
   growth per ABI and universal APK; measure bootstrap apply of a
   production-shaped fixture, class-sheet load, learner search, mark
   save against design §6 targets; record numbers in this doc.
2. **Key model:** Ian chooses (1) or (2) above; implement passphrase
   generation/wrapping (Keystore + offline-auth factor per choice),
   rotation on PIN change/password reset, and the locked-state sync
   behaviour + status copy.
3. **Factory wiring:** `NativeDatabaseFactory` callers (shell
   gateway, provisioning, sync worker) obtain the encrypted factory
   from one place; null-factory plaintext path removed or gated to
   tests only. Gate check (`StructuredDbEncryptionGate`) consulted
   before enrolment UI opens.
4. **Migration:** if any pilot device has a plaintext
   `mukuyu_native.db` with pending work, implement and test
   plaintext→encrypted conversion preserving outbox/conflicts/
   enrolment exactly (counts + payload hashes before/after), with
   rollback that never deletes the plaintext copy until the encrypted
   copy verifies. If no such device exists, record that fact and
   start encrypted from first enrolment — do not build conversion
   speculatively.
5. **Fail-closed tests (written, then CI/device run):** wrong
   passphrase, missing/rotated Keystore key, corrupted header/page,
   interrupted migration, upgrade with pending marks/attendance,
   downgrade/rollback build opening (or safely refusing) the
   encrypted DB, backup/transfer exclusion still holding. No test may
   assert success by clearing data.
6. **Room schema:** encrypted DB still exports Room schema JSON;
   migration tests for every version run against the encrypted
   factory, not only plaintext.
7. **Evidence + decision:** update this doc with spike numbers, chosen
   mode/key model, and Ian's approval; flip enrolment flags only for
   the pilot ring, test accounts first
   (`docs/airplane-mode-acceptance.md`).

Migration tests that can be written before the dependency lands are
already staged as the restart/pending-work baseline in
`OfflineAcceptanceInstrumentedTest` (close/reopen preserves marks,
attendance and outbox). Encrypted variants must be written with the
spike, when they can compile against the real factory — writing them
now would be uncompilable guesswork.
