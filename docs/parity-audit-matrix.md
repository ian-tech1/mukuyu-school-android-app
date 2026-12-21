# Mukuyu portal ↔ native Android parity audit matrix

Date: 2026-12-20. Portal spec: `../ui-parity/portal-spec.md` (mukuyujs @
`834ac32`, read 2026-12-20). Native tree: this copy
(`parity2-visual/android`, based on the UI-parity tranche #44 tree
plus tranche C fonts/background/pixel-close). Appearance = visual
match to spec; Features = functional match. Status key:
**Native** = built natively, works offline from Room;
**Partial** = native surface exists, portal features missing;
**Portal-only** = WebView online / "internet required" offline
(TabRouter default for non-native tabs); **Missing** = no route.

Native-by-default tabs (TabRouter): home, learners, marks,
reports, services, settings. Everything else is Portal-only
unless server tab-route flags say otherwise.

## 1. Shell / chrome

| Portal element | Native appearance | Native features | Status |
|---|---|---|---|
| Tokens (navy/brass/paper/card/line/good/warn/bad/info) | Exact hex in `BrandTokens` + `brand_tokens.xml` (tranche C fixed good/warn/bad/info/on-navy drift) | Super-admin live palette override + Forest/Royal/Burgundy palettes **not** applied natively | Partial |
| Fonts Source Sans 3 400/500/600/700, Source Serif 4 560/700 | Bundled subset TTFs (389 KiB total, OFL 1.1 licences in assets), wired through `PortalUi`; serif 600 stands in for 560 (no static 560 published) | Same in report PDF | Native |
| Animated background (cosmic beams + paper overlay, 18 scenes/30 s, per-section colours) | Approximation: `PortalBackground` beams+stars under 88% paper, per-route palettes, 10 fps sibling view; shadow-card tint cycle #fffefa→#f1f9ff→#fff7e9 5.4 s staggered | Settings toggle; auto-off on animator-scale 0 / power-save; stops on pause/detach. No nature videos, no 18 scenes | Partial |
| Header: hamburger 40×40, term+year, network pill, notifications/newsletters pills+badge, view label, Colour + Display pills | Hamburger, term+year (falls back "Mukuyu JSS"), Network/Offline pill, Display pill → Settings; card bg + line border, px16 py12 | Notifications/newsletters/Colour pills omitted (phone width); Display opens Settings-lite, not the popover (no palette/font-size/compact toggles there beyond density/zoom/motion) | Partial |
| Drawer w320 navy, logo 48 + MKJ chip, serif "Mukuyu JSS", "Exam portal" brass-soft, close X, h56 rounded-xl rows, active gradient+brass border+3dp bar, footer name/email/sign-out | Matches incl. scrim, gradient, bar, MKJ chip; footer shows role + online state | No name/email (not in shell extras), no Sign out, no unread badges on Notifications/Newsletters rows, menu order differs (see §3) | Partial |
| Bottom navigation | Android-only adaptation (portal has none): card bar, line top border, navy pill selected, 12sp semibold, 4 primary + More | Labels mirror drawer titles | Native (adaptation) |
| Sync status header | Android-only slim bar under header (paper, semibold headline, tap → sync centre) | Pending/conflict/blocked counts, last-sync | Native (extra) |
| Offline/error banners | Message pages + toasts; no amber offline banner component | — | Partial |
| Logo/seal/branding, loading identity | Brand drawable in drawer; login title serif; no seal SVG, no orbit-ring loading screen | Uploaded-logo override not read natively | Partial |
| Icons (Lucide) | Text glyphs only (☰, ✕, ●); no icon set | — | Partial |

## 2. Tabs (portal menu order)

