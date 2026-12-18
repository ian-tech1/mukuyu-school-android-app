# Native sync engine (A5, tranche 3)

Flag-gated and inert by default. Nothing in production enables the
flags, schedules the worker, or enrols a device yet; legacy
cache/queue/WebView behaviour is unchanged. This does not make the app
work offline and is not an offline-ready claim.

## What exists

- `portal.sync.NativeSyncFlags` — engine/push flags (default off) and
  base URL. Push additionally requires the server capabilities
  handshake to advertise `features.push`.
- `NativeSyncClient` + `HttpSyncTransport` — S3/S5 contract client
  (mukuyujs PRs #102/#103): capabilities, login/refresh/logout, me,
  bootstrap, pull, checkpoint; push against the frozen S7 shape.
  Protocol headers on every request, bounded gzip reads, tokens never
  logged, typed error envelope mapping.
- `SyncEngine` — resumable bootstrap (cursor persisted per page),
  manifestHash/pageHash/row-hash verification, mandatory delta pull
  from `snapshotSeq`, pull loop with directives, checkpoint after
  durable apply. Bootstrap is marked complete only after the final
  page + reconciling delta + checkpoint acknowledgement.
- `RowApplier` — registry allow-list validation, unknown/sensitive
  field rejection, pending-row protection with conflict recording,
  tombstone deletes, A2 table mapping.
- `OutboxWriter`/`OutboxProcessor` — same-transaction data+outbox,
  coalescing, create-then-delete cancellation, dependency gating,
  batch caps (50 ops / ~512 KB), per-operation ack handling
  (applied/duplicate/conflict/rejected/deferred), stable operation
  UUIDs for idempotent replay, exponential backoff 30 s → 1 h.
- `NativeSyncWorker`/`SyncScheduler` — WorkManager one-time
  (APPEND_OR_REPLACE, fixing the legacy KEEP dirty-edit issue) and
  30-minute periodic backstop, CONNECTED constraint, no battery
  constraint on upload.
- `SyncStatus`/`SyncManifestStore` — honest counts/last-sync/phase
  from durable state; bootstrap manifest for progress and READY checks.

## Honest gaps

- Server push (S7) is not built: with the flag on but no server
  capability, operations stay queued and status never claims synced.
  No production path fakes a server acknowledgement.
- Device-token unwrapping is a seam (`DeviceTokenProvider`); the
  default provider returns null, so the worker no-ops until
  provisioning (A7) wires A4 key material. No plaintext fallback.
- A2 schema gaps: `admission_number_settings` has no table (reported
  unmapped, blocks READY as PARTIAL_SCOPE in A7); some registry fields
  (term-note days/conduct, mark-control detail flags, school-profile
  extras, learner roll/cohort) are hash-verified but not
  column-stored. Schema v2 follow-up.
- Structured DB encryption decision (design 4.3) still pending; do not
  enrol real accounts until it lands.

## Tests

Unit: canonical JSON/hash vectors, backoff, contract fixtures
(capabilities/bootstrap/pull/push/error envelope), legacy payload
unwrap. Instrumentation (API 23): disabled no-op, interrupted
bootstrap resume, completion only after delta+checkpoint, push
conflict preservation, auth failure preserving the outbox, push
unavailable leaving work queued.
