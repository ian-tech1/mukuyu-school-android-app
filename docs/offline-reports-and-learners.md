# Offline report-card PDF + learners CRUD (native, flag-gated)

Status: implementation staged for review. Both features are **inert by
default** (account-scoped `ReportFlags` key
`native_report_pdf_enabled_<sha256(accountId)>`, legacy
device-global key ignored,
`LearnerFlags.native_learners_crud_enabled`, both default false;
repositories refuse while disabled; nothing routes to the new views
until shell wiring). Enrolment flags are unchanged and still off.
This does not make the APK purely offline and is not an offline-ready
claim; acceptance still needs the airplane-mode test on the Redmi 14C
and API 23.

## Report cards (`portal/reports/`)

- `ReportPeriod` is explicit: year + term + named exams. There is no
  "latest period" anywhere; the view starts with nothing selected.
  Averages are over every exam in the period and the full cohort,
  never over a printed page (exam columns chunk into blocks, each
  repeating the full-period average).
- `ReportCalculator` (pure, JVM-tested) mirrors the verified formulae:
  missing marks excluded (never zero), subject average = mean of
  recorded exam scores, `avgTotal` = sum of subject averages,
  `avgMean` = `avgTotal` / subjects with an average, competition
  positions (1, 2, 2, 4), overall/stream "out of" includes unscored
  learners, subject-rank "out of" counts scored only (verified web
  inconsistency). CBC level = band code; seeded bands EE1 90, EE2 75,
  ME1 58, ME2 41, AE1 31, AE2 21, BE1 11, BE2 1 are the fallback when
  no band rows are on the device.
- Positions and period averages are printed only when the caller
  asserts stream/grade cohort completeness (from the bootstrap
  manifest). A parent device holds only linked children, so it prints
  "Position unavailable offline" instead of inventing a position.
  `expectedStreamRosterCount` mismatches refuse generation.
- Honest unavailable-data errors (`ReportUnavailableException`): no
  subjects/exams/year/term/learner/roster on device, duplicate or
  out-of-range marks, and an individual learner with no marks in the
  selected period (almost always the wrong period). No partial or
  empty official-looking PDF is produced; `ReportPdfWriter` writes
  atomically via a `.tmp` sibling, verifies the `%PDF` header, and
  deletes partial output on failure.
- Whole-class sets include learners with no marks as truthful
  unranked pages; dropping them would shrink the class.
- Role scoping: staff report on learners on the device; parent only
  linked children; student only themselves; whole-class staff-only.
- PDF: genuine `PdfDocument`, A4 landscape, school branding
  (name/motto/address/phone/email from `school_profile`, optional
  logo bitmap supplied by the host), learner/admission/gender/grade/
  stream, subjects × exams, averages, CBC levels, remarks (subject
  remark, else band descriptor), totals, overall average/level,
  positions, period average, class/head-teacher notes, missing-mark
  disclosure, pending-sync disclosure, page numbers.
- Files: working copy in `cache/reports/` shared only via FileProvider
  (`file_paths.xml` now declares `reports/` alongside `updates/`).
  Preview (in-app `PdfViewerActivity`), open, share and print
  (`PrintManager`, landscape A4) intents are in `ReportFileActions`.
  Save to Downloads: MediaStore `Download/Mukuyu Junior School` on
  API 29+ (pending-row cleanup on failure), legacy public Downloads
  on API 23–28 behind the already-declared `WRITE_EXTERNAL_STORAGE`
  (`maxSdkVersion 28`, host requests at runtime, `SecurityException`
  otherwise), and SAF `ACTION_CREATE_DOCUMENT` on any API.

Known report gaps / decisions:

- Band **points** are not printed: points are in the sync registry
  but have no structured column, so printing them would invent data.
- A recorded score below the lowest band shows no level, matching
  `MarksCalculator.gradeFor`; web `bandFor` returns the lowest band.
  Needs an explicit parity decision before enabling.
- Historical reports resolve the learner's grade/stream from
  `learner_year_placements` for the selected year; with no placement
  for a past year the report is refused rather than silently using
  the current class. Positions are asserted only for the proved
  active year (exact class-teacher grade/stream for teachers); a
  past-year cohort is not proved by the current bootstrap manifest,
  so historical positions are omitted and disclosed.
