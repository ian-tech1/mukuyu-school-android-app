# SYNC/AUTH tranche — 2026-12-24

Base `cce4d3b` (2.0.408.1). Local commit only; no merge/upload/release
in this tranche. No marks/reports/MainActivity files touched. No
private data, credentials, or production database used.

## Fixed (confirmed in source)

| Area | Defect | Fix |
|---|---|---|
| Account-switch isolation | Password provisioning stored the new enrolment and revoked the previous account without checking its outstanding work, stranding queued changes unsyncable; enrol/revoke/profile/snapshot were separate writes; `resume()` synced a revoked account | Switch refused (`ACCOUNT_SWITCH_BLOCKED`, new token logged out, nothing stored) while a different enrolled account has any outbox row, unfinished upload, or open conflict; enrolment store is one transaction; resume refuses revoked/missing enrolment; engine now receives the stored school id instead of `""` |
| Re-bootstrap sweep | Re-bootstrap upserted current rows but delta from the snapshot seq can never deliver pre-snapshot deletes, so server-deleted/scoped-away clean rows lingered forever and counted toward readiness | Bootstrap records delivered keys per page in an account-scoped `bootstrap_seen` table (no Room schema change); on manifest completion, clean non-tombstone rows for manifest entities not in the snapshot are tombstoned. Dirty rows never swept; legacy pages-complete state with no seen keys sweeps nothing; seen keys clear only at checkpoint/reset |
| Pull hash/causality | Duplicate seq, unknown op, missing entity/key, fractional seq/version, missing epoch were skipped/coerced while the cursor advanced; a different-epoch delta applied onto local rows; stale-version upserts/deletes downgraded newer rows; hash-null server change against a dirty row was silently skipped with no conflict | Client rejects those pages whole (`SYNC_PAGE_INVALID`/`SYNC_CURSOR_INVALID`); bootstrap counts/epoch/snapshot/row version strictly integral; epoch mismatch resets to re-bootstrap before applying; version-regression upsert/delete is a no-op; hash-null newer version against a dirty row records a conflict |
| Outbox starvation / exactly-once | 500 dependency-blocked rows filled the due-fetch window and starved later independent ops every run; one server-deferred or unacked op stopped draining its whole run; duplicate ack entries last-won; an ack naming a different entity/key could delete/stamp the wrong operation | `dueOutbox` excludes dependency-blocked rows in SQL (and `hasDueWork` likewise); deferred/no-ack ops are future-scheduled and draining continues (run still flagged transient); first ack wins; entity/key-mismatched ack is treated as no-ack and retried |
| Status honesty | Bare 401/409/426 with generic `INTERNAL` body persisted as `INTERNAL`, so status showed transient error instead of auth/rebootstrap/upgrade; `INVALID_CREDENTIALS` not mapped to `AUTH_REQUIRED` | `ApiException.effectiveCode()` classifies by HTTP status when the code is generic/missing (specific server codes preserved); engine/outbox persist it; `SyncStatus` maps `INVALID_CREDENTIALS` |
| Session renewal | Renewal keyed on `errorCode == null`, so push-unavailable/work-outstanding runs never renewed offline authorisation despite authenticated pull/checkpoint; `recordServerContact` could move the window backwards; clock rollback extended cached sessions | `SyncOutcome.serverContactConfirmed` set on authenticated bootstrap/pull/checkpoint success; worker and provisioning renew on it; renewal is monotonic and rejects non-positive times; cached-session expiry is judged against the latest observed wall time |

## Tests added

- Unit: `SyncAuthTrancheTest` (strict pull/bootstrap rejection,
  effective-code classification, ack identity, sweep key mapping);
  `CachedSessionTest` monotonic renewal + clock-rollback session expiry.
- Instrumented: re-bootstrap sweep keeps dirty rows, dependency-blocked
  queue does not starve independent work, pull epoch mismatch
  re-bootstraps, account switch blocked while enrolled account has work.
- Not run locally: no JDK/Android SDK in this environment. CI
  (unit + API 23 instrumentation) is the gate; do not merge on this
  report alone.

## Remaining server-contract gaps (need mukuyujs confirmation)

1. Push `applied`/`duplicate` results may omit `version`/`hash`; the
   operation is pruned and the row marked clean with the old base
   identity, so the next edit can conflict. Server should always return
   the new version+hash (and `seq`) for applied/duplicate, including
   deletes. Client deliberately does not block on this yet (would wedge
   the queue if the server never sends them).
2. `dataScopeVersion` change semantics: client adopts a changed scope
   version on pull without re-bootstrap. If a scope change can shrink
   or grow the row set, the server must send `rescope_required`/409
   (client honours both); confirm it always does, or the client should
   re-bootstrap on scope-version change.
3. Field-merge auto-merge on push (`tryFieldMerge`) still bypasses
   explicit conflict resolution server-side; needs Ian-approved
   production change to disable for explicit conflicts.
4. Settings/staff/timetable-edit/marks-approve/compose/Learners
   logins/report-code/QR `publicCode`/mail-log have no safe offline
   queue contract yet; they remain online-only/labelled, not queued.
5. Bootstrap manifest should list every registry entity (including
   zero counts): the sweep only covers manifest entities, so an
   entity omitted from counts cannot be swept.
6. Token rotation directive (`rotate_token`) is surfaced in the
   outcome but no refresh/rotation is performed by the worker;
   confirm the server contract for `auth/refresh` before wiring it.
