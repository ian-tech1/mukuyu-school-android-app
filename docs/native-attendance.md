# Phase 2 — Native attendance (pilot)

Stacked on native marks, which stacks on A8, which stacks on PR #30
(`feat/sync-engine`). Flag-gated/inert until shell routing after
provisioning. No offline-ready claim.

## What exists

- `AttendanceCalculator` — supported statuses present/absent/late/
  excused; attended = present + late; **fraction-only reporting**
  ("18/20 attended") — no attendance percentage exists in the school
  system and none is invented here.
- `AttendanceRepository` — class/date register in one roster+marks
  query; save writes rows + outbox in one Room transaction; unsupported
  statuses and future dates rejected before anything saves; unmarked
  learners stay unmarked (never defaulted absent); daily summary and
  per-learner historical range/summary.
- `AttendanceRegisterView` — tap-to-cycle status per learner,
  mark-all-present, live fraction summary, 48dp targets.

## Tests

Unit: fraction wording, status cycle, unknown-status handling.
API 23 instrumentation: atomic save+outbox, future/unsupported
rejection queues nothing, daily + historical fraction summaries.

## Gaps

Shell class/date selection wiring, term-note days present/expected
derivation (report cards), S7 server push. Report PDF and learners
CRUD are NOT in this tranche.
