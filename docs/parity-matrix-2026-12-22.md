# Mukuyu website ↔ Android parity matrix — 2026-12-22

Reference website: https://mukuyujs.schoolportal.eu.cc/ (desktop tour,
read-only, super-admin role, 2026-12-22). Android base for this tranche:
`main` `844eb62` / release 2.0.310.1, plus this branch
(`fix-login-desktop-offline-2026-12-22`). No merge or release is authorised
by this document.

## How to read this matrix (evidence rules)

- **Online (app)** = the app loads the live portal in a WebView and tries to
  force the desktop layout (1280 CSS-px canvas, desktop user-agent and
  Client Hints `mobile=false`, pre-parse viewport rewrite, service-worker
  intercept, document-start head-wait script, redirect rewrite, and — new in
  this tranche — an actual `innerWidth >= 1024` check with one guarded
  cache-clear reload). Online feature availability therefore equals the
  website's **only if** the desktop layout actually engages on the device.
- **Offline (app)** = the native shell reading/writing the encrypted local
  Room/SQLCipher replica (sync registry v4, 34 entities) with a durable
  outbox that syncs automatically and idempotently on reconnect.
- Status words: **Read** (cached data viewable offline), **Write/queued**
  (change saved locally, labelled waiting-to-sync, sent exactly once on
  reconnect), **Online-only** (needs live service; labelled as such, never
  faked), **Partial** (native surface exists, website depth missing).
- Evidence levels are stated per row. CI/unit/instrumented tests and the
  read-only website tour are **not** physical-device proof. Exact visual
  parity and purely-offline operation remain **unproven** until the Redmi
  14C checks in §5 pass. The only exact-parity route identified so far is
  bundling the same portal web UI in the APK (see
  `docs/anr-parity-bundled-plan-2026-12-22.md`); the native offline shell is
  an approximation and will always differ in places.
- No credentials, learner names, or staff personal data are recorded here.
  Authenticated testing must use a secure secret-input mechanism, read-only
  navigation unless a data-changing test is separately authorised, and
  sign-out/session clear afterwards.

## 1. Login and shell chrome

| Surface | Website (desktop) | App online | App offline | Visible differences / gaps | Evidence & tests |
|---|---|---|---|---|---|
| Splash / entry | Navy centred modal: crest, school name, "School Portal", motto, "Continue to sign in" | Portal page in WebView; app splash before it | Native PIN/unlock after first online enrolment | App adds its own splash + bottom utility bar (website has no bottom nav) | Website tour 2026-12-22; device screenshot pending |
| Sign-in form | Split screen: burgundy left panel (crest, serif school name, gold motto, "Explore portal features", "Sign in as PARENTS" accordion); cream right panel, white card with Email, Password + Show, red Sign in, forgot-password, secure-access note. **Website defect:** card sits below the fold at 959px height with blank cream above | Same page; this tranche centres the password form once after load so it is not below the fold. **User-reported app login errors are unresolved** (see §4) | Native login view restyled in this tranche: burgundy panel, correct school name/motto, secure-access copy, Show/Hide password, forgot/parents guidance, validation, IME Done, autofill hints, double-submit guard. Cached session (12h) then PIN; staff 30d / parent-student 14d offline authorisation | Native login is an approximation, not the split-screen page; parents accordion/explore modal not replicated natively | Unit tests for validation/policy; website tour; **app login on device unverified — defect open** |
| Header | Sticky cream bar: hamburger, term/year, Network, Offline copy, Notifications, Newsletters pills with counts, section name, Colour, Display. No permanent sidebar | Website header if desktop engages; app utility bar below | Native header mirrors order; icon-only pills at phone width to avoid clipping | Colour/Display depth partial offline; Music pill (website, overlaps content — website bug) not replicated | Parity audit docs; 360–412dp layout audits; device screenshot pending |
| Drawer (17 items) | Navy drawer ~360px: crest, school, role, icon+label rows, active pill, account/sign-out footer. Order: Overview, Textbooks, Learners, Enter marks, Timetable, School Services, Documents, Parents Feedback, Notifications, Newsletters, Analysis, Report cards, Mark lists, Students progress, Staff, Mail log, Settings | Website drawer if desktop engages | Native drawer in same order per role, incl. footer/sign-out | Icon set is drawn approximations, not Lucide; unread badges present | Live inventory 2026-12-21 + tour 2026-12-22; device comparison pending |
| Background / cards / type | Muted blue-grey/cream, white/cream rounded cards, serif navy headings, gold/blue eyebrows, pill buttons; burgundy/cream/gold/navy palette | Website styling | Native approximation: per-section palettes, 16dp cards with shadow, portal dialogs, bundled Source Sans/Serif | Animated background scenes, live palette override, exact shadows/spacing not identical | Measured parity tranche 2026-12-21; side-by-side device screenshots pending |

