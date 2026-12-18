# Android integration tranche (stage-android3)

Local staging only; nothing here has been built or run. All flags stay
off by default and enrolment is unchanged. No offline-ready claim.

## Files

- `learners/LearnersModule.java` - shell adapter (reflective contract:
  public class, public no-arg constructor, `ShellTabModule`).
- `reports/ReportsModule.java` - same contract for report cards.
- `sync/SyncEngine.java` - full replacement with the page-transaction
  integrity fix (see below).
- `androidTest/.../sync/SyncEngineInstrumentedTest.java` - full
  replacement adding two integrity-rollback tests.

Apply order: stage-android + stage-android2 + stage-android3 together
(the modules compile against shell classes from stage-android2 and
learner/report classes from stage-android). SyncEngine + its test are
independent of the other two stages and can land alone.

## Learners wiring (complete for the staged view contract)

- Enrolled: grades from `gateway.loadStructure`, streams aggregated
  across grades labelled "Grade - Stream" (the view has no
  grade-change callback; `LearnerRepository` rejects a stream outside
  the chosen grade), database from `gateway.loadDatabase`,
  `LearnerRepository(db, accountId, schoolId, LearnerFlags.fromContext)`.
- Search (initial + on demand), detail, register, edit, archive all
  run on `gateway.runBackground`; callbacks update the view on the
  main thread. Possible-duplicate refusals reveal the view's
  confirmation box. Archive asks for confirmation first. Selection is
  written back to `ShellModuleContext.selection`.
- Flag off / shell read-only / parent / student: read-only
  search+detail, form hidden, writes refused in the adapter and in
  the repository. Not enrolled: honest message + portal fallback.
- Still blocked server-side before `LearnerFlags` can be enabled
  (from stage-android docs): learner archive/delete rejected by
  native-sync push, `guardian_contacts` not a sync entity, roll has
  no structured column.

## Reports wiring (complete except two documented gaps)

- Enrolled + `ReportFlags` on: years/terms/exams/grades from
  `loadStructure`, streams aggregated as above, learners from
  role-scoped `LearnerRepository.search` (not the gateway's unscoped
  search), generation via `ReportRepository.individual/wholeClass` +
  `ReportPdfWriter.write` on the background executor, then
  preview/open/share/print/save-to-Downloads via `ReportFileActions`.
  Legacy storage permission (API 23-28) is requested and the user is
  told to tap again; nothing is written elsewhere silently.
- Flag off / not enrolled: honest message + portal fallback.
  Shell read-only routing does not block generation (reads replica,
  writes cache PDF only, queues nothing); role scoping is enforced by
  `ReportRepository`.
- Gap 1 - positions: cohort completeness is never asserted (manifest
  counts are account-wide, not per-stream; sync scope per role is not
  exposed to the shell), so positions/period averages are omitted and
  disclosed in the ready message and on the card. Needs a
  scope-completeness signal from bootstrap/manifest per stream/grade.
- Gap 2 - "Save as..." (SAF): `ShellModuleContext` has no
  activity-result channel and `NativeShellActivity` does not forward
  `onActivityResult`, so the button explains and points at Save to
  Downloads instead of launching a picker whose result would be
  dropped. Needs a small shell change, then
  `ReportFileActions.copyToUri` off the main thread.
- No logo bitmap (none in the replica); branding text only.

## SyncEngine integrity fix

Both page transactions (bootstrap, pull) caught `IntegrityRuntime`
inside the row loop, persisted the error, and continued: rows applied
before the failure committed with the page and the cursor advanced
past partly-stored data (bootstrap cursor / pull `nextSeq`), so the
failed rows would never be retried. The fix removes the in-loop
catch so integrity failures escape `runInTransaction` and roll the
whole page back; `syncNow` records `INTEGRITY_FAILED` (now also
`transientFailure=false` on the runtime path) and the persisted
cursor still points at the failed page. Bootstrap applied-counts are
accumulated locally and merged into the manifest only after commit,
so a rolled-back page cannot inflate persisted counts.

New instrumented tests (written, not run):
`bootstrapIntegrityFailureRollsBackPageAndKeepsCursor` (good row then
bad-row-hash row; asserts grade absent, cursor null/0, manifest
applied 0, then whole-page retry completes) and
`pullIntegrityFailureRollsBackPageAndKeepsCursor` (good change then
bad-hash change with nextSeq 99; asserts change absent, cursor stays
12, retry succeeds). Page hashes in the fixtures are computed over
the corrupted hashes, so only row-level integrity catches them.

## Stage overlap / conflict check

- stage-android vs stage-android2: **no path overlaps** (disjoint
  file sets; learners/reports vs shell/structured/acceptance).
- Staged files that replace clone files (review as modifications,
  not additions): stage-android `res/xml/file_paths.xml` (adds
  `reports/` cache path); stage-android2 `shell/NativeShellActivity`,
  `shell/ShellFlags`, `shell/DenseTableView`, `shell/SyncStatusView`,
  `res/values/styles.xml`. stage-android3 replaces
  `sync/SyncEngine.java` and its instrumented test.
- All `com.mukuyujuniorschool.portal.*` imports in stage-android +
  stage-android2 resolve to clone classes; DAO methods, nested types
  (`MarksCalculator.Band/LearnerResult`, `MarksRepository.Entry/
  SaveResult`, `AttendanceRepository.RegisterRow/SaveResult`,
  `ConflictResolver.Counts`, `ReadinessVerifier.ReadyReport`),
  `BrandTokens` fields, `ShellTabs.visibleFor/byRouteKey`,
  `SyncStatusFormatter` methods, `NativeDatabaseFactory.create`,
  `OutboxWriter`/`SyncEntityRegistry.entityKey` all exist in the
  clone (text grep). Manifest already declares NativeShellActivity,
  PdfViewerActivity, FileProvider authority and
  WRITE_EXTERNAL_STORAGE (maxSdk 28); androidx.core/room/test deps
  are present. No missing symbols found by text inspection - but
  nothing was compiled, so CI is the first real check.
- Cross-stage compile dependency: stage-android3 modules need both
  earlier stages; stage-android2 shell loads them reflectively, so it
  compiles without them, and stage-android compiles without the shell.
