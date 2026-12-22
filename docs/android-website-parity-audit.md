# Android ↔ website parity audit (source-to-source)

Date: 2026-12-22. Slice D (docs/audit only; no code changed).

- Android: this clone (`parity8-d`), parity8 tranche on `main` `9fbb4fc`
  (HEAD `7c929b2`). Paths below are relative to the Android repo root;
  Java package prefix `app/src/main/java/com/mukuyujuniorschool/portal/`
  is abbreviated `…/portal/`.
- Website: read-only clone `master-web`, `mukuyujs` @ `ae19777`.
  Paths are relative to that repo root (`src/…`, `migrations/…`).
- Method: direct source inspection of both trees — sync registry and
  payload allow-lists, `RowApplier`/Room entities, outbox enqueue sites,
  website push validation, report/settings/grading/analysis code.
  No device, live-site, or database evidence is claimed here; visual
  parity is covered by `docs/parity-audit-matrix.md` (2026-12-20, now
  partly stale — see §7 P3) and is not re-audited.
- Status key: **MATCH** = same contract/behaviour in source;
  **PARTIAL** = native surface exists, named pieces missing/divergent;
  **MISSING** = no Android counterpart; **ONLINE_ONLY** = deliberately
  portal-only in Android source; **DIVERGENT** = both sides implement
  it, differently.

## Headline findings (detail in §7)

1. **Registry version skew breaks sync between these two commits.**
   Website registry is **v3, 32 entities**
   (`src/lib/school/sync-registry.ts`: `NATIVE_SYNC_REGISTRY_VERSION = 3`);
   Android declares **v2, 31 entities**
   (`…/portal/sync/SyncEntityRegistry.java`: `REGISTRY_VERSION = 2`,
   sent by `NativeSyncClient`). The server filters bootstrap/pull by
   *entity* for the declared version, but does **not** strip additive
   fields on existing entities: bootstrap sends
   `canonicalRowData(entity, raw)` over the full current allow-list
   (`src/lib/native-sync/bootstrap.ts`) and pull sends the captured
   payload verbatim (`src/lib/native-sync/pull.ts`). Android
   `RowApplier.validateFields` **throws** `IntegrityException` on any
   field not in its allow-list, and `verifyRowHash` hashes only its
   subset. So a v2 Android client receiving current `school_profile`
   (21 fields it does not allow-list) or `term_dates` (`catNote`,
   `greeting`) rows fails integrity and the page rolls back — despite
   the registry comment claiming "older clients ignore unknown
   fields". They do not.
2. **Two Android outbox entities can never push.** Android enqueues
   `term_notes` (`reports/ReportRepository.saveAttendance`) and
   `subject_remarks` (`marks/MarksRepository`), but website
   `PUSHABLE_ENTITIES` (`src/lib/native-sync/push.ts`, 13 entities)
   excludes both; every such operation is rejected
   `ENTITY_NOT_SYNCABLE`. Attendance-and-conduct and custom subject
   remarks saved offline therefore never reach the server.
3. **Offline attendance payload is incomplete.** Android
   `attendance/AttendanceRepository.saveRegister` enqueues
   `daily_attendance` without `yearId`/`termId` (and drops them on
   inbound apply too — `DailyAttendanceEntity` has no such columns).
   Website `prepareAttendance` requires both (`validateDataFields`
   optional set is only `gradeId/streamId/note`), so every offline
   register push is rejected `VALIDATION_FAILED`.
4. **Report-card settings chain is broken at the sync hop** (§6):
   logo, QR/links, term colours, level colours, spotlight/previous/
   attendance/custom-remarks flags, requirements/greeting/home note
   are allow-listed on the website but absent from Android's registry,
   Room schema, and branding bundle; several are then hard-coded
   on-device (custom remarks always on, attendance footnote always
   shown, QR always off, pathway estimate-only).
5. **Unsynced website inputs** with no sync entity at all:
   `term_assessments` (per-period CAT selection), `learner_year_placements`
   (historical grade/stream), timetable studio state (rooms,
   availability, requirements, versions, publish state), Services
   05-log/07/08/09/10 records, appearance/welcome/music settings,
   staff account management. Android either approximates or is
   ONLINE_ONLY for these (§5).

---

## 1. Source-to-source mapping

### 1.1 Shell, navigation, auth

| Website file | Android file | Status |
|---|---|---|
| `src/routes/portal.tsx` (view switch, drawer) | `…/portal/shell/NativeShellActivity.java`, `ShellTabs.java`, `TabRouter.java` | PARTIAL — same 17 staff tabs + family `results`; role gates differ (below) |
| `src/lib/school/model.ts` `visibleViews` (role-access-policy aware) | `…/portal/shell/ShellTabs.java` (hard-coded role arrays) | DIVERGENT — Android ignores `role_access_policy` for tab visibility (analysis/reports/marklists/staff/mail gates are static; deputy/privilege flags not modelled). Policy syncs (§2) but is not consumed for routing |
| `src/lib/school/role-access.ts`, `actor.ts` | `…/portal/structured/PermissionSnapshotEntity.java` (storage only) | PARTIAL |
| `src/components/school/gate.tsx`, `src/lib/auth/*` | `…/portal/shell/ShellLoginView.java`, `offlineauth/*`, `NativeSessionStore.java` | PARTIAL — PIN offline unlock is Android-only; website gate has no equivalent |
| `src/lib/native-sync/auth.ts` (enrol/refresh/revoke) | `…/portal/sync/NativeSyncClient.java`, `provisioning/*` | MATCH (contract), incl. PIN-only `enrollSession` |
| `src/routes/api/native/v1/*` | `…/portal/sync/NativeSyncClient.java`, `HttpSyncTransport.java` | MATCH |
| `src/lib/school/brand.ts`, `src/styles.css`, `school-display.css` | `…/portal/shell/BrandTokens.java`, `PortalPalette.java`, `PortalBackground.java`, `PortalUi.java` | PARTIAL — palettes local-only; website appearance settings do not sync (§5) |
| `src/components/school/logo.tsx`, `seal.tsx` | bundled drawable `mukuyu_school_brand`; `SchoolProfileEntity.logoRef` (never populated from sync) | PARTIAL — uploaded `logoData` does not reach Android (§2) |
| `src/components/school/music-dock.tsx`, `music-studio.tsx`, `src/lib/school/music*.ts`, `radio.ts`, `spotify.ts` | — | MISSING (web-only by prior decision; no Android surface) |
| `src/components/school/install-app-prompt.tsx`, `src/lib/pwa-offline.ts` | `…/portal/UpdateManager.java`, `UpdatesActivity.java` (APK self-update) | DIVERGENT by platform, expected |