## 2. The 17 tabs

| # | Tab | Online (app = website, desktop permitting) | Offline read | Offline write / queued | Online-only parts | Visible differences & gaps | Evidence / tests |
|---|---|---|---|---|---|---|---|
| 1 | Overview | Full: greeting, Notifications/Newsletters cards, Overview/Performance/Data quality/Interventions long page, tools, scope selectors, KPI/awards/mark-progress, charts | Yes — computed from local replica, missing marks excluded | Scope/display choices local only | Live refresh/export of server-only data | Awards/command tools/Interventions depth is a subset; scope selects present but verify against website; counts must match scope | Unit/DAO tests; tour; device screenshot + count check pending |
| 2 | Textbooks | Assignment form + assigned/review lists, due/return | Yes (`textbook_assignments` synced) | Assign/return-type changes queued where registry supports | — | KPI/multi-select depth partial; website shows duplicated NORTH/SOUTH streams (website defect, needs mukuyujs approval to fix) | Registry v4; unit tests; device check pending |
| 3 | Learners | Filters/search, add/import, management panels, wide roster table with per-row actions | Yes (roster, placements `learner_year_placements`) | Register/edit/move/archive/bulk + paste import queued; guardian contacts staff-only | **Logins, reset password, report code** (credential never synced, by design) | Report-code column reads online-only; import/logins depth partial; table scrolls horizontally on phone vs wide desktop table | Outbox/conflict tests; Gate 0 chain test; device check pending |
| 4 | Enter marks | Scope selectors, wide entry table, remarks, spreadsheet import, approval/missing/clear panels | Yes | Marks save queued (tombstone/coalescing, >500 pagination), subject remarks + term notes queued, CSV/paste import fail-closed, blank = missing never zero | **Approve marks** (approval state not synced) | Fill-blanks/CSV present; approval/missing-follow-up depth partial; grading bands EE1 90…BE2 1 admin-editable, seeded values pinned by tests | Marks unit/instrumented tests; offline save→restart→sync-once test; device proof pending |
| 5 | Timetable | Setup cards + dense day/period grid | Yes (`timetable_periods`/`timetable_entries` synced), per-day grid tables | None | **Editing/publish** (no server push contract yet) | List/grid approximation of dense desktop grid; empty-state differences | Registry v4; device check pending |
| 6 | School Services | Ten numbered panels 01–10 (attendance, homework, events, meetings, contacts, absence, follow-up, emergency/health, admin activity…), warning banners | Yes for synced entities (attendance, homework + progress, events, meeting requests) | Attendance register queued (no duplicates), homework/events/meetings queued where supported | Sensitive support/emergency records read-only offline by policy; depth of 05/07/08/09/10 partial | Section depth uneven vs website; yellow storage/offline banners differ | Attendance/marks tests; device check pending |
| 7 | Documents | Upload card, search/category filters, document list | Cached documents open offline (all formats), metadata synced (`documents`) | Uploads queued; deletes queued | Uncached document download | Empty/loading states differ; visibility rules must match website | Documents cache/queue tests; device check pending |
| 8 | Parents Feedback | Filters/status, feedback cards, reply actions; stretched "New" pill (website defect) | Yes (`qr_parent_feedback` synced) | Reply/mark-read queued | Live QR submission by parents | Status-pill and banner differences | Outbox tests; device check pending |
| 9 | Notifications | Notice list, read/unread; opening marks read on website | Yes (`notifications`, `notification_recipients`) | Compose to whole audience + mark-read queued, auto-sync; never shown as sent before server confirms | Class/one-person targeting; actual email/SMS dispatch | Compose targeting narrower than website | Sync tests; device check pending |
| 10 | Newsletters | Compose card (audience/title/body/send type) above families list | Yes (whole-audience) | Compose/save queued where registry supports | **Email sending itself** and email-copy/class targeting — no queued-email server contract is claimed; sending happens only when online via existing paths | Recipient list depth partial | Sync tests; device check pending |
| 11 | Analysis | Scope selectors, preview/merit tabs, subject/class tables, merit download panel | Yes — computed locally (CAT/average/custom, positioning by total marks default / points optional, ties, competition ranking) | Local choices only | — | PDF/Excel export offline depth partial; chart fidelity differs | Calculation tests pinned; device check pending |
| 12 | Report cards | Selectors/actions above A4-style preview, print controls; Music pill overlaps Print (website defect) | Yes — preview + PDF generated offline, op-for-op port; attendance as fraction (e.g. 18/20), no percentage | Term notes/conduct/attendance editors queued | **Report QR / public links** — `publicCode` never syncs, pending Ian's security decision; no fake QR rendered | 5-learner online-vs-offline comparison was identical in tests; colour key/pathway/signature fidelity verify per settings; preview must equal PDF | Report tests; 5-learner comparison; device PDF check pending |
| 13 | Mark lists | Selectors/actions, very wide subject-by-learner table, download/print | Yes — compact download form, PDF + real XLSX generated offline | Local choices only | — | Website wide table vs native form; small-type table needs horizontal scroll | Export tests; device check pending |
| 14 | Students progress | Selectors, download/action buttons (some look enabled but are disabled — website defect), progress table | Yes | Local choices only | — | Download enablement/styling differs | Unit tests; device check pending |
| 15 | Staff | Account creation, password reset, pending approvals, staff/roles table; narrow cards leave right half empty on desktop | Directory read (`staff_directory`, assignments) | None for credentials | **Create account, reset password, approvals** (credential operations) | Native list vs website stacked forms/table | Role-gate tests; device check pending |
| 16 | Mail log | Filter/search above mail-history table | No | No | **Entire tab online-only** — mail PII is never synced, by design | Honest online-only card offline instead of fake data | Policy decision recorded; verify label on device |
| 17 | Settings | Very long left column of half-width cards: profile, year/term, grades/streams, subjects, exams/CATs, grading, report settings, users/roles, communications, backups | Cached settings read (`school_profile` incl. report fields/colours, grading bands, term dates, mark controls, role policy) so offline preview/PDF honour them | Display/density/zoom/motion local writes | **Settings saves** (school/report/grading/users) — need mukuyujs push whitelist/API before safe queueing; do not fake | Native section order mirrors website; palette theming partial; unsaved/saving/failure states online-only | Registry v4 field tests; device check pending |