| Portal tab (roles) | Native appearance | Native features | Status |
|---|---|---|---|
| Overview (staff) | See §4 | See §4 | Partial |
| Textbooks (teacher/admin) | **No native tab at all** (not in ShellTabs) | — | Missing |
| Learners (staff) | See §5 | See §5 | Partial |
| Enter marks (staff) | See §6 | See §6 | Partial |
| Timetable (all) | Portal-only message/fallback page | No timetable entity in Room | Portal-only |
| School Services (all) | Hero + 01 Daily roll section card match; sections 02–10 absent | Attendance register only (staff); non-staff get message page | Partial |
| Parents Feedback (staff) | Portal-only | — | Portal-only |
| Notifications (all) | Portal-only page; Overview card + unread chip native | Unread count from Room; list/read/receipts not native (NotificationEntity synced) | Partial |
| Newsletters (all) | Portal-only page; Overview card native, chip always "0 unread" | No newsletter entity | Portal-only |
| Analysis (permitted) | Portal-only; Overview "Performance" segment routes here | — | Portal-only |
| Report cards (permitted) | See §7 | See §7 | Partial |
| Mark lists (permitted) | Portal-only (merit DenseTable inside Enter marks is the only native list) | — | Portal-only |
| Students progress (teacher/admin) | Portal-only | — | Portal-only |
| Staff (super/deputy/privileged) | Portal-only; native role gate is super_admin+admin only (deputy/privileged roles not modelled) | StaffDirectoryEntity synced, unused in UI | Portal-only |
| Mail log (super/deputy) | Portal-only; native gate super_admin only | — | Portal-only |
| Settings (all, last) | Portal-style page; density/zoom/motion toggles, sync/offline/portal buttons | School settings/accounts/policy portal-only; no Display popover parity (palette, font/text size, panel colour) | Partial |
| My results (student/parent, if allowed) | Tab exists (family primary) but routes Portal-only; no native results surface | Parent/student see Overview? No — home is staff-only; family landing is My results/portal fallback | Portal-only |

Menu order native: Overview, Learners, Enter marks, Timetable,
(My results), Analysis, Report cards, Mark lists, Students
progress, Staff, Mail log, Notifications, Newsletters, School
Services, Parents Feedback, Settings — differs from portal order
(Textbooks 2nd; Services/Feedback/Notifications/Newsletters
before Analysis). Drawer also appends Sync and conflicts /
Offline setup / Open school portal (Android extras).

## 3. Overview (dashboard)

| Portal feature | Native | Status |
|---|---|---|
| Eyebrow SCHOOL OVERVIEW, brass viewing line, serif greeting (morning/afternoon/evening/night + full name), date·role·school line | All present; viewing = last term/year "All grades · All streams" (not user-chosen scope) | Partial |
| Teacher workspace card + assignment chips + Open marks/timetable/attendance | Absent (shortcut grid instead) | Missing |
| Notifications/Newsletters comms cards min-h96, unread pills | Present, shadow-card tint cycle; newsletters count hardcoded 0 | Partial |
| Section tab bar Overview·Performance·Data quality·Interventions | Present visually; Performance → Analysis tab, other two toast "opens in portal" | Partial |
| Command card (search `/`, refresh `R`, CSV export, print, snapshot, row density, filters, pin) | Card shell present with offline summary; none of the tools | Missing |
| Period/scope card (year/term/grade/stream selects, closing/opening dates) | Absent; scope fixed | Missing |
| Textbooks banner | Absent | Missing |
| School mean by year tiles | Absent | Missing |
| KPI tiles: Learners in scope / School mean / Top class / Top stream | 2 tiles: Learners in selected scope / Classes on this device (honest local counts) | Partial |
| Awards card, Mark-entry progress card | Absent | Missing |
| Performance: subject-means chart, leading learner, focus board (search/pin/compare) | Absent | Missing |
| Data quality: 17 cards | Absent | Missing |
| Interventions: 10 governance cards + role coverage | Absent | Missing |
| Android extras | OFFLINE MODE READY line, sync headline/last-sync in workspace card, shortcut grid | Native (extra) |

## 4. Learners

