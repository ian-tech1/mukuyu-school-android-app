# Airplane-mode acceptance: Redmi 14C script and evidence checklist

Purpose: prove, per role and release candidate, that the APK purely
works offline after one online enrolment/bootstrap — or record
honestly that it does not yet. A cached page, read-only snapshot or
CI test pass is **not** this proof. No purely-offline claim may be
made until this script passes with the evidence pack below.

Automated preparation already staged (CI must run it; it does not
replace this script): `OfflineAcceptanceInstrumentedTest` (API 23,
fake transport: enrol/bootstrap → READY, offline PIN unlock
wrong/correct, offline marks + attendance, DB close/reopen restart
proxy, reconnect push applied exactly once, conflict surfaces with
local value retained) and `ShellWiringInstrumentedTest` (native
routing/selection with a fake gateway).

## Prerequisites — what Ian must supply

Never send passwords/PINs in chat, email, screenshots or documents.
Credentials are entered by Ian (or the tester) directly on the device
/ secure entry only.

1. **Designated test accounts** (not real staff/parent accounts):
   one test teacher (assigned to the test class/subject), one test
   parent linked only to the test learner, and — for the full gate —
   test admin/super-admin and test student. Ian confirms the account
   labels exist; passwords stay with Ian and are typed on-device.
2. **Designated test records:** one test class/stream, test subject,
   test exam/term, and at least two test learners whose marks/
   attendance may be changed freely. Genuine learner marks are never
   altered for testing. Ian confirms the test class/learner labels.
3. **Release candidate identity:** APK versionName/versionCode,
   signing stream, APK SHA-256, Android commit, website commit +
   Vercel deployment, migration version, protocol/registry version,
   and which flags are on (shell, per-tab routes, sync engine, push,
   first-sync, enrolment per role). Enrolment opens for test accounts
   only until this gate passes.
4. **Encryption decision resolved** (`structured-db-encryption-decision.md`)
   before real-account enrolment; test-account enrolment on the
   Redmi 14C follows the same build/flags as the pilot.
5. A second authorised device or the website, to verify convergence,
   and a web user who can change the same test mark for the conflict
   drill.
6. Cleanup agreement: test marks/attendance created during the script
   are reconciled/removed afterwards and real-record counts are
   proven unchanged.

## Script (per role; teacher first, then parent)

Record pass/fail per step. Any automatic-failure item (below) fails
the gate; there is no aggregate "mostly passed".

### 0. Record the build
- [ ] APK version/code, signing stream, SHA-256, commits, deployment,
      migrations, flags, device (Redmi 14C, Android/API, free storage),
      tester, date/time (EAT).

### 1. Online enrolment and bootstrap
- [ ] Install the candidate over the existing app (same signing
      stream; never uninstall with pending work). Note upgrade result.
- [ ] Sign in online with the designated test account (secure entry
      on device). Set the offline PIN on device (tester-chosen,
      recorded nowhere).
- [ ] First-sync shows per-module counts; partial state is labelled
      not ready; interruption (toggle Wi-Fi mid-bootstrap) resumes
      without restarting from zero or faking ready.
- [ ] `OFFLINE MODE READY` appears only after verification, showing
      account/role, scope counts, last sync (EAT), offline expiry,
      pending/failed/conflict = 0, and which tabs still need internet.
- [ ] Scope check: teacher sees only assigned class/subject scope;
      parent sees only the linked test learner. Out-of-scope records
      are absent, not merely disabled.

### 2. Go offline and unlock
- [ ] Force-stop the app, remove from recents.
- [ ] Airplane mode ON; Wi-Fi and mobile data OFF; confirm no VPN/
      tethering route; photograph/record network indicators (no
      credentials in frame).
- [ ] Reopen offline: native shell opens, no WebView blank page,
      spinner-forever or "check connection" dead end.
- [ ] One wrong PIN fails generically (no data/counts leaked);
      correct PIN unlocks offline with no server contact.
- [ ] Sync header states offline/not-synced honestly with last-sync
      time; it does not claim "Synced".

### 3. Offline work (teacher)
- [ ] Open Enter marks; pick test class/stream/subject/exam/year/term
      from on-device lists; roster pre-fills from local data.
- [ ] Change one test learner's mark to a recorded test value; leave
      another blank (blank = missing, never zero). Save: pending
      count increases, cell/sheet shows waiting-to-send.
- [ ] Invalid mark (e.g. 101) is rejected and saves nothing.
- [ ] Attendance: open register for test class/date (today, EAT);
      mark test learners present/absent; one left unmarked stays
      unmarked. Save: pending count increases again.
- [ ] Learners list and (if in build) report selection work from
      local data; any section not native offline states
      internet-required honestly (open one WebView-only tab to check).
