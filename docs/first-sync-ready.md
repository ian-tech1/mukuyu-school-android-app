# First sync and OFFLINE MODE READY (A7, tranche 3)

Stacked on A5 (sync engine). Flag-gated and inert by default
(`first_sync_enabled` + sync engine flag, both off). Nothing starts
provisioning in production; existing login behaviour is unchanged.
No offline-ready claim until this passes on a real device with a
verified complete bootstrap.

## What exists

- `ProvisioningState`: durable stage machine (capabilities → login →
  PIN setup → bootstrap → delta → verify → READY / FAILED with reason),
  persisted per transition for resume after interruption/process death.
- `FirstSyncCoordinator`: capabilities and per-role enrolment checks,
  online login, enrolment/profile/permission-snapshot storage with the
  device token wrapped immediately (fail-closed `KEY_UNAVAILABLE`
  without a wrapper; never plaintext), PIN enrolment seam (A4),
  bootstrap+delta via the A5 engine, then verification. Passwords are
  passed through only, never stored or logged.
- `ReadinessVerifier`: design §1.3 checks — account/device binding,
  revocation, DB integrity + foreign keys, key/verifier enrolment,
  protocol, storage, bootstrap completeness, manifest count agreement
  per entity, reference data, permission snapshot, grant window,
  durable cursor, last server-confirmed sync. Distinct failure states
  (`BOOTSTRAP_INCOMPLETE`, `PARTIAL_SCOPE`, `AUTHORISATION_EXPIRED`,
  `DATABASE_ERROR`, …); READY / READY_WITH_PENDING /
  READY_WITH_CONFLICTS only when every gate passes. Works offline as
  the "test offline readiness" re-check.
- `FirstSyncView`: per-module manifest progress, partial state
  labelled not ready, READY banner only for a verified report,
  account/role, last sync, offline expiry, pending/conflict counts.

## Honest gaps

- Activity/host wiring lands with the A6 shell cutover (this package
  deliberately does not edit the manifest, to stack cleanly on A5).
- Token wrapping and PIN enrolment are seams for A4 key material;
  test doubles exist only in tests.
- `admission_number_settings` has no A2 table: a non-zero manifest
  count correctly yields `PARTIAL_SCOPE`, not READY, until schema v2.
- Safe-switch/logout/wipe UX and Redmi 14C + airplane-mode evidence
  remain outstanding; READY here is a verified local state, not yet a
  purely-offline acceptance pass.

## Tests

Unit: readiness decision gates. API 23 instrumentation: not-enrolled
state, READY only after verified bootstrap, interrupted bootstrap
resume (not ready meanwhile), disabled flags no-op.