| Portal feature | Native | Status |
|---|---|---|
| Serif h1 + exact sub copy | Present | Native |
| Year/Grade/Stream filters, Auto-create student logins | Absent (search only) | Missing |
| Duplicate-names warning, promote class, delete-all (super), bulk move/archive selected, archived restore, new-logins result | Absent (duplicate confirm on register exists) | Missing |
| Search "Search name" | Present (name/admission) | Native |
| Add form (No./name/gender/Add learner) | Register/edit form card: name, roll, gender, grade, stream, admission, guardian section; Save/Clear/Archive | Partial (superset in guardian, no inline table edit) |
| Import paste/upload spreadsheet + preview | Absent | Missing |
| Table: checkbox, No., Name, Admission, Entry cohort, Gender, Report code, actions (Move up/back, Reset password, Logins, Archive) | Tap-to-open table-style rows: name, admission, class chip, pending-sync; no cohort/report code/gender columns, no row actions except Archive in form | Partial |
| Login creation card (student/parent) | Absent | Missing |
| Offline CRUD + outbox sync, role scoping, read-only family view | Present | Native |

## 5. Enter marks

| Portal feature | Native | Status |
|---|---|---|
| Serif h1 + exact sub, PeriodBar (closing/opening) | H1/sub present; year/term spinners, no term dates | Partial |
| Grade/Stream/Subject/Exam selects | Present (stacked filter-label selects) | Native |
| "Marks out of" max input + 34/50 entry | Absent; percentage entry only (hint text present) | Missing |
| Read-only warning, hint card | Present (read-only notice; hint as muted text) | Partial |
| Progress "This sheet · filled of n (%)" + bar | Present (tranche C) | Native |
| Table No./Learner(+stream·mean, last saved by)/Score h44 w96/Level code·remark | Rows: name, admission/pending meta, score h44 w96, level code coloured by tone; no roll no., mean, last-saved, remark | Partial |
| Save this subject / Fill blanks from previous CAT / Download CSV | Save present (offline outbox); fill-blanks + CSV absent | Partial |
| Subject remarks card | Absent (SubjectRemarkEntity synced) | Missing |
| Spreadsheet import grid, clear-bulk (super), approve marks, missing-marks/teacher follow-up | Absent | Missing |
| Merit list | Present (DenseTable, portal table styling) — portal equivalent is Mark lists/Analysis | Native (extra here) |
| Missing = blank never zero; grading bands | Present, tested | Native |

## 6. Report cards

| Portal feature | Native | Status |
|---|---|---|
| Serif h1 + exact sub (logo + QR) | Present copy; QR not generated | Partial |
| Recalculate pathways / Copy report links / Print this card | Print via PDF actions; recalculate/copy-links absent | Partial |
| PDF orientation select | Absent (fixed A4 landscape) | Missing |
| PeriodBar; download range (term/year/custom), term-names/pathway checkboxes, blue Download PDF + rose Download all | Year/term/exam checkboxes; individual (blue) + whole-class (rose) generate buttons; no range/orientation options | Partial |
| Search learner, Grade/Stream/order/learner selects | Search by name/admission (local DB, role-scoped), grade/stream/learner selects, class-set order select (best to lowest / admission number / name) | Native |
| Mark display bar (levels/points toggles) | Absent | Missing |
| Report sheet (header logos, vision/mission/motto, QR box, colour key, subject table, KJSEA pathways, footer/signatures, position aside) | PDF: navy/brass header, school name serif, motto/address/phone/email, learner line, subject/exam table, totals/average/level, positions or honest unavailable note, notes, pending-sync disclosure; no QR, colour key, pathway boxes, signatures, aside | Partial |
| Pathway editor + Attendance/conduct editor cards | Absent (attendance summary read into PDF) | Missing |
| Preview/Open/Share/Print/Save to Downloads | In-app sheet preview before download (same bundle/layout ops as PDF, page prev/next, zoom/pan) plus Open/Share/Print/Save to Downloads; Save as… deliberately unimplemented (SAF gap message) | Partial |

## 7. School Services / attendance

| Portal section | Native | Status |
|---|---|---|
| Hero gradient navy→#1b4774→#2e7182, eyebrow, serif 30, exact sub | Present | Native |
| Stat tiles Attendance/Homework/Events/Meeting requests | Absent | Missing |
| 01 Daily roll: date + class select, Learner/Roll/Status table, Save class register, counts footer | Present: grade/stream/date pickers, table rows (name, admission meta), status cycle button tinted by status (portal uses select), Mark-all-present extra, fraction + breakdown summary; unmarked stays unmarked | Partial |
| 02 Homework, 03 Transcript CSV, 04 Events, 05 Guardian contacts/log, 06 Meeting requests, 07 Staff absence, 08 Follow-up log, 09 Emergency/health, 10 Admin activity | All absent; no entities for most | Missing |