- [ ] Rotation + font-size increase: no clipped controls/tables;
      TalkBack can reach save and reads row values.

### 4. Restart survival (still offline)
- [ ] Force-stop + reopen offline; unlock; mark, register and pending
      counts are exactly as saved.
- [ ] Restart the phone (airplane mode still on); reopen; unlock;
      same values and pending counts. No clear-data, reinstall or
      reconnect was needed at any point.

### 5. Parent scope (separate run)
- [ ] Enrol/bootstrap online as test parent; READY shows linked
      learner only.
- [ ] Airplane mode; unlock; linked test learner summary visible;
      no marks/attendance entry offered; searching/guessing another
      learner finds nothing; staff tabs absent.

### 6. Reconnect and convergence
- [ ] Airplane mode OFF. Sync (manual or automatic) uploads pending
      work once: pending → 0, no duplicates on retry (toggle
      connectivity once mid-sync; resume is safe).
- [ ] Website shows the exact test mark and attendance values; audit
      identifies test actor/device without secrets.
- [ ] Second authorised device (or fresh web session) receives the
      same values via delta.
- [ ] Sync header now shows Synced + new last-sync time (EAT).

### 7. Conflict drill (mandatory)
- [ ] Teacher bootstraps, goes offline, edits test mark A→B.
- [ ] Web user changes the same test mark A→C meanwhile.
- [ ] Teacher reconnects: C is not silently overwritten; device shows
      conflict with base/phone/school-system values (actor/time where
      authorised) in Sync and conflicts.
- [ ] Resolve (keep mine); website, phone and audit agree afterwards.
      Repeat automated variants (take server / edit) in CI evidence.

### 8. Expiry / lockout / upgrade drills (test configuration only)
- [ ] Repeated wrong PINs escalate lockout; correct PIN works after;
      pending work preserved throughout.
- [ ] Offline window expiry (controlled clock/test config, never
      production-record manipulation): app locks, pending preserved,
      online re-auth renews without duplicating operations.
- [ ] Upgrade with pending work: install next candidate over the top
      with pending > 0; pending survives and syncs after.

### 9. Cleanup and reconciliation
- [ ] Test records restored/removed per agreement; real-record counts
      before/after agree; test devices revoked or left enrolled by
      explicit decision; flags returned to agreed state.

## Automatic gate failure

Offline unlock needs network; READY after incomplete bootstrap;
queued change lost on force-stop/restart/upgrade; duplicate on retry;
silent conflict overwrite; parent/student receives another learner's
records; teacher uploads outside assignment or through a lock contrary
to server rules; sync bypasses permission re-checks; logout/switch/
expiry/key failure destroys pending work; recovery requires
clear-data/reinstall; WebView-only function presented as
offline-ready; genuine records altered without authorisation;
evidence does not identify exact builds; any open data-loss/
permission/duplicate defect.

Conditional pass only for non-data, non-permission defects with a
written limitation, Ian's explicit acceptance, named roles/devices,
fix owner/phase, and non-overclaiming release notes. No conditional
pass if this script itself fails.

## Evidence pack checklist

- [ ] This script with per-step pass/fail, tester, EAT timestamps.
- [ ] Build identity (step 0) + flag states + enrolment scope counts.
- [ ] Before/after values for test mark/attendance; pending/failed/
      conflict counts at each stage; expected vs actual.
- [ ] Website verification + redacted audit summary; second-device
      convergence note.
- [ ] Screenshots of test records only — no credentials, tokens,
      genuine learner/guardian/support data; check notification
      shade, keyboard and recents preview before sharing.
- [ ] Automated reports (unit + API 23 instrumentation) with skipped/
      flaky tests listed, including
      `OfflineAcceptanceInstrumentedTest` and
      `ShellWiringInstrumentedTest` results from CI.
- [ ] Performance notes on the Redmi 14C (cold start, tab switch,
      marks sheet load/save, search) vs design targets.
- [ ] Defects with severity, fix and retest result; cleanup
      reconciliation (step 9).
- [ ] Explicit statement of what is still not offline (tabs/modules),
      so release notes do not overclaim.

## Known blockers to clear before running this for a gate

- Enrolment flags OFF and encryption undecided (see decision doc).
- Shell not launched from splash/login; provisioning must supply
  account/role/route extras and per-tab native flags for the pilot.
- Learners/reports native modules land separately; until then those
  sections are interim/portal and must be recorded as such.
- Verify the observed `SyncEngine` partial-page integrity handling
  (see `shell-wiring.md`) before trusting bootstrap/pull evidence.
- Server push permission re-checks must be live for the roles under
  test; a fake-transport CI pass does not prove them.