Not a tab: **Fees** does not exist on the website yet — not implemented,
decision pending. **Music** is a website floating pill, web-only/deferred.

## 3. Cross-cutting behaviour

| Area | Website | App | Status / gap |
|---|---|---|---|
| Connectivity states | Network + Offline copy pills | ONLINE/OFFLINE/CHECKING/SYNCING/SYNC_ERROR/SESSION_EXPIRED, connectivity + API health, debounce, preserve screen/input, compact indicator | Implemented; flapping/reconnect device test pending |
| Sync | Server is source of truth | Local-first: auto-init after first online login (no manual pairing), durable outbox, WorkManager, backoff, idempotent exactly-once push, pull by registry v4/34 entities, conflicts surfaced (keep local / use server), never delete local on failure, pending never crosses accounts | Implemented + tested with fake transport; **live sync-once on device pending**; 1 change waiting since 2026-12-20 must survive install-over — do not clear app data |
| Conflict policy | mukuyujs `push.ts tryFieldMerge()` auto-merges some stale fields | App expects explicit resolution | **Policy conflict:** disabling server auto-merge needs Ian-approved mukuyujs change (production deploy) |
| Permissions | Role-based tabs/actions | Cached permission snapshot enforced in repositories; account/school isolation A→logout→B | Implemented; per-role device check pending |
| Downloads/files | Browser downloads/print | Safe filenames, open/share/print, retry, queued uploads, cached opening | Implemented; device check per format pending |
| Dates/numbers | Africa/Nairobi | Africa/Nairobi, no UTC shift; missing marks excluded, never zero; attendance fraction | Pinned by tests |
| Updates | Web deploy | Self-update from GitHub Releases, signed, same certificate, verify APK; never forced offline | Release publication ≠ device updated; confirm version on device |

