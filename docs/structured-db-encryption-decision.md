# Structured-database encryption: decision record

Status: **undecided, enrolment stays OFF.** This document records the
verified current state, the options, the recommendation, and the
exact steps that must happen before any real account is enrolled onto
the structured database. No encryption code was added in this tranche
beyond an executable gate (`StructuredDbEncryptionGate` + unit test),
because neither option is safely decidable or testable locally
without orphaning data or faking evidence. The existing database is
not broken, migrated, re-keyed or opened differently by this tranche.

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