- Term-note days present/expected and conduct do not sync (only the
  comment lands in `classTeacherNote`), so no attendance line is
  printed; no attendance percentage is assumed.
- Head-teacher note is displayed when present but nothing populates
  it inbound yet. QR/public-report links remain web-only.

## Learners CRUD (`portal/learners/`)

- Register/edit/search/view offline; guardian contact where
  authorised (admin/super-admin, class teacher of the stream, or DOS;
  parents/students never see guardian contacts). Policy mirrors web
  `saveLearner`/`deleteLearner`/`requireLearnerContactAccess` and the
  native-sync push re-checks, which stay authoritative on sync.
- Every write commits the Room row and its outbox operation in one
  transaction (`OutboxWriter`); guardian operations depend on a
  pending learner-create operation.
- Admission numbers: blank on registration is omitted from the
  payload and the **server assigns** one (random, uniqueness-checked);
  the device shows "assigned on sync" and never invents a number.
  Manual numbers are upper-cased and clash-checked on device; an
  off-device clash surfaces as `ADMISSION_NUMBER_TAKEN` conflict,
  never a silent renumber. Blank on edit keeps the existing number.
- New learners/contacts get provisional client ids (`lrn_c…`,
  `gct_c…`, 32 hex) that stay permanent across sync. Possible
  duplicates (same normalised name + grade + stream + gender) require
  explicit confirmation locally.
- Validation mirrors web/push: name required/upper-cased ≤160, roll
  ≥1, gender MALE/FEMALE, grade/stream required and stream must
  belong to the grade, guardian name ≤120, relationship ≤80, phone
  ≤60, email ≤160, notes ≤500, preferred channel phone/email/in_person.
  Guardian phone-or-email is required (stricter than web; parent
  linking matches on phone/email).
- Archive is the only delete: authorised actors tombstone locally and
  queue `kind=delete`; create-then-archive before first sync coalesces
  to no operation. Parents/students are read-only (linked/self).

Server/schema blockers before enabling `LearnerFlags`:

1. Native-sync push currently **rejects learner deletes**
   (`READ_ONLY_OFFLINE_ENTITY`, "archived online") and status changes
   in upserts. Archive ops will be rejected until the server accepts
   learner archive/tombstone.
2. **`guardian_contacts` is not a sync entity** (no registry entry,
   no bootstrap scope, no push handler), and the structured
   guardian/contact tables are never populated inbound. Guardian ops
   queue locally but cannot sync until that tranche lands; guardian
   details will usually be empty offline until then.
3. **Roll (and cohort year) have no structured columns** (known A2
   gap), but push requires roll on every learner upsert, so the edit
   form must ask for it. Add the column (schema bump + exported
   schema) before enabling, or edits risk changing roll by mistake.
4. `confirmNotDuplicate` cannot be transmitted through the current
   outbox payload, so a confirmed namesake may still conflict as
   `POSSIBLE_DUPLICATE_LEARNER` on push (conflict UX handles it).
5. The assigned admission number in the push response is not applied
   by the sync engine yet; it arrives via the following delta pull.

## Tests (written, not run here; CI/device runs them)

- JVM: `ReportCalculatorTest` (parity vector, band boundaries,
  positions/out-of rules, incomplete cohort, unavailable data,
  explicit period), `LearnerPolicyTest`, `LearnerValidationTest`.
- Instrumented: `ReportPdfInstrumentedTest` (individual + whole-class
  PDF file existence/size/`%PDF` header/`PdfRenderer` page count,
  unavailable period writes no file, parent scoping, flag off),
  `LearnerRepositoryInstrumentedTest` (atomic learner+guardian+outbox,
  stream permission, duplicate/admission guards, edit, archive
  tombstone, parent read-only, flag off).

Shell wiring (routing the two views, supplying option lists, cohort
completeness from the bootstrap manifest, background execution, SAF
result and legacy-permission handling) is deliberately not in this
tranche, matching how marks/attendance views landed before routing.