### 1.2 Modules (portal views)

| Website file | Android file | Status |
|---|---|---|
| `src/components/school/dashboard-view.tsx` | `…/portal/overview/OverviewView.java`, `OverviewRepository.java`, `OverviewAnalytics.java`, `shell/ParityScreens.java` | PARTIAL |
| `src/components/school/learners-view.tsx` | `…/portal/learners/LearnersView.java`, `LearnersModule.java`, `LearnerRepository.java`, `LearnerYearFilter.java` | PARTIAL — no report-code/logins/password actions (ONLINE_ONLY); year filter approximates `learnersForYear` without placements |
| `src/components/school/marks-view.tsx` | `…/portal/marks/MarksEntryView.java`, `MarksRepository.java`, `MarksPolicy.java`, `MarksCalculator.java` | PARTIAL — detailed mark-control flags stored but not enforced (§4); approve-marks ONLINE_ONLY |
| `src/components/school/marklists-view.tsx`, `src/lib/school/marklist.ts` | `…/portal/shell/ParityScreens.java`, `reports/MarkListFileWriter.java`, `parity/ExportSheets.java` | PARTIAL |
| `src/components/school/analysis-view.tsx` + `src/lib/school/analysis-*.ts` | `…/portal/overview/AnalysisAnalytics.java`, `parity/ParityAnalytics.java`, `parity/ExportSheets.java` | PARTIAL — no `term_assessments` exam filtering, no placements; export settings are website-localStorage, Android has its own |
| `src/components/school/reports-view.tsx` | `…/portal/reports/ReportsModule.java`, `ReportCardView.java` | PARTIAL — no download-range (year/custom terms), orientation, mark-display toggles, copy-links, pathway recalculation |
| `src/components/school/report-sheet.tsx` | `…/portal/reports/ReportSheetPreviewView.java` + `ReportCardLayout.java` (shared ops with PDF) | PARTIAL (§6) |
| `src/lib/school/pdf.ts` (report/merit/analysis PDFs) | `…/portal/reports/ReportPdfWriter.java`, `ReportCardLayout.java`, `ReportCardSpec.java`, `parity/ExportSheets.java` | PARTIAL — fixed A4 landscape; merit/analysis exports exist, layout not op-identical |
| `src/lib/school/model.ts` `buildBoards/decorate/bandFor` | `…/portal/reports/ReportCalculator.java` | MATCH on formulae (missing excluded, competition ranking, subject-rank out-of = scored only); cohort source differs (placements) |
| `src/lib/school/extras.ts` (initials, previous term, footnote, custom remarks) | `…/portal/reports/ReportRepository.java` (initials, pathway), `ReportPdfWriter.java` (footnote) | PARTIAL — spotlight/previous-term footnote absent; attendance footnote unconditional |
| `src/lib/school/pathway-estimates.ts` | `…/portal/reports/PathwayCalculator.java` | MATCH for estimates; official scores MISSING (§2) |
| `src/lib/school/report-card-presentation.ts` (colours, level colours, mark segments) | `…/portal/reports/ReportCardSpec.java`, `ReportCardLayout.java` | PARTIAL — 5 semantic colours synced; per-level colours + term colours not |
| `src/lib/school/report-link.ts`, `report-code.ts`, `public-report.tsx`, `qr-parent-feedback.tsx` | — (QR forced off in `ReportSheetPreviewView`/`ReportPdfWriter`) | MISSING — `publicCode` deliberately never syncs; needs a server link-code contract decision |
| `src/components/school/results-view.tsx` (family) | `…/portal/reports/*` via `results` tab, `ReportRepository` family scoping | PARTIAL |
| `src/components/school/students-progress-view.tsx`, `src/lib/school/progress-export.ts` | `…/portal/shell/ParityScreens.java` | PARTIAL |
| `src/components/school/textbooks-view.tsx` | `…/portal/shell/ParityScreens.java`, `parity/V2Repository.java`, `parity/TextbookSelection.java` | MATCH-ish — multi-select share via `assignmentGroupId` both sides |
| `src/components/school/timetable-view.tsx`, `timetable-sheet.tsx`, `timetable-planner.tsx`, `timetable-advanced-studio.tsx`, `timetable-operations.tsx`, `src/lib/school/timetable-*.ts` | `…/portal/shell/ParityScreens.java`, `parity/TimetableGrid.java`, `parity/ExportSheets.java` (PDF) | PARTIAL — read-only grid + export; editing/publish/studio ONLINE_ONLY; draft-vs-published state does not sync |
| `src/components/school/school-services-view.tsx` (01–10) | `…/portal/shell/ParityScreens.java`, `parity/ServicesDepth.java`, `attendance/*`, `parity/V2Repository.java` | PARTIAL — 01/02/03/04/06 native; 05 contacts only (no comms log); 07/08/09/10 ONLINE_ONLY with related local records |
| `src/components/school/communications-view.tsx` (notifications + newsletters) | `…/portal/shell/ParityScreens.java` (`communications`), `parity/V2Repository.java` | PARTIAL — compose limited (class-targeted + email copies ONLINE_ONLY); newsletters are `notifications.kind='newsletter'` both sides |
| `src/components/school/qr-parent-feedback-inbox.tsx` | `…/portal/shell/ParityScreens.java`, `parity/V2Repository.java` (`replyFeedback`) | PARTIAL — offline reply does not email parent (website reply does) |
| `src/components/school/documents-view.tsx`, `src/lib/school/documents*.ts` | `…/portal/documents/DocumentStore.java`, `DocumentPolicy.java`, `shell/ParityScreens.java` | PARTIAL — metadata sync + cached bytes + queued upload; delete queued |
| `src/components/school/staff-view.tsx` | `…/portal/shell/ParityScreens.java` (directory read) | PARTIAL — account create/edit/password/privileges ONLINE_ONLY |
| `src/components/school/mail-view.tsx` (mail log) | `…/portal/shell/ParityScreens.java` | ONLINE_ONLY (no mail-outbox entity; `mail_outbox` is never-sync) |
| `src/components/school/settings-view.tsx` | `…/portal/shell/ParityScreens.java` (`fillSettings/renderSettings`) | PARTIAL — read cards + local display/palette; all school-setting saves ONLINE_ONLY (§5, §6) |
| `src/components/school/school-intelligence-center.tsx`, `admin-automation-cards.tsx` | `…/portal/overview/*` (subset) | PARTIAL/MISSING |
| `src/components/school/period-bar.tsx`, `use-school-period.ts` | `…/portal/shell/ShellSelection.java`, `ShellSelectionView.java` | PARTIAL |