## 8. Android-only surfaces (no portal equivalent)

| Surface | Appearance | Status |
|---|---|---|
| Offline setup / first sync / OFFLINE MODE READY | Portal fonts/tokens, serif banner, primary/ghost buttons | Native |
| PIN unlock / sign-in (ShellLoginView) | Navy bg, serif title, rounded-2xl card, portal inputs/buttons; no logo/seal | Partial |
| Sync centre + conflicts (keep mine / use server) | Serif h1, portal buttons | Native |
| Self-update, downloads, PDF viewer, offline help | Legacy screens, not portal-styled | Partial |

## 9. Recommended next order

1. **Menu order + Textbooks tab stub** — reorder ShellTabs to
   portal order, add Textbooks (Portal-only) so drawer/bottom bar
   match; cheap, high visibility. Also deputy/privileged role
   gates for Staff/Mail log.
2. **Overview data cards from existing Room data** — period/scope
   selects (structure DAO has years/terms/grades/streams), KPI
   School mean/Top class/Top stream, mark-entry progress,
   subject means; all computable offline, biggest Overview gap.
3. **Notifications native list** — entity already synced; list +
   mark-read + drawer/header badge; then Newsletters entity/sync.
4. **Marks completions** — subject remarks card (entity synced),
   fill-blanks-from-previous-CAT, CSV export, last-saved-by meta.
5. **Learners table columns + actions** — roll/cohort/gender/
   report-code columns, archived restore; then import + logins
   (needs server endpoints — check sync registry first).
6. **Report sheet fidelity** — QR code, colour key, pathway
   boxes, signatures/aside in PDF; orientation + order selects.
7. **Services 02–04** (homework, transcript CSV, events) — needs
   new synced entities + server work; 05–10 are restricted-data
   decisions first.
8. **Display parity** — palette override/palettes, font/text
   size, compact spacing applied natively; header icon pills.
9. **Timetable / Analysis / Mark lists / Students progress /
   Parents Feedback / Staff / Mail log native** — in that order
   (timetable most-used; analysis reuses Overview aggregates).
10. **Family My results native** — results from marks replica;
    currently family users get the weakest offline app.

## 10. Arrangement parity tranche (2026-12-21, Ian: offline display
## and arrangements same as online)

Shell chrome now matches online: portal header order (menu, term,
network, Notifications/Newsletters icon pills with unread badges,
Colour, Display); drawer in exact portal order per role including
Textbooks (2nd for staff/student) and Documents (after
Newsletters), footer name/email/Sign out; bottom bar is the online
app's navy utility bar (Back, Home, Refresh, Sync, Offline,
Updates, Downloads) instead of tab pills — navigation is the
drawer, as online. The permanent sync bar is gone; an amber
portal-style banner shows only when offline or work is
waiting/conflicting/blocked.

Overview follows portal section order: greeting, teacher workspace
(teachers), Notifications/Newsletters cards with real unread
counts, section tabs anchor-scrolling to Overview/Performance/
Data quality/Interventions in one long page, command card,
period/scope card, Textbooks banner, KPI tiles (Learners in
selected scope, School mean, Top class, Top stream), awards,
mark-entry progress, subject means, leading learner, grade
ranking, top five, distribution, interventions watchlist — all
from the local replica, missing marks excluded. Android shortcut
grid and "Open school portal" removed from Overview.

Learners: portal order (search, add form, table) with table header
No. | Name | Admission no. | Entry cohort | Gender (report code
not synced). Enter marks: PeriodBar-first picker order
(year/term, grade/stream/subject/exam), table header
No. | Learner | Score | Level, "Download this sheet (CSV)".
Report cards: download-options card first, portal button labels
"Download this PDF" / "Download all, best to lowest", selects
after. School Services: gradient hero, Attendance tile label,
sections 01-10 only (Textbooks/Documents are drawer tabs now).
Settings: account/school cards first, then Quick display, then
offline/sync. My results Documents button replaces dead
Report cards button.