## 4. Unresolved defects — diagnosis plan (do not claim fixed)

### 4.1 App login errors (user-reported, unresolved)

Successful website login does **not** prove app login works; diagnose
separately. Capture, in order:

1. Exact app version, device/Android/WebView version, online vs offline,
   cold start vs resume, and the exact error text/screenshot (redacted).
2. Which login surface failed: online WebView portal login, native
   email/password, PIN unlock, or cached-session restore — each has a
   different root-cause set (redirect/cookie/service-worker, viewport
   below-fold form, session expiry, offline authorisation save, SQLCipher
   open, clock skew).
3. Timing: tap-to-response, any freeze duration, whether retry succeeds,
   whether it follows an update/install-over or data-clear.
4. Redacted diagnostics only: sync/auth state codes, never passwords,
   tokens, or learner data. Test accounts via secure input; never alter
   school records while diagnosing.
5. Reproduce on emulator + Redmi 14C with synthetic/test account before
   changing code; add a regression test for the confirmed cause.

This tranche's login changes (native parity/validation/double-submit guard,
centring the online form) are **candidate fixes, not a verified fix** for
the reported error until the failing path is reproduced and retested.

### 4.2 "App not responding" (user-reported, unresolved)

Distinguish a true Android ANR (system dialog, main thread blocked ≥5s)
from a portal/browser warning, slow page load, or login delay. Capture:

1. Steps + screen + timing, app version, device/Android version, network
   state, data scale (enrolled account, pending/conflict counts).
2. Whether the system ANR dialog appeared ("Wait"/"Close app"), and any
   ANR trace / logcat / Play-style vitals available; screenshot redacted.
