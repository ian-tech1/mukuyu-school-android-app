# Local-first outbox integration plan

## Objective

Integrate the existing `local_first_operations` Room table into the Android synchronization path without breaking the established mark queue, account binding, conflict handling, migrations, or offline startup behavior.

The result should make generic Android local-first operations durable across process death, app restart, device restart, connectivity changes, and temporary server failures. Operations must be sent only after normal authenticated enrollment. The implementation must never silently discard a pending operation or treat an unsupported server response as success.

## Current state

The Android module currently has two queues:

1. `offline_pending_operations` stores the established mark-change contract. `OfflineSyncWorker` reads this queue through `OfflineCacheStore.getSyncChanges()`, sends it as the `/api/offline-sync` `changes` array, and applies `applied` and `conflicts` responses through `applySyncResult()`.
2. `local_first_operations` stores a more general encrypted outbox. `OfflineCacheStore.enqueueLocalFirstOperation()` writes an operation with a UUID, actor, school, entity, kind, encrypted payload, base revision/hash, status, retry count, and timestamps. The DAO already provides due-operation selection, status updates, acknowledgement pruning, and status counts.

The generic outbox is not currently read by `OfflineSyncWorker`. It is therefore durable but not transported. The first implementation must not assume that the existing server endpoint accepts the generic row shape. The backend contract must be confirmed before enabling transmission.

## Contract decision before coding

Confirm whether the existing `/api/offline-sync` endpoint accepts a versioned generic operation envelope. The preferred request shape is:

```json
{
  "changes": [
    {
      "operationId": "uuid",
      "schoolId": "school-id",
      "actorId": "actor-id",
      "entityType": "attendance",
      "entityId": "learner-term-day-id",
      "kind": "update",
      "payload": { "...": "..." },
      "baseRevision": 12,
      "baseHash": "sha256-or-null"
    }
  ],
  "localFirstOperations": [
    {
      "operationId": "uuid",
      "schoolId": "school-id",
      "actorId": "actor-id",
      "entityType": "attendance",
      "entityId": "learner-term-day-id",
      "kind": "update",
      "payload": { "...": "..." },
      "baseRevision": 12,
      "baseHash": "sha256-or-null"
    }
  ]
}
```

The exact property name should follow the server contract. Do not send generic operations under the existing mark `changes` field unless the server explicitly documents that it accepts and validates them. If the server contract cannot be changed in this Android-only task, keep generic operations persisted locally and expose a clear `transport unavailable` state rather than pretending they synchronize.

The response must identify each generic operation by `operationId` and return one of:

- `applied`: the server accepted the operation and provides the resulting record or revision/hash.
- `conflict`: the server rejected the operation because its base revision/hash is stale and provides the current remote record/revision/hash.
- `rejected`: the server rejected the operation as invalid, unauthorized, or unsupported and provides a safe user-facing reason plus a diagnostic code.
- `retryable`: the server or a transport layer requests a later retry.

An HTTP success response without an explicit result for every transmitted operation must be treated as incomplete and must not delete any outbox row.

## Phase 1: model and validation boundaries

### 1. Add a typed Android transport model

Create an Android-only `LocalFirstSyncChange` model or equivalent helper that converts `LocalFirstOperationEntity` into the JSON contract. It should:

- Require a non-empty operation UUID, school ID, actor ID, entity type, entity ID, and kind.
- Decrypt and parse the payload only inside the synchronized `OfflineCacheStore` boundary.
- Preserve `baseRevision` and `baseHash` exactly.
- Include no bearer token, password, or Keystore material in the operation payload.
- Reject malformed or oversized payloads before network submission.
- Include an explicit protocol version so future entity contracts can coexist safely.

Validation should use an allowlist of entity types and operation kinds. Unknown types must remain pending with an unsupported-contract status or be moved to an explicit rejected state. They must not be sent as arbitrary JSON.

### 2. Bind every operation to the current account

Before selecting generic operations, verify that each row belongs to the currently authorized actor and school. The worker should:

- Load and validate the encrypted authorized workspace.
- Derive the actor identity from that workspace, not from untrusted UI input.
- Select only rows whose `actor_id` and `school_id` match the enrolled workspace.
- Treat an actor mismatch as a permanent local safety error. Preserve the row and do not transmit it.
- Avoid switching accounts while either queue contains pending or conflict rows.

This check must happen again before applying the server response because the account may change while the request is in flight.

## Phase 2: DAO and store operations

### 3. Add transactional outbox methods

Extend `OfflineCacheDao` with methods that support a complete attempt lifecycle:

- `getDueLocalFirstOperations(now, limit)` already exists and should be used.
- Add an atomic claim operation, such as `claimLocalFirstOperations(operationIds, attemptAt)`, so two worker executions cannot submit the same rows concurrently.
- Add `markLocalFirstOperationRetryable(...)` with incremented attempts, next-attempt time, and safe error code.
- Add `markLocalFirstOperationRejected(...)` with a durable rejected status and diagnostic code.
- Add `markLocalFirstOperationConflict(...)` that stores encrypted remote/base information without replacing the local payload.
- Add `acknowledgeLocalFirstOperation(...)` or a batch equivalent.
- Retain `pruneAcknowledgedLocalFirstOperations()` as a separate cleanup operation.
- Add counts for pending, retryable, conflict, rejected, and in-flight states for UI status.