Remaining gaps (honest): Overview period/scope selects are a
scope line, not editable selects; awards/command tools are a
subset; Interventions has 1 of 10 governance cards; Learners
filters/import/logins and report-code column absent; marks
fill-blanks/subject-remarks/import/approve/missing-follow-up
absent; report mark-display absent (search/order/sheet preview native);
timetable is a list, not a day/period grid; staff/results/
progress are lists, not tables; mail, class-parent notices,
class newsletters, timetable editing and fees remain online-only
(fees does not exist online); report QR not synced. Exact parity
is not claimed until Ian compares side by side on his Redmi 14C.

## 2026-12-21 device-feedback tranche (after 2.0.213.1)

Ian's Redmi screenshot: header pills clipped (Display cut off, term
invisible), duplicated sync banner text on the Sync screen, plain
un-carded Sync screen, and "Retry sending now" refusing a waiting
change. Root causes and fixes:

- Header forced every pill label visible; the portal hides
  Notifications/Newsletters/Colour/Display labels below sm (640px).
  Native header now uses exact portal measurements (px-16/8 py-12,
  menu 40, term truncate, network h-8 11px good/warn, h-10 pills)
  and icon-only pills below 640dp. Nothing clips at 360dp.
- Sync centre is portal cards (status card + conflicts card); the
  amber banner is hidden on the Sync route (no duplication); the
  last sync error reason shows in the status card.
- Retry only re-queued FAILED operations and never ran sync.
  `prepareSendNow()` clears backoff for waiting + failed, the shell
  triggers a sync run, foreground-online auto-syncs, and SyncEngine
  pushes even when pull fails (pull error still surfaces) so a
  waiting change can no longer starve silently.
- Bottom bar identical online/offline: 56dp brand-navy, 48dp
  navy-light buttons, 9sp paper labels, no divider.
- Online login desktop: 1280px canvas fitted by overview mode (no
  initial-scale fight), viewport pinned at page-start and across SPA
  navigations, sign-in popups included, silently persisted phone
  mode reset (desktop_mode_v2), portal-navy backgrounds everywhere
  pre-load (no white/grey flash), loading overlay hides at first
  paint, configChanges covers uiMode/density/fontScale.
- Gap closings: Overview year/term/grade/stream scope selects;
  Learners grade/stream filters + horizontally scrolling roster
  table; Enter marks "Fill blanks from the previous CAT"; Report
  cards learner search; Timetable per-day grid tables; Staff / My
  results / Students progress tables.

Still open: Overview awards/command/Interventions depth, Learners
import/logins, marks subject-remarks editor + import/approve,
report sheet preview/order, mail/class newsletters/timetable
editing/fees online-only, report QR not synced. Exact parity and
purely-offline remain unproven until Ian's device comparison and
airplane-mode Gate 0 pass.

### Live portal inventory corrections (2026-12-21, Ian logged in)

Ground truth: drawer 17 items (Overview, Textbooks, Learners,
Enter marks, Timetable, School Services, Documents, Parents
Feedback, Notifications, Newsletters, Analysis, Report cards,
Mark lists, Students progress, Staff, Mail log, Settings) —
offline drawer matches exactly. Top bar centre TERM / Network /
"Offline copy" / Notifications / Newsletters, right module label
+ Colour + Display — offline header now shows Offline copy pill
and module label at wide width (hidden narrow, no clipping).
NO bottom navigation online: app utility bar slimmed to 52dp
clearly-app-chrome, identical online/offline. Floating Music
pill overlaps content online — overlap bug not replicated.
Known arrangement gaps vs inventory: Overview Interventions
(21 tiles + 10 advanced insights online; offline subset),
Learners Report code column + per-row actions (report code not
synced), Mark lists offline merit table is an extra (online has
no preview), Students progress downloads disabled online,
Settings narrow left column online.

Online errors needing Ian approval to fix on the website
(mukuyujs merge deploys production): read-only-offline grouping
while online; Room persistence warnings in School Services /
Parents Feedback; duplicated NORTH/SOUTH streams + quick-select
chips in Textbooks; stretched New pill in Parents Feedback;
empty Timetable/Documents; Music pill overlap; login card low /
heading wrap / yellow truncation / Browser tip overlap.