### 1.3 Sync, data, calculations

| Website file | Android file | Status |
|---|---|---|
| `src/lib/school/sync-registry.ts` (v3, 32 entities) | `…/portal/sync/SyncEntityRegistry.java` (v2, 31) | DIVERGENT (§2) |
| `src/lib/school/domain/capture.ts` (web-mutation capture) | — (server-side only) | n/a |
| `src/lib/native-sync/bootstrap.ts`, `pull.ts` | `…/portal/sync/SyncEngine.java`, `RowApplier.java`, `CanonicalJson.java` | PARTIAL — unknown-field/hash skew (§2) |
| `src/lib/native-sync/push.ts` (13 pushable) | `…/portal/sync/OutboxWriter.java`, `OutboxProcessor.java` + repositories (15 enqueued) | DIVERGENT (§2) |
| `src/lib/native-sync/scope.ts` | server-enforced; Android stores account-scoped rows | MATCH by design |
| `src/lib/native-sync/documents.ts` | `…/portal/documents/DocumentStore.java`, `NativeSyncClient` document calls | MATCH |
| `src/lib/native-sync/mark-controls.ts` (default materialisation) | `…/portal/marks/MarksPolicy.java` (missing row = open) | MATCH for entry/edit/deadline; detailed flags PARTIAL (§4) |
| `src/lib/school/__fixtures__/native-sync-contract.json` (`registryVersion: 3`) | `app/src/test/resources/native-sync-contract.json` (asserted `registryVersion: 1` in `NativeSyncContractFixtureTest`) | DIVERGENT — shared fixture has drifted; neither side pins the other's registry |
| `src/lib/school/api.ts` (workspace load + all mutations) | `…/portal/parity/ParityRepository.java`, `V2Repository.java`, feature repositories | PARTIAL — workspace-only datasets (placements, termAssessments, timetable studio, welcome) have no Room equivalent |
| `src/lib/school/grading*`, bands in `model.ts` | `…/portal/reports/ReportCalculator.bandFor`, `marks/MarksCalculator.java` | MATCH |
| `src/lib/school/attendance` formulae (`grading-attendance-formulae.test.ts`) | `…/portal/attendance/AttendanceCalculator.java` | MATCH (fraction, never percentage) |
| `src/lib/school/csv.ts`, `sheet.ts` | `…/portal/parity/ExportSheets.java`, `learners/LearnerImportParser.java`, `marks/MarksImportParser.java` | PARTIAL |
| `src/lib/school/backup-format.ts`, `backup-email.ts` | `…/portal/PortableSnapshotBackup.java` (device snapshot) | DIVERGENT — different backup concepts; school backup/restore ONLINE_ONLY |
| `src/lib/school/offline-sync.ts`, `browser-offline-store.ts`, `local-first-repository.ts` (legacy/PWA) | `…/portal/OfflineCacheStore.java`, `LocalFirstSyncChange.java`, `OfflineSnapshotValidator.java` (legacy snapshot path) | PARTIAL — legacy snapshot allow-lists are a third, older contract (e.g. learners incl. `publicCode`, termDates without catNote/greeting) |
| `migrations/*.sql` (schema + defaults) | `…/portal/structured/MukuyuNativeDatabase.java` (Room schema + migrations), `structured/*Entity.java` | PARTIAL (§2, §4) |


---

## 2. Data-contract parity per sync entity

Website allow-list = `SYNC_REGISTRY` fields in
`src/lib/school/sync-registry.ts` (the payload whitelist; bootstrap,
pull capture and push validation all derive from it — push additionally
restricts to `PUSHABLE_ENTITIES` and per-entity `prepare*` optional-field
sets in `src/lib/native-sync/push.ts`). Android allow-list =
`SyncEntityRegistry` fields; storage = `RowApplier.upsertMapped` +
`structured/*Entity.java`; outbound = repository `OutboxWriter.enqueue`
sites. "Phase" is the website `offlineWritePhase`.

General contract notes:

- **Unknown fields:** website `canonicalRowData` drops non-allow-listed
  fields server-side; Android `validateFields` *rejects the whole row*
  on any field outside its (smaller) allow-list, before hash check.
  Additive website fields are therefore breaking for Android, not
  ignorable. Credential-shaped names are rejected both sides
  (`NEVER_SYNC_FIELD_NAMES` vs `isSensitiveFieldName`, with Android
  exemptions for `contentHash`/`serverHash`).
- **Hash:** website hashes the canonical row over its full field set;
  Android `CanonicalJson.rowHash(def.fields, data)` over its subset.
  For `school_profile`/`term_dates` the hashes can never agree at
  current versions, independently of the unknown-field throw.
- **Nulls:** website payloads carry explicit nulls for nullable fields
  and `""` for most non-nullable strings. Android `RowApplier.opt`
  collapses `""` → `null` on store, and several outbound payloads omit
  fields the website treats as required (attendance, §7 P0) or send
  explicit nulls via `V2Repository.json` for non-nullable fields when
  the UI value is null (e.g. textbook `author`/`notes`, event
  `venue`/`details`, notification `scopeLabel`) — website
  `validateDataFields` rejects null for non-nullable fields.