The claim and response application must be Room transactions. A crash before the response is applied must leave the row retryable or in-flight with a recoverable timeout. It must never leave an operation permanently invisible.

### 4. Extend `OfflineCacheStore` with safe queue APIs

Add synchronized store methods that keep decryption and actor checks out of the worker’s direct DAO code:

- `getDueLocalFirstChanges(actorId, schoolId, now, limit)`.
- `markLocalFirstAttemptStarted(...)`.
- `applyLocalFirstSyncResults(actorId, requestToken, results, receivedAt)`.
- `resolveLocalFirstConflict(operationId, choice)`.
- `retryLocalFirstOperation(operationId)`.
- `discardLocalFirstOperation(operationId)` only after explicit user confirmation.

`applyLocalFirstSyncResults()` must verify the bearer token still belongs to the same actor, verify every response ID, and apply only rows from the current actor/school. It must preserve the original local payload and base hash for conflict review.

## Phase 3: worker integration

### 5. Read both queues without changing mark behavior

Update `OfflineSyncWorker.doWork()` in this order:

1. Check validated network connectivity.
2. Open the encrypted Room store.
3. Load and validate the authorized workspace.
4. Obtain the actor-bound enrollment token.
5. Read the existing mark changes using `getSyncChanges()`.
6. Read a bounded batch of due generic operations.
7. If both queues are empty and the snapshot is fresh, return success.
8. Claim the selected generic operations before creating the request.
9. Send the existing mark changes and generic changes in the agreed contract.
10. Parse and validate the complete response.
11. Apply mark snapshot/conflict results through the existing path.
12. Apply generic acknowledgements/conflicts/rejections in the same authenticated account check.
13. Record a completed, completed-with-pending, or failed status.

Use a bounded batch size, such as 50 generic operations, to keep request size and retry cost predictable. Keep the mark queue and generic queue independently identifiable in diagnostics.

### 6. Preserve retry semantics

Use the following response behavior:

- Network timeout, DNS failure, HTTP 408, HTTP 429, and HTTP 5xx: mark claimed generic rows retryable with exponential backoff and return `Result.retry()`.
- HTTP 401 or an invalid enrollment token: clear only the token, preserve all queues and cached records, record the failure, and return success so WorkManager does not retry indefinitely. Normal authenticated reopening must re-enroll.
- HTTP 403: preserve data and mark the affected operation rejected or authorization-blocked. Do not clear the database.
- Malformed response or missing per-operation result: preserve all claimed rows and retry after recording a safe diagnostic.
- Applied operation: mark acknowledged only after its `operationId`, actor, and result hash/revision are validated.
- Conflict: retain local payload and base metadata, store remote data encrypted, mark conflict, and exclude it from automatic replay.
- Permanent validation rejection: mark rejected with a safe code and keep the original payload for inspection or explicit deletion.

A conflict must not be automatically overwritten by the remote record. A rejected operation must not be retried forever.

### 7. Avoid duplicate submission

The UUID `operationId` is the idempotency key. The worker must reuse the same ID on every retry. It must not generate a new ID while replaying an existing row.

The server must treat a repeated operation ID as idempotent. If the server cannot provide idempotency, the Android implementation must not claim exactly-once behavior; it should document at-least-once delivery and use base revision/hash conflict checks.

The existing `KEEP` unique-work policy should remain. Connectivity callbacks, app launch, periodic work, and local edits should all request the same unique work. Claiming rows in Room provides an additional process-level guard.

## Phase 4: snapshot and local overlay behavior

### 8. Define how generic applied records update local data

For entities represented inside the encrypted academic snapshot, an applied response should update the corresponding snapshot row in the same transaction as outbox acknowledgement. The merge must be entity-specific and validate the resulting snapshot before encryption.

For module caches stored inside the authorized workspace envelope, an applied response should update only the matching module cache and preserve unrelated module data.

If an entity has no Android local representation yet, acknowledge it only if the server response explicitly confirms durable application and the user can still see the operation history. Do not silently claim that a record is locally synchronized when Android has nowhere to store the resulting server state.

Remote refreshes must overlay the latest server data while preserving still-pending local operations. The merge order should be:

1. Start with the validated server snapshot.
2. Apply acknowledged server results.
3. Reapply still-pending local operations whose base/conflict state remains valid.
4. Keep conflict and rejected records out of the automatic overlay unless the user explicitly resolves them.
5. Validate the complete merged snapshot.
6. Commit encrypted snapshot, workspace, and queue changes atomically.

## Phase 5: UI and recovery behavior

### 9. Expose accurate queue status

Update the native offline status text and offline data screen to distinguish:

- Pending mark changes.
- Pending generic local-first operations.
- Synchronizing.
- Conflicts requiring review.
- Permanently rejected operations.
- Generic operations waiting for a backend transport contract.
- Last successful synchronization and last failure code.