## Update 2026-12-21 (parity5 tranche, from 2.0.218.1)
Overview KPIs now actually scoped by Year/Term/Grade/Stream
(previously scope selects only relabelled and mean/top tiles were
always dashes — null DAO parameters matched no rows). Interventions:
21 tiles + 10 advanced insights + data-quality grid + role coverage
computed from Room, grade-scope + active-only + CSV export; Fees,
mail follow-up, support cases honest unavailable (not synced / no
portal module). Tile titles are honest equivalents — exact online
titles unconfirmed until device comparison.
Learners: Report code column present but reads "Online only"
(report-access credential never synced — by design); row actions
Edit/Move up/Move back/Archive native with outbox, Logins/Reset
password honest online-only; paste import native (validated,
all-or-nothing, Room+outbox one transaction).
Enter marks: subject remarks editor native (subject_remarks synced,
wired through shell gateway); CSV/paste import native fail-closed,
blank = missing never zero; obtained/maximum scores accepted;
approve honest online-only (approval state not synced).
Report cards: in-app sheet preview (same bundle/layout as PDF),
class-set order Best-to-lowest (bug fixed: was name order) /
Admission / Name; cohort-completeness database assignment fixed so
positions can show; QR still not synced.
Gate 0 chain test added (enrol all registry entities -> READY ->
cold PIN -> offline mark -> restart -> report -> sync exactly once
-> conflict), plus lost-push-response and waiting+failed retry.
Registry in this tree is v2 / 31 entities.
360-412dp audit fixes: header network pill dot-only <412dp, bottom
bar font, drawer bar slot, PortalUi button/chip/spinner clipping,
DenseTable shared column widths, picker orders, homework/textbooks/
meetings on-screen pickers (were dead ends), documents search,
scrollable dialogs, attendance status width.

## Measured visual parity tranche (2026-12-21, after Ian rejected 2.0.220.1)

Method change: Robolectric native-graphics screenshots at
360/390/412dp (login/first-sync/sync centre rendered and
inspected; bundled fonts/logo stubbed in harness, so layout/
spacing/colours/radii/text sizes are real, font rendering is
not) plus measured portal-vs-native audit tables per screen
group against portal-spec.md and web source. Device
screenshots remain final proof; exact parity NOT claimed.

Biggest measured misses fixed: drawer rows h56/text20 ->
h46/text16 on phone (portal mobile), header px8->px16 with
drawn Lucide-style icons replacing emoji, network pill label
always, badges always shown incl. 0, body line-height
1.25->1.43, DenseTable row heights 48->37/33 with dividers,
card margin 12->16, small buttons min-h44->36.
Plain legacy screens restyled portal (Ian's Updates
screenshot: title under status-bar clock, raw release-notes
wall, grey buttons): Updates/Downloads/Help/PDF/Splash/
NativePortal/OfflineData + login/first-sync/setup/PIN/sync;
status-bar insets fixed everywhere; release notes summarised
with Show full toggle. Online double header removed.
Overview/Analysis: exact titles/order incl. Interventions 21
+ advanced 10, Data quality 22 tiles + 19 cards, All
grades/All streams working, portal mean semantics.
Learners bulk move/archive + archived restore; marks out-of
card + missing-marks card; report attendance/conduct editor,
roll order; Mark lists = portal compact download form (PDF +
real XLSX, no preview); Students progress downloads
implemented; family report preview/PDF.
Timetable weekly grid days x bell periods; Textbooks KPIs/
assign/CSV/All-Shared-Individual; Services 01-10 exact
kickers/role gating; Feedback reply/mark-read outbox;
Notifications/Newsletters compose + mark-read; Staff forms
honest online-only (credentials); Mail log honest online-only
card wired; Settings portal section order.
Still honest online-only: report code/logins/reset/approve,
mail, fees (does not exist online), QR, timetable editing,
staff credentials, palette theming. Website errors unchanged,
need Ian approval (mukuyujs merge deploys production).