- **Conflict policy:** website policies are per-entity (`explicit`,
  `explicit_note_merge`, `field_merge`, `field_merge_identity_explicit`,
  `read_only`) with server-side field-merge only for attendance-note,
  disjoint learner non-identity, and notification-recipient readAt.
  Android `RowApplier` records a generic conflict for *any* locally
  dirty row whose base/server hash moved, regardless of policy;
  resolution is manual in `conflicts/*`. `term_notes`/`subject_remarks`
  are declared `field_merge` on the website but are not pushable at
  all (below), so the policy is currently unreachable.
- **Scope/audience:** enforced server-side (`scope.ts`); Android has no
  scope model beyond account-scoped storage. Staff-only entities
  (`role_access_policy`, `admission_number_settings`,
  `staff_directory`, `assignments`, `guardian_contacts`,
  `qr_parent_feedback`) correctly never reach family devices.

| Entity (since / phase / policy) | Website fields | Android registry / storage | Push: website vs Android enqueue | Verdict |
|---|---|---|---|---|
| `grades` (v1/3/explicit) | id, name, level, reportTitle | identical; `GradeEntity` (+ local sortOrder) | not pushable / not enqueued | MATCH (read) |
| `streams` (v1/3/explicit) | id, gradeId, name, classTeacherLabel, sort | identical | not pushable / not enqueued | MATCH (read); stream edit ONLINE_ONLY |
| `subjects` (v1/3/explicit) | id, name, shortName, sort | identical; `shortName` stored as `SubjectEntity.code`, `isActive=true` fabricated | not pushable / not enqueued | MATCH (read) |
| `exams` (v1/3/explicit) | id, name, code, sort | registry identical, but `RowApplier` **drops `code`** (no `ExamEntity` column); `isActive=true` fabricated | not pushable / not enqueued | PARTIAL — exam code unavailable offline |
| `academic_years` (v1/3/explicit) | id, name, sort | registry identical, but `RowApplier` **drops `sort`** (no column) | not pushable / not enqueued | PARTIAL — year ordering offline cannot use synced sort (affects previous-period logic) |
| `terms` (v1/3/explicit) | id, name, sort | identical | not pushable / not enqueued | MATCH (read) |
| `term_dates` (v1/3/explicit) | yearId, termId, closingDate, openingDate, reportTitle, requirements, **catNote, greeting** | **missing catNote, greeting** (registry, `TermDateEntity`, legacy validator) | not pushable / not enqueued | DIVERGENT — sync-breaking (§7 P0); term CAT note/greeting unavailable offline |
| `grading_bands` (v1/3/explicit) | minScore (key), code, points, subjectRemark, headRemark, classRemark | identical; local id derived `band-<minScore>`; `maxScore`/`sortOrder` local-only | not pushable / not enqueued | MATCH (read); band edit/delete ONLINE_ONLY (keyed by minScore) |
| `learners` (v1/3/field_merge_identity_explicit) | id, roll, fullName, gender, gradeId, streamId, status, admissionNumber?, cohortYear | identical registry; `roll` stored as String; `publicCode` deliberately excluded both sides; `dateOfBirth` local column never synced | pushable / enqueued (`LearnerRepository`); payload omits `status`/`cohortYear` (website-optional, server keeps/defaults) and blank `admissionNumber` | MATCH-ish; **placements not synced** (historical grade/stream approximated from marks); report-code/logins ONLINE_ONLY |
| `marks` (v1/2/explicit) | learnerId, subjectId, examId, score?, yearId, termId, gradeId, streamId, status | identical | pushable / enqueued; clear = delete both sides; website forces `status='recorded'`, integer 0–100 | MATCH |
| `daily_attendance` (v1/2/explicit_note_merge) | learnerId, attendanceDate, yearId, termId, gradeId, streamId, status, note | registry identical, but `RowApplier` **drops yearId/termId** (no columns) | pushable / enqueued **without yearId/termId** → rejected | DIVERGENT (§7 P0) |
| `term_notes` (v1/2/field_merge) | learnerId, yearId, termId, daysPresent?, daysExpected?, conduct, comment | identical; `comment`→`classTeacherNote`; `headTeacherNote` local-only | **not pushable** / enqueued → rejected; also Android sends null conduct/comment, website declares them non-nullable strings | DIVERGENT (§7 P0) |
| `subject_remarks` (v1/2/field_merge) | learnerId, subjectId, yearId, termId, remark | identical | **not pushable** / enqueued → rejected | DIVERGENT (§7 P0) |
| `mark_controls` (v1/3/explicit) | yearId, termId, examId, entryAllowed, editAllowed, reason, deadlineAt?, + 10 detailed role flags | identical registry + columns (`Boolean` detailed flags) | not pushable / not enqueued | PARTIAL — stored, but `MarksPolicy` enforces only entry/edit/deadline/assignment (§4) |
| `school_profile` (v1/3/explicit) | 55 fields (see below) | **34 fields; 21 missing** | not pushable / not enqueued | DIVERGENT — sync-breaking (§7 P0) |
| `role_access_policy` (v1/3/explicit, staff) | id, policy (json) | identical; stored in `permission_snapshot.capabilities_json` as `role_access_policy:<id>` | not pushable / not enqueued | PARTIAL — synced but not consumed for tab/download gating |
| `admission_number_settings` (v1/3/explicit, staff) | id, prefix, includeYear, numberDigits | identical | not pushable / not enqueued | MATCH (read); edit ONLINE_ONLY; null-default mismatch (§4) |
| `staff_directory` (v1/never/read_only, staff) | id, fullName, role, initials?, active, isDeputy | identical; `initials` stored in `StaffDirectoryEntity.title`; email/credentials excluded both sides | read-only both sides | MATCH (read) |
| `assignments` (v1/never/read_only, staff) | id, userId, kind, gradeId?, streamId?, subjectId? | identical (`userId`→`staffId`) | read-only both sides | MATCH (read); assignment editing ONLINE_ONLY |
| `guardian_contacts` (v1/3/explicit, staff) | id, learnerId, name, relationship, phone, email, preferredChannel, notes | identical; split into guardian + phone/email rows (`<id>`, `<id>-email`) | pushable / enqueued | MATCH-ish; communication log (`guardian_contact_log`) not synced |
| `timetable_periods` (v2/4/explicit) | id, yearId, termId, label, startTime, endTime, sort, isBreak | identical | not pushable (phase 4) / not enqueued | MATCH (read-only by design) |
| `timetable_entries` (v2/4/explicit) | id, yearId, termId, dayOfWeek, periodId, gradeId, streamId?, subjectId, teacherUserId, room, notes, blockLength, locked | identical | not pushable / not enqueued | PARTIAL — no draft/published, rooms, availability, requirements, versions, substitutions |
| `homework_tasks` (v2/3/explicit) | id, title, instructions, subjectId, gradeId, streamId?, yearId, termId, dueDate, assignedBy? | identical | pushable / enqueued (create+delete; no offline edit) | MATCH-ish |
| `homework_progress` (v2/3/explicit) | taskId, learnerId, status | identical | pushable / enqueued | MATCH |
| `school_events` (v2/3/explicit) | id, title, eventDate, audience, venue, details | identical | pushable / enqueued | MATCH-ish (audience immutable offline in Android) |
| `textbook_assignments` (v2/3/explicit) | id, learnerId, title, author, subjectId?, dueDate?, notes, assignedBy?, assignmentGroupId? | identical | pushable / enqueued (create incl. multi-select group, delete) | MATCH |
| `notifications` (v2/3/explicit) | id, fromUser, toRole?, toUser?, title, body, kind, scopeLabel, createdAt | identical; `audience`/`publishedAt`/`isRead` derived locally | pushable / enqueued (compose); class-target fan-out + email ONLINE_ONLY | PARTIAL |
| `notification_recipients` (v2/3/field_merge) | notificationId, userId, readAt? | identical | pushable / enqueued (mark-read) | MATCH (monotonic readAt server-side) |
| `parent_meeting_requests` (v2/3/explicit) | id, learnerId, parentUserId, topic, preferredMethod, preferredDate?, status, staffResponse, createdAt | identical | pushable / enqueued (create + respond) | MATCH |
| `qr_parent_feedback` (v2/3/explicit, staff) | id, learnerId, parentName, teacherUserId?, teacherUserIds (json), recipientScope, message, status, staffReply, createdAt | identical (`teacherUserIds`→JSON text); `parent_email` deliberately excluded | pushable (reply/status) / enqueued | PARTIAL — offline reply sends no email |
| `documents` (v2/3/explicit) | id, title, filename, kind, mimeType, sizeBytes, contentHash, visibility, learnerId?, uploadedBy?, createdAt | identical metadata; bytes cached on demand, hash-verified | pushable delete-only / enqueued delete; upload via document endpoint, queued in `DocumentStore` | MATCH-ish |
| `pathway_scores` (**v3**/4/explicit) | learnerId, yearId, termId, artsSports?, socialSciences?, stem? | **entity absent** (registry, Room, applier) | not pushable / not enqueued | MISSING — official KJSEA scores never reach Android; estimate only |

