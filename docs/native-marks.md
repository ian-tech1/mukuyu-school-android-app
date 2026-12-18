# Phase 2 — Native marks (pilot)

Stacked on A8 (conflict UX), which stacks on PR #30 (`feat/sync-engine`).
Flag-gated/inert: the shell (A6) must route here after provisioning
(A7); nothing launches this yet. No offline-ready claim.

## What exists

- `MarksCalculator` — verified formulae: missing marks excluded, never
  zero; seeded bands EE1 90 / EE2 75 / ME1 58 / ME2 41 / AE1 31 /
  AE2 21 / BE1 11 / BE2 1 (synced grading bands override the seed when
  present); totals/averages over recorded marks only; competition
  positions (1, 2, 2, 4) on average; learners with no marks unranked.
- `MarksPolicy` — offline lock/deadline/assignment enforcement: passed
  deadline blocks everyone; entry-closed blocks new marks; edit-closed
  blocks edits; teachers must be assigned (subject assignment, or
  class assignment with no subject); admin/super_admin bypass
  assignment only; unknown mark-control fails closed. Assignment rows
  are matched on staff_id = account id (A5 registry shape); verify
  against S7 when it lands. Server re-checks on push.
- `MarksRepository` — class sheet (one roster+marks query), save writes
  marks + outbox in one Room transaction, validation of the whole
  sheet before anything saves, blank = missing (clearing queues a
  delete + tombstone), merit list across subjects for class/exam.
- `MarksEntryView` — learner sheet with grade + waiting-to-send badge,
  48dp fields, TalkBack labels, merit summary. Class/subject/exam/year/
  term selection is supplied by the shell as a `Selection`.

## Tests

Unit worked examples (band boundaries, missing-excluded average,
tie positions, policy matrix). API 23 instrumentation: save is atomic
with outbox, locked entry queues nothing, blank clears via delete op,
merit list ordering.

## Gaps

Shell selection UI wiring, report PDF, subject remarks/term notes
entry, and S7 server push. Do not enrol real accounts until the
structured-DB encryption decision lands.