3. Suspects already mitigated in earlier tranches (verify, don't assume):
   whole-document MutationObservers, HTML-intercept double-fetch,
   synchronous JS-bridge envelope saves, concurrent sync systems, dashboard
   full analysis + integrity checks at startup, PIN hashing on main thread,
   service-worker cached mobile HTML. Remaining planned: skip intercept
   when document-start is supported, lighter dashboard, async bridge
   dedupe, single sync slot, PIN off main thread.
4. Acceptance: cold start online + airplane-mode PIN, wide-table scroll,
   rotation, marks save, report PDF, restart, reconnect sync — no ANR
   dialog, responsive input, on the Redmi 14C at real data scale. CI green
   is not ANR proof.

## 5. Desktop-layout verification on actual hardware

Emulator/browser checks are necessary but not sufficient. On the Redmi 14C
(Android 16), with the tranche build installed over existing data:

1. Cold open online: login in desktop arrangement (split panel, form
   visible without hunting), screenshot + version.
2. Sign in: Overview desktop layout (header pills, drawer, wide cards),
   `innerWidth >= 1024` behaviour — no mobile/hamburger-only layout, no
   clipped sidebar/dialogs, wide tables scroll horizontally, controls
   one-line and tappable.
3. Survives: login redirect, tab navigation (all 17), reload, rotation
   portrait↔landscape, background/resume, reconnect after airplane mode,
   large Android font/display-size settings.
4. Offline: airplane mode cold start → PIN → Overview/Learners/Marks/
   Report cards arrangement vs website screenshots side by side; save a
   mark offline, restart, reconnect, confirm sync exactly once and the
   waiting change from 2026-12-20 survives.
5. Record pass/fail per tab with redacted screenshots; any mobile-layout
   screenshot reopens the desktop defect with the §4.1 capture list.

## 6. Test status summary

| Kind | Status |
|---|---|
| Automated unit/instrumented (CI) | Gate for this tranche; results recorded on the PR. Includes desktop-policy, marks, sync/outbox, report, Gate 0 chain tests |
| Live website (read-only tour) | Done 2026-12-22 desktop, super-admin; defects listed above are website-side and need Ian approval before any mukuyujs production change |
| Live backend sync | Fake-transport tested; live exactly-once sync from device **unverified** |
| Physical device (Redmi 14C) | **Unverified** for this tranche: desktop layout, login error, ANR, airplane-mode parity, sync-once all pending §5 |
| Merge / release / production backend | Not authorised by this document; separate explicit approval required |

## 7. Known gaps needing decisions or server work

- Bundled-portal spike for exact offline identity (mukuyujs exception,
  no deploy) vs continuing native approximation.
- mukuyujs push whitelist/API for: settings/staff/timetable editing,
  marks approve, class/one-person/email-copy compose, queued email
  dispatch contract. Until then those stay honestly online-only.
- Disable mukuyujs field-merge auto-merge for explicit conflict
  resolution (production).
- Report QR/`publicCode` syncing security decision; Fees existence;
  mail-log never-sync policy stands.
- Website defects (login card below fold, Music overlap, duplicated
  streams, stretched pill, disabled-looking downloads, empty
  Timetable/Documents, read-only grouping online) — fix only with Ian
  approval, as merging mukuyujs deploys production.


## 8. Verification addendum (prioritized repair tasks)

Current-state check: inspection base `e4d1153`/2.0.303.1 is superseded.
Merged since: PR #65 `3d79f73`/2.0.306.1 and PR #66 `844eb62`/2.0.310.1
(desktop service-worker/head/Client-Hints). This tranche is unmerged;
no merge, release, or production-backend change is authorised here.

Confirmed defects / risks (source-verified, exact files):
- `ShellLoginView.java`: `setAutofillHints` (API 26) was called
  unguarded with minSdk 23 — crash risk on Android 6/7 login. Fixed in
  this tranche with an SDK guard; IME listener now only submits on Done.
- `OfflineCacheStore.java`: legacy Room facade still uses
  `allowMainThreadQueries()` for UI compatibility callers. This is a
  confirmed ANR risk, not yet a proven ANR cause; removing it safely
  requires migrating those callers to async APIs, so it is documented,
  not blindly removed.
- `ReadinessVerifier.java` / `DatabaseKeyManager.java`: full
  `PRAGMA integrity_check` exists; must stay off startup/main paths and
  be measured on device before any ANR claim.
- Login: website browser success proves website login only. App paths
  (WebView portal, native enrolment, PIN unlock) remain separately
  unverified; capture exact error/HTTP code/sanitised metadata/logcat
  on device, never passwords/tokens/learner data.
- ANR: user report remains open. Distinguish system ANR dialog from
  portal warning/slow load; collect steps, timestamp, version, device,
  trace/logcat. CI/unit success is not ANR resolution.

Test separation: static/source inspection done for this addendum;
automated tests are the PR CI gate; browser website tour done read-only;
live backend/account sync unverified; emulator only via CI
instrumentation; physical Redmi 14C acceptance unverified. No Android
runtime result is claimed from this environment (no device/adb/SDK/APK).