`school_profile` fields present on website, absent from Android
registry/Room/branding (21): `requirements`, `greeting`, `homeNote`,
`publicBaseUrl`, `logoData`, `showQr`, `showSubjectSpotlight`,
`showPreviousTerm`, `showAttendance`, `showCustomRemarks`,
`term1Color`, `term2Color`, `term3Color`, `underlineCatPositions`,
`catPositionLineStyle`, `reportLevelColors` (json),
`reportPrimaryDomain`, `reportBackupDomain`, `showReportLinksOnCard`,
`showReportPrimaryLink`, `showReportBackupLink`.
Android does carry: identity/contact/active period, `catNote`
(profile-level only), `showRemarks/showPositions/showChart/
showSubjectRank/showSubjectTeacherInitials/showTeacherInitials/
showMarkLevels/showMarkPoints`, `reportExamCount`, and the six
semantic report colours. Website-only profile data also excluded from
sync by design: WhatsApp invite, app-icon/welcome presentation.

Website datasets with **no sync entity** (therefore ONLINE_ONLY or
approximated on Android): `term_assessments`,
`learner_year_placements`, `parent_links` (family link is delivered via
account scope, not as rows), `guardian_contact_log`,
`staff_absence_requests`, `learner_support_events`,
`learner_emergency_profiles`, school/mark audit logs, `mail_outbox`,
backups, welcome page, appearance/portal colour types, timetable
studio tables (rooms/availability/requirements/constraints/contracts/
versions/state/approvals/substitutions/duty rota/…), QR feedback
settings, user accounts/privileges/delegations.


---

## 3. Offline feature classification per module

Definitions: **FULLY_OFFLINE** = read + write + compute on device from
Room, no server needed for the feature itself (sync converges later);
**CACHED** = read/compute offline from synced data, writes not possible
offline; **QUEUED_WRITE** = write accepted offline into the outbox /
upload queue and applied on reconnect (server re-checks; rejection
surfaces as conflict/blocked); **ONLINE_ONLY** = requires the portal /
live server. A module can carry several classes; the limiting class
for its headline write path is listed first. "Broken queue" means the
write queues locally but the current website push contract rejects it
(§2) — classified QUEUED_WRITE (broken) rather than FULLY_OFFLINE.