Do not describe a generic operation as synchronized merely because it was written to Room.

### 10. Add explicit conflict and rejection review

Create an Android-only review surface for generic operations. It should show:

- Entity and record identifier.
- Local value and timestamp.
- Server value and server revision/hash when available.
- Safe rejection reason when applicable.
- Actions to keep the phone value, accept the server value, retry, or discard after confirmation.

The resolution action must update the base revision/hash before replaying a retained local value. It must never bypass normal actor authorization.

## Phase 6: migrations and compatibility

### 11. Preserve existing Room versions

Do not rewrite or remove `MIGRATION_5_6`, which created `local_first_operations`. Add a new Room migration only when the entity schema changes, such as adding:

- `claimed_at` or an equivalent lease timestamp.
- `protocol_version`.
- `last_error_code` separate from user-facing text.
- Encrypted conflict payload or remote revision fields.

All new columns should have safe defaults or be nullable so existing rows survive migration. Add migration tests from every supported prior version.

### 12. Handle legacy actor bindings separately

The existing `6 → 7` migration leaves older token/snapshot actor hashes null. Before relying on the generic worker, resolve this compatibility issue so an app update does not make valid legacy authorization unusable. The safe options are:

- Backfill actor hashes from the single validated authorized workspace when the relationship is unambiguous; or
- Preserve the encrypted rows but mark them as requiring one normal authenticated refresh, and document that behavior in the update-recovery UI.

Do not infer an actor from an unverified token or from a foreign backup.

## Testing plan

### Unit tests

Add tests for:

- Entity/kind/payload validation.
- JSON serialization and omission of sensitive fields.
- Stable operation IDs across retries.
- Actor and school mismatch rejection.
- Response completeness validation.
- Applied, retryable, conflict, and rejected result mapping.
- Base revision/hash conflict behavior.
- Unknown entity type handling.
- Oversized payload rejection.

### Room/instrumentation tests

Add tests for:

- Generic operation persistence after reopening `OfflineCacheStore`.
- Claiming prevents duplicate selection.
- Crashed/in-progress operations become retryable after lease expiry.
- Acknowledgement removes only the matching operation.
- Conflicts preserve local payload and encrypted remote payload.
- Rejected operations remain visible and are not retried.
- Account switching cannot transmit another actor’s operation.
- Migration from Room version 6 preserves existing generic rows.
- Key loss preserves generic rows and cached records.
- Corrupted generic payload does not delete the queue.
- Snapshot and generic queue changes commit atomically.

### Worker tests

Use a fake HTTP transport or injectable `SyncTransport` rather than testing against the live portal. Verify:

- Mark and generic queues can be sent in one request.
- A partial response does not acknowledge unreported rows.
- HTTP 401 preserves queues and clears only the token.
- Retryable errors use WorkManager retry.
- Conflicts do not loop automatically.
- Periodic and connectivity-triggered work do not duplicate submissions.

### Device/CI tests

Run the Android validation and build workflows in GitHub Actions. On a physical Redmi 14C running Android 16, verify:

- Offline edit, force-stop, reboot, reconnect, and automatic replay.
- Network switching between Wi-Fi and mobile data.
- App update with pending generic operations.
- Keystore key deletion and reauthentication recovery.
- Backup/device transfer exclusion.
- Screen-lock offline unlock behavior.

## Rollout and safeguards

1. Ship the transport model and read-only queue diagnostics first.
2. Enable generic transmission only for entity types with a confirmed server contract.
3. Keep the feature behind a server-advertised capability or protocol version.
4. Limit the initial batch size and monitor conflict/rejection counts without logging payloads or tokens.
5. Keep the existing mark path unchanged until generic acknowledgements and conflicts pass CI and device tests.
6. Never clear the database automatically as a recovery strategy.
7. Provide a safe manual retry and explicit discard action for permanently rejected operations.

## Acceptance criteria

The implementation is complete when:

- Every supported generic local-first operation is encrypted, actor-bound, durable, and selected by the worker.
- The worker sends the same operation ID on every attempt and the server response is validated per operation.
- Applied operations are acknowledged exactly once from the Android outbox, conflicts remain reviewable, and permanent rejections do not retry forever.
- Mark synchronization continues to work without behavior regression.
- App restart, process death, device restart, network switching, update migration, key loss, and corrupted ciphertext preserve pending data.
- Offline status accurately distinguishes durable local storage from server synchronization.
- Android CI passes, and physical Android 16 testing records actual results.
- If the backend does not support the generic contract, the app clearly reports that generic operations are stored locally and are awaiting transport support rather than claiming automatic synchronization.

## Android transport boundary

Android Room is the local source of truth for encrypted cache rows and pending operations. Android must not connect directly to Neon or embed `DATABASE_URL`; all synchronization goes through the authenticated HTTPS `/api/offline-sync` route, whose server-side transaction is the Neon integration boundary. One-time and periodic WorkManager executions are serialized in the Android process so a local outbox row cannot be claimed by both schedules at once.
