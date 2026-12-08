# Mukuyu Junior School — Native Android Rebuild Scope

## Objective

Replace the Android school portal's ordinary WebView workspace with native Android screens for every role-gated school view while preserving the existing desktop-mode WebView as a compatibility/fallback path during migration. The native workspace must use the same authenticated school account, preserve role and learner-scope authorization, store approved local data in encrypted Room, queue only validated supported mutations, synchronize automatically when connectivity returns, and preserve server/local versions for conflicts.

The attached `pasted_content.txt` is not itself a native rebuild. It proposes a JavaScript bridge and generic form interception. It is not applied as written because arbitrary form interception can queue unsupported actions, uses placeholder school/actor identifiers, cannot preserve endpoint-specific validation, and could make a live-only action appear successful. Its useful ideas—durable queue status, automatic retry, and desktop presentation—will be implemented through explicit native contracts instead.

## Current portal views to rebuild

1. Overview
2. Learners
3. Enter marks
4. Analysis
5. Report cards
6. Mark lists
7. Students progress
8. Staff
9. Mail log
10. Notifications
11. Newsletters
12. Timetable
13. School Services
14. Parents Feedback
15. Settings
16. My results

Visibility remains role-controlled by the server-provided workspace and must not be inferred only from client-side labels.

## Native architecture

- `NativePortalActivity`: authenticated native host with the school header, period selector, status/readiness indicator, drawer/tab navigation, and back-stack behavior.
- One native fragment or view controller per portal view, with shared loading/error/empty/offline/conflict components.
- `NativePortalRepository`: online API client plus Room-backed local-first read/write repository.
- `NativeSyncCoordinator`: WorkManager coordinator for snapshot refresh, queued mutations, retry/backoff, idempotency, and conflict preservation.
- `NativeSessionStore`: encrypted session/token state with logout/revocation handling. No website password is stored in the offline database.
- `NativeWorkspaceMapper`: strict server DTO validation and mapping into role-scoped local entities. Unknown or unauthorized records are rejected rather than rendered.
- Existing `MainActivity` WebView remains available behind a migration/fallback flag until native parity is proven; it remains the normal fallback, not a second offline dashboard.

## Offline capability policy

### Safe local-first reads

Overview metrics, approved learner records, academic setup, marks, report-card inputs, student progress, timetable snapshots, school events, homework data, and explicitly authorized service records may be shown from the last validated Room snapshot.

### Queueable mutations

Only endpoint-specific native commands with a schema, authorization scope, idempotency key, base revision/hash, and conflict policy may be queued. Initial candidates are marks, daily attendance, homework progress, school events, learner notes, and explicitly supported service records after their server contracts are confirmed.

### Live-only or pending actions

Payments, SMS, email delivery, external notifications, password changes, account provisioning, backup email, music/catalog providers, and other provider-dependent actions remain online-only. Offline submission must clearly say pending/unavailable and must never claim external delivery or acceptance.

## Conflict rules

Important academic records do not use blind last-write-wins. Each queued mutation carries the server revision/hash observed by the device. The server returns accepted, rejected, or conflict outcomes. Conflicts retain local and server versions, show the affected native record, and require an explicit safe choice or server-side resolution. A failed sync never deletes the local queue.

## Delivery stages

### Stage 1 — Native foundation

Create the activity/navigation shell, session handoff, role-aware tab registry, shared status/error components, Room schema additions, typed API client, and feature flags. No existing production WebView flow is removed.

### Stage 2 — Read-only parity

Implement Overview, Learners, Analysis, Report cards, Mark lists, Students progress, and My results using validated local snapshots plus online refresh. Add screenshot/accessibility and role-scope tests.

### Stage 3 — Academic editing

Implement Enter marks, daily attendance, notes, and conflict review with explicit mutation contracts, idempotency, queue persistence, reconnect sync, and migration tests.

### Stage 4 — Administration and communication

Implement Staff, Mail log, Notifications, Newsletters, Parents Feedback, and Settings. Keep external delivery and account/security actions online-only unless a native endpoint explicitly confirms safe local-first semantics.

### Stage 5 — Timetable and School Services

Implement Timetable and all role-gated School Services sections, including attendance, homework, events, guardian contacts, meeting requests, absence requests, support records, emergency profiles, and audit views. Sensitive partitions require separate authorization and encryption rules.

### Stage 6 — Cutover and release validation

Run online/offline/restart/reconnect/conflict tests for every supported module, clean install and upgrade tests from the existing release, Android 6 compatibility tests, release signing checks, and retrieval of a permanent signed APK. Do not claim Redmi 14C physical testing unless performed.

## Acceptance requirements

- Native tabs preserve the same labels, role gating, forms, business rules, and server authorization.
- No separate ordinary “Offline school data” dashboard is introduced.
- Users never manually switch online/offline modes.
- Local reads and supported writes survive process death and restart.
- Reconnect synchronization is automatic and idempotent.
- Conflicts are visible and never silently overwritten.
- Unsupported live-only actions are clearly marked pending/unavailable.
- Every release is committed, built, signed, checksum-verified, and published for retrieval.