| Module | Classification | Notes (source) |
|---|---|---|
| Overview | CACHED | Room analytics; no writes. Scope/period choices narrower than portal |
| My results (family) | CACHED | Report computation offline for linked/self learner; QR/links absent |
| Textbooks | QUEUED_WRITE + CACHED | Create (incl. multi-select)/delete queue; list offline |
| Learners | QUEUED_WRITE + CACHED; logins/report-code/password ONLINE_ONLY | CRUD + guardian queue and push cleanly; archive = status change server-side |
| Enter marks | QUEUED_WRITE + CACHED; approve ONLINE_ONLY | Marks push cleanly; subject remarks queue but are rejected (broken queue) |
| Attendance (Services 01) | QUEUED_WRITE (broken) + CACHED | Missing yearId/termId in payload (§2) |
| Timetable | CACHED (read + PDF export); editing/publish/studio ONLINE_ONLY | Periods/entries sync read-only (phase 4) |
| School Services 02 Homework | QUEUED_WRITE + CACHED | Tasks/progress |
| School Services 03 Progress transcript | CACHED | CSV from Room marks; placements absent |
| School Services 04 Events | QUEUED_WRITE + CACHED | Create/edit/delete queue |
| School Services 05 Guardian contacts | QUEUED_WRITE + CACHED; communication log ONLINE_ONLY | Contacts sync staff-only |
| School Services 06 Meetings | QUEUED_WRITE + CACHED | Create/respond queue |
| School Services 07 Staff absence | ONLINE_ONLY | No sync entity; related local records shown |
| School Services 08 Learner support log | ONLINE_ONLY | No sync entity (sensitive) |
| School Services 09 Emergency profiles | ONLINE_ONLY | No sync entity (sensitive) |
| School Services 10 Audit history | ONLINE_ONLY | Audit logs never sync |
| Parents Feedback | QUEUED_WRITE + CACHED | Reply/status queue; parent email ONLINE_ONLY |
| Notifications | QUEUED_WRITE + CACHED; class-target/email ONLINE_ONLY | Compose + mark-read queue |
| Newsletters | CACHED + QUEUED_WRITE (compose as notification kind); targeting/email ONLINE_ONLY | Same entity as notifications |
| Documents | CACHED (bytes) + QUEUED_WRITE (upload/delete) | Uncached document bytes ONLINE_ONLY until fetched |
| Analysis | CACHED | Compute + PDF/Excel/CSV export offline; exam set/placements approximated |
| Report cards | CACHED (preview/PDF offline); attendance-conduct edit QUEUED_WRITE (broken) | Settings/logo/QR/links gaps §6; download-range/orientation ONLINE_ONLY features |
| Mark lists | CACHED | Export offline |
| Students progress | CACHED | Export offline |
| Staff | CACHED (directory); account management ONLINE_ONLY | `staff_directory`/`assignments` read-only |
| Mail log | ONLINE_ONLY | `mail_outbox` never-sync |
| Settings | CACHED (read cards) + local-only display/palette; every school-setting save ONLINE_ONLY | Profile/report options/term dates/bands/subjects/exams/streams/CATs/role-access/admission format/backup/welcome/appearance/app-icon/password |
| Sync centre / conflicts | FULLY_OFFLINE (inspect/resolve locally; resolution queues) | Android-only surface |
| Music | ONLINE_ONLY (no Android surface) | Web-only by decision |
| Fees | — | Does not exist on website; nothing to classify |

---

## 4. Boolean null / false / true defaults

Website DB columns are `boolean not null default …` (migrations), so a
synced row normally carries a real true/false; null arises only for
missing rows, legacy/restore payloads, or optional profile fields in
`model.ts`. Consumption idiom matters: `!== false` means null/undefined
→ **true**; `Boolean(x)` / truthiness means null → **false**. Android
stores profile/mark-control booleans as nullable `Boolean`
(`optBool`: missing/null → null) and resolves at consumption.

### 4.1 Report/settings profile flags

| Field | Website DB default | Website null → | Android stored | Android null → | Verdict |
|---|---|---|---|---|---|
| `showQr` | true (0003) | false (`profile.showQr ?`) | not synced | always off (forced) | DIVERGENT |
| `showChart` | true (0003) | false | Boolean | **true** (`ReportRepository`: `== null \|\| value`) | Match for synced values; null diverges |
| `showRemarks` | true (0003) | false | Boolean | **true** | as above |
| `showPositions` | true (0003) | false | Boolean | **true** (then AND cohort-complete) | as above |
| `showTeacherInitials` | **false** (0008) | false (`Boolean`) | Boolean | **true** | DIVERGENT on null/missing profile |
| `showSubjectTeacherInitials` | **false** (0015) | false | Boolean | **true** (then AND any initials) | DIVERGENT on null |
| `showSubjectRank` | **false** (0015) | false (`Boolean`) | Boolean | **true** (then AND showPositions) | DIVERGENT on null |
| `showMarkLevels` | true (0048) | **true** (`!== false`) | Boolean | **true** | MATCH |
| `showMarkPoints` | false (0048) | false (`Boolean`) | Boolean | false (`Boolean.TRUE.equals`) | MATCH |
| `showSubjectSpotlight` | false (0015) | false | not synced | never shown | MISSING |
| `showPreviousTerm` | false (0015) | false | not synced | never shown | MISSING |
| `showAttendance` | false (0015) | false | not synced | footnote **always shown** when note has content | DIVERGENT (inverse) |
| `showCustomRemarks` | false (0015) | false (gate in `extras.remarkBody`) | not synced | **hard-coded true** in `ReportPdfWriter.cardFor` | DIVERGENT (inverse) |
| `underlineCatPositions` | true (0059) | **true** (`!== false`) | not synced | layout default true, style solid | MATCH by coincidence; setting ignored |
| `showReportLinksOnCard` | true (0057) | **true** (`!== false`) | not synced | links never printed | MISSING |
| `showReportPrimaryLink` | true (0059) | **true** (`!== false`) | not synced | — | MISSING |
| `showReportBackupLink` | true (0059) | **true** (`!== false`) | not synced | — | MISSING |
| `reportExamCount` (number) | 2 (0008) | `profile.reportExamCount \|\| 2`, clamped ≥1 | Integer, `optIntOr(...,0)` | 0 = **all selected exams** | DIVERGENT on null/0: website shows 2, Android shows all |

Settings UI initialisation mirrors consumption exactly
(`settings-view.tsx` `ReportOptionsCard`: `!== false` for
markLevels/links/underline, `Boolean(...)` for the rest), and
`api.ts saveReportOptions` persists `!== false` for
markLevels/underline/links — so a website save can never store null
for those; Android's null-true for rank/initials is reachable only
before first profile sync or from legacy rows, but then Android shows
columns the website defaults hide.

### 4.2 Other synced booleans

