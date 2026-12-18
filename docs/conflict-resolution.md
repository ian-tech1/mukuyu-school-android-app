# A8 — Conflict UX and push client wiring (Phase 2 pilot start)

Stacked on PR #30 (`feat/sync-engine`, A5). Flag-gated and inert: nothing
constructs these classes in production until provisioning (A7) enables
native sync and the shell (A6) routes to the sync centre. No
offline-ready claim; the APK still cannot purely work offline.

## What exists

- Push itself is the A5 `OutboxProcessor` against the frozen S7 contract
  shape (`POST /api/native/v1/sync/push`, per-operation
  applied/duplicate/conflict/rejected/deferred). It only sends when the
  local push flag AND server `features.push` both allow; otherwise work
  stays queued. This PR adds the user-facing half:
- `ConflictPresenter` — field-by-field "yours vs school system" wording,
  server-delete explanation, honest counts line. Pure, unit-tested.
- `ConflictResolver` — open-conflict list, pending/failed/conflict/blocked
  counts, retry-failed requeue, and the two resolutions:
  - **Keep mine**: rebase the queued operation on the conflict's server
    version/hash (operation UUID retained, so replay stays idempotent)
    and re-queue as pending. Pull-side conflicts (no queued operation)
    rebuild a full-row payload from the local table for marks,
    daily_attendance and learners; anything else fails closed with a
    human message instead of pushing a partial row.
  - **Use school system**: apply the server row through the A5
    `RowApplier` allow-list (key fields filled from the entity key;
    partial conflict data is not hash-verified — full rows are verified
    on the next pull), discard the queued local operation, mark the
    conflict resolved. A server delete tombstones the local row.
- `SyncCentreView` — counts, "Retry sending now", conflict list with
  48dp keep-mine / use-school-system actions, text never colour alone.

## Tests

Unit: presenter wording/counts. API 23 instrumentation: push conflict via
fake transport -> keep mine -> re-push applies exactly once with the new
base; use-server discards local change and applies server value;
retry-failed requeues. Fake transport only in tests; no production path
fakes a server acknowledgement.

## Gaps

Shell routing to the sync centre (A6/A7), server S7 push itself, and
conflict payloads for entities beyond marks/attendance/learners on the
pull side. Structured-DB encryption decision still pending — do not
enrol real accounts yet.