| Field(s) | Website default / missing-row rule | Android null/missing → | Verdict |
|---|---|---|---|
| `mark_controls.entryAllowed/editAllowed` | missing row = **true/true**, no deadline (`model.markControlFor`, `native-sync/mark-controls.ts` materialises defaults) | missing row = open (`MarksPolicy`); stored row: `optBoolean(...,false)` | MATCH for missing row; a stored row with null entry/edit would lock Android, website DB is not-null |
| `mark_controls` detailed enter/view flags (×7) | missing row = **true**; consumption `!== false` | stored nullable; **not enforced** by `MarksPolicy` | PARTIAL — Android may queue marks the server then rejects |
| `mark_controls` edit-locked flags (×3) | missing row = **false**; consumption `Boolean(...)` | stored nullable; not enforced | PARTIAL as above |
| `admission_number_settings.includeYear` | **true** (migration) | `optBoolean("includeYear", false)` → **false** | DIVERGENT on null/missing |
| `staff_directory.active` | true | `optBoolean("active", true)` | MATCH |
| `staff_directory.isDeputy` | false | nullable Boolean, null treated as not-deputy at use sites | MATCH in effect |
| `timetable_periods.isBreak` | false | `optBoolean(...,false)` | MATCH |
| `timetable_entries.locked` | false | `optBoolean(...,false)` | MATCH |
| `learners.status` / marks `status` (strings) | `active` / `recorded` | `optOr(...,"")`; learner payload omits status, server defaults | MATCH-ish; empty-string status is a local-only state |
| Role-access policy booleans (json) | per-area view/download, QR guest lock | stored as JSON, not evaluated | PARTIAL (§1.1) |

---

## 5. Report settings chain checklist

Chain: Settings UI → `api.ts` save (+ capture) → DB → sync registry →
bootstrap/pull payload → Android registry → `RowApplier` → Room →
`ReportRepository.Branding` → `ReportPdfWriter.cardFor` →
`ReportCardLayout` (preview = PDF ops) — compared with website
`reports-view.tsx` → `report-sheet.tsx` / `pdf.ts`.

| Setting / input | Website chain | Android chain | Status |
|---|---|---|---|
| School name, PO box, vision, mission, motto, head/DOS, location, contact, email | `ProfileCard` → `saveProfile` → profile row → sheet/PDF letterhead | synced → `SchoolProfileEntity` → branding → card | MATCH (contact stored as phone; poBox duplicated to address) |
| Logo (`logoData`, ≤~1 MB data URL) | upload → profile → sheet/PDF both corners | **not in Android registry/Room**; bundled brand drawable always | MISSING |
| Report title | term_dates.title → grade.reportTitle → profile.reportTitle (`reports-view` profileForPeriod; sheet heading) | term_dates title → grade title → profile title | MATCH precedence |
| Closing/opening dates | term calendar only (`period.calendar?.closingDate ?? ""`); blank stays blank | term_dates, **falling back to profile closing/resumption dates** | DIVERGENT — Android can print stale profile dates website omits |
| CAT note | **term_dates.catNote** for the selected period (`?? ""`, no profile fallback) | **profile.catNote** only; term catNote not synced | DIVERGENT |
| Requirements / greeting | term_dates values; sheet prints profile-for-period copies; PDF download forces requirements `""`, greeting term-only | neither synced nor printed | MISSING |
| Home note | profile.homeNote printed on sheet | not synced/printed | MISSING |
| Term colours (t1/t2/t3) | profile colours by **selected period term** (profileForPeriod rewrites activeTermId) | not synced; fixed palette | MISSING |
| Semantic colours (marks/total/points/levels/positions/CAT positions) | `ReportOptionsCard` colours tab → `saveReportOptions` → `reportCardColors` normalisation + defaults | synced → branding → `color()` with spec fallbacks | MATCH-ish (invalid hex fallback both sides) |
| Per-level colours (`reportLevelColors`) | colours tab → jsonb → `reportLevelColorMap` (stable palette defaults per band code) | not synced; single levels colour | MISSING |
| Underline CAT positions + line style | colours tab → profile → sheet/PDF | layout supports both; values hard-defaulted true/solid | PARTIAL |
| Exam count (`reportExamCount`) | layout tab → profile → slice exams (default 2) | synced → `maxExamCount`; 0 = all | PARTIAL (§4.1) |
| Which exams exist for period (`term_assessments`) | Settings CATs card → active set filters reports/analysis/missing-marks; none saved = all | no entity; user checkboxes / all exams | MISSING |
| Mark levels/points display | layout tab defaults + per-view toggles in reports/results/public (`markOptions` state) | profile flags only; no per-view toggle | PARTIAL |
| Subject rank / teacher initials / subject initials | layout tab (default off) | synced flags, null→true (§4.1); initials derived from assignments+staff directory both sides | PARTIAL |
| Remarks on/off | ProfileCard checkbox | synced flag | MATCH |
| Custom remarks gate | layout tab (default off) → `remarkBody` | hard-coded on | DIVERGENT |
| Spotlight / previous-term / attendance footnote | layout tab (default off) → `reportFootnote` | spotlight/previous absent; attendance always | DIVERGENT |
| Positions on/off | ProfileCard checkbox; stream+gender per exam | synced flag AND cohort-completeness gate | PARTIAL (Android stricter; by design for partial replicas) |
| Chart on/off | ProfileCard checkbox | synced flag | MATCH |
| QR on/off + link | ProfileCard checkbox; QR encodes primary-domain public report link | forced off; no publicCode/link contract | MISSING |
| Printed report links + domains | links tab → profile domains/flags → sheet/PDF | not synced/printed | MISSING |
| Pathway estimate | automatic; download checkbox can exclude | automatic; always included when computable | PARTIAL |
| Official pathway scores | entered online → `pathwayScores` extras → sheet/PDF | entity absent | MISSING |
| Grading bands | Settings bands card → `saveBands` (+capture) → bandFor everywhere | synced read-only; edit ONLINE_ONLY | MATCH (read) |
| Class-teacher label/initials | stream label; initials from subject-teacher slots | stream label; initials from assignments + staff `title` | MATCH-ish |
| Download scope/orientation/term-names | reports-view options (current/year/custom, portrait/landscape) | single period, landscape only | PARTIAL |
| Attendance & conduct editor | reports-view → term note save; flash warns if `showAttendance` off | `ReportRepository.saveAttendance` queues term_notes (rejected server-side); no showAttendance concept | DIVERGENT (§2) |

Capture check: website saves that feed reports (`saveProfile`,
`saveReportOptions`, `saveTermDate`, `saveBands`, subjects/exams/
streams) write through `domain/capture.ts` spans, so changes enter the
change log — the break is downstream (Android registry/Room/branding),
not website capture. The one upstream exception is additive-field
delivery to old clients (§2): capture/bootstrap/pull do not project
payloads per client registry version.

---

## 6. Calculation parity notes

- **Grading/boards:** `model.buildBoards/decorate` vs
  `ReportCalculator` — subject average = mean of recorded exam scores
  (missing excluded, never zero), avgTotal = sum of subject averages,
  avgMean over subjects with an average, band from avgMean, points
  summed over banded subjects, competition ranking (1,2,2,4),
  overall/stream/gender out-of includes unscored, subject-rank out-of
  counts scored only. MATCH in source.
- **Analysis:** website `analysis-view` + `analysis-merit-rows/
  level-distribution/export-settings` vs Android `AnalysisAnalytics` —
  same board inputs, but website filters exams by `term_assessments`
  and learners by placements; Android cannot, so historical-period
  analysis can differ even with identical formulae. Ranking mode
  (marks vs points) and export formats exist both sides with
  independent local settings storage.
- **Attendance:** fraction only, both sides; daily register statuses
  present/absent/late/excused both sides.
- **Pathway estimates:** bucketing/weighting ported
  (`PathwayCalculator`); official scores missing (§2).
- **Mark entry permissions:** website `canEnterMark/canViewMark` +
  `resolveMarkControl` (detailed flags, deadline, locks) vs Android
  `MarksPolicy` (entry/edit/deadline/assignment only). Server re-checks
  on push, so divergence surfaces as rejected queued marks, not bad data.

---

## 7. Gaps prioritised

### P0 — sync/data-loss breaks between these commits

1. **Registry v2↔v3 skew + unknown-field rejection.** Android must
   allow-list/store the 21 `school_profile` fields, `term_dates`
   catNote/greeting, and `pathway_scores`, declare registry v3, and
   re-bootstrap; or the server must project payloads (and hashes) per
   declared client registry version. Until one side moves, current
   website `school_profile`/`term_dates` rows fail Android integrity
   checks. Update the shared contract fixture both sides (web v3 vs
   Android test v1) and pin field lists in tests.
2. **`term_notes` + `subject_remarks` push.** Add both to website
   `PUSHABLE_ENTITIES` with `prepare*` permission/validation (incl.
   null vs `""` for conduct/comment/remark), or stop Android queuing
   them and label the editors ONLINE_ONLY. Currently offline
   attendance/conduct and custom remarks are silently stranded.
3. **`daily_attendance` yearId/termId.** Android register must capture
   selected year/term into payload + Room columns (schema migration),
   or website must derive them server-side. Currently every offline
   register push is rejected.

### P1 — report parity (visible on every card)

4. Report settings chain §5: logoData, term catNote/greeting/
   requirements, homeNote, term colours, level colours, underline
   style, spotlight/previous/attendance/custom-remarks flags with
   website defaults (§4) — remove hard-coded custom-remarks-on and
   attendance-always; fix null→true for rank/initials and
   reportExamCount 0 semantics; remove profile-date fallback.
5. QR + printed links: needs the publicCode/link-code contract
   decision (never-sync credential vs signed link token), then
   showQr/domains/link flags end-to-end.
6. Official `pathway_scores` entity on Android (read-only is enough
   for card parity).
7. `term_assessments` + `learner_year_placements` sync entities (or a
   documented approximation): exam filtering and historical cohorts
   for reports/analysis/learners year filter.

### P2 — functional depth

8. Detailed mark-control enforcement in `MarksPolicy`; role-access
   policy consumption for tabs/downloads; deputy/privilege gates.
9. Timetable draft/published state + editing/publish contract
   (phase 4); Services 05 log / 07 / 08 / 09 / 10 entities or explicit
   ONLINE_ONLY acceptance; staff account management; mail log.
10. Settings writes offline (profile/report options/term dates/bands/
    structure) — currently all ONLINE_ONLY while their read models sync.
11. Notifications class-target fan-out + email copies; QR-feedback
    reply email; learners logins/report-code actions; analysis/
    reports download options (range, orientation, mark toggles).
12. Small contract drops: `exams.code`, `academic_years.sort`,
    `admission_number_settings.includeYear` null default, explicit-null
    payloads for non-nullable V2 fields.

### P3 — hygiene

13. Stale source comments: Android `SyncEntityRegistry` header (claims
    gaps since closed; "20 entities"), `ParityRepository`/
    `ParityScreens` headers (claim timetable/homework/events do not
    sync — they do since v2), `ReportRepository.Branding` comment
    (vision/mission now stored), website registry comment on older
    clients ignoring unknown fields. `docs/parity-audit-matrix.md`
    (2026-12-20) predates registry v2/parity8 and should be marked
    superseded by this audit for contract status.
14. Legacy snapshot contract (`OfflineSnapshotValidator`,
    `offline-sync.ts`) is a third allow-list set; retire or align it
    so it cannot reintroduce `publicCode` or stale field sets.

## Update 2026-12-22 (post-P0, main 8f14813 / 2.0.244.1)

- **Authorization-save toast root cause (device screenshot 10:22 EAT):**
  the authorized-workspace envelope (core records + preserved module
  caches, validator cap 20 MB, module cap 4 MB each) can exceed the
  ~2 MB Android CursorWindow. `OfflineCacheDao` used `SELECT *`, so
  every read threw `SQLiteBlobTooBigException` — including the read
  before re-saving — making the failure permanent and stranding the
  pending change behind it. Fix: chunked `substr()` blob reads
  (256 KB) for workspace/token/snapshot in `OfflineCacheDao`, module
  envelope growth bounded at 4 MB in `OfflineCacheStore`, regression
  instrumented test with a 3 MB module envelope. Schema unchanged;
  existing oversized rows become readable/replaceable, no data clear.
- Offline-vs-online visual parity: not claimed until Redmi 14C
  Gate 0 + Tests A–E evidence; see remaining gaps in §7 as updated
  by the P0 tranche (registry v4, Room v5, report branding).
