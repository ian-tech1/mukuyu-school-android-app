# Native shell wiring (flag-gated)

Status: staged, not merged, not run. The shell flag
(`native_shell_enabled`) defaults **off**, nothing launches
`NativeShellActivity` in production yet, per-tab routing defaults to
WebView, and enrolment remains OFF. Default behaviour is unchanged.
This tranche makes the shell *usable* when a pilot deliberately turns
the flags on; it is not an offline-ready claim.

## What is wired

`NativeShellActivity` now renders real surfaces instead of placeholder
text, driven by `TabRouter` per-tab modes
(`native | webview | native_readonly_offline | hidden`, server/cached
JSON in `native_shell_tab_routes_json`; corrupt cache still falls back
to WebView defaults, never to native):

| Route | Native surface (when routed native) | Otherwise |
|---|---|---|
| `home` (Overview) | Dashboard-lite: readiness banner only if `ReadinessVerifier` passes, learner/class counts from structured DAOs, sync headline + last sync (EAT), shortcuts | WebView online / internet-required offline |
| `marks` (Enter marks) | Class/stream/subject/exam/year/term pickers (`ShellSelectionView` over `StructureDao`), `MarksEntryView` sheet, save via `MarksRepository` (atomic Room + outbox), merit list in `DenseTableView` | as above; `native_readonly_offline` shows the sheet but blocks saving with an honest message |
| `services` (School Services) + internal `attendance` | Class/stream/date pickers, `AttendanceRegisterView`, save via `AttendanceRepository`; other services stated as portal-only | as above; family roles get a staff-only message |
| `learners` | External module if present (below); interim read-only class roster (`LearnerDao.classRosterPage`) in a dense table, clearly labelled, portal button for register/edit/move | as above |
| `reports` | External module if present; interim learner/year/term/exam selection (class roster + name/admission search) with an explicit "PDF generation is not in this build yet" message — never a fake ready report | as above |
| `settings` | Account/role/online state, compact/comfortable density toggle, table zoom −/+, sync centre + offline setup shortcuts, portal button | as above |
| internal `sync-centre` / `conflicts` | `SyncCentreView`: pending/failed/conflict/blocked counts, retry-failed, keep-mine / use-school-system via `ConflictResolver`; header shows pending count, last sync, offline note | Requires enrolled account; otherwise honest not-set-up surface |
| internal `first-sync` | `FirstSyncView` fed by `ReadinessVerifier` (READY banner only on a verified report), "Test offline readiness" re-check with no network | The shell never collects a password/PIN; resume hands back to portal sign-in / provisioning tranche |
| all other tabs | — | WebView-online fallback view with "Open in school portal", or internet-required message offline |

The persistent sync header (`SyncStatusView`) is tappable (48dp,
TalkBack sentence) and opens the sync centre. It is fed from durable
local state (`SyncStatus.read` via the gateway): pending + failed
count, conflicts, blocked, last server-confirmed sync in EAT. It
never shows "Synced" while work is outstanding, and shows
"Offline mode not set up" when there is no enrolment. "More" also
lists Sync and conflicts / Offline setup.

Selection (`ShellSelection`) is shared across marks/attendance/
learners/reports, persisted in shell prefs and in saved instance
state (process-death restoration), and changing grade/stream clears
dependent stream/learner picks so a stale cross-class selection
cannot be saved. Missing picks are named ("Choose class and stream…")
instead of querying with nulls. Blank marks stay missing, never zero;
unmarked attendance stays unmarked (repository rules, unchanged).

Density/zoom/accessibility (Redmi 14C): compact vs comfortable
(48dp rows/targets) and table zoom 0.8×–1.6× persist in shell prefs
(`ShellFlags`); `DenseTableView` rows are single TalkBack stops
speaking "Row n of m. Header: value, …", zoom changes are announced,
and the shell provides labelled zoom buttons (the accessible path;
pinch is not faked). Pickers are one-per-row labelled spinners — no
clipped columns in portrait; wide tables scroll horizontally with a
sticky header.

Splash/login background: already fixed in the shell tranche
(full-bleed brand navy layout, bounded centred mark, `ShellLoginView`
centred card). This tranche additionally aligns `SplashTheme`
window/status/navigation colours to `@color/brand_navy` so no darker
band flashes behind the splash on first login, reopening or rotation.
`AppTheme` and existing screens are untouched.

## Data seam

`ShellDataGateway` (async, callbacks on main thread) with production
implementation `StructuredShellDataGateway`: single background
executor, structured DAOs + marks/attendance/conflict repositories,
`SyncStatus`, `ReadinessVerifier`. The shell only constructs it when
the flag is on **and** an account id extra
(`NativeShellActivity.EXTRA_ACCOUNT_ID`, plus `EXTRA_SCHOOL_ID`,
`EXTRA_ROLE`, `EXTRA_ONLINE`, `EXTRA_ROUTE`) was supplied by the
provisioning/login wiring. Without an account, native tabs show the
honest not-set-up surface. Instrumentation injects a fake gateway via
`NativeShellActivity.setGatewayForTest` (production never sets it).

Encryption warning: the gateway opens the structured database through
`NativeDatabaseFactory` with no encrypted factory — the current
plaintext-at-rest state. Do not enable the shell flag for real
accounts until `docs/structured-db-encryption-decision.md` is
resolved and the encrypted factory is injected there.

## External module contract (learners / reports tranches)

To avoid a compile-time dependency on parallel work, the shell loads
tab modules reflectively. Expected entry points, exactly:

- `com.mukuyujuniorschool.portal.learners.LearnersModule`
- `com.mukuyujuniorschool.portal.reports.ReportsModule`

Each must be a public class with a public no-argument constructor
implementing `com.mukuyujuniorschool.portal.shell.ShellTabModule`:

```java
public interface ShellTabModule {
    View createView(ShellModuleContext context);
}
```

`ShellModuleContext` carries: `context`, `accountId` (null if not
enrolled), `schoolId`, `role`, `online`, `readOnly`
(native-readonly-offline), shared `selection`, `gateway`
(`ShellDataGateway`, including `loadDatabase` for own DAOs and
`runBackground`), `navigator` (`selectRoute`, `showMessage`,
`openPortal`), `compactDensity`, `tableZoom`. Implementer rules:
database work off the main thread; honour `readOnly` by disabling
writes with an honest message; 48dp targets + TalkBack labels; never
claim readiness/PDF completion that has not happened. If the class is
absent the shell shows its interim surface; if it exists but throws,
the shell says the section could not be opened and offers the portal
— it never silently substitutes a fake screen. If the parallel
tranches land different class names/signatures, the integrator
changes only `ShellRoutes` constants / `ShellExternalModules`.

## Portal fallback hook (integrator TODO)

"Open in school portal" starts `MainActivity` with extra
`shell_route_key` (`NativeShellActivity.EXTRA_PORTAL_ROUTE`). Until
`MainActivity` honours that extra to deep-link the WebView tab, it
opens the portal as today; the shell copy does not claim otherwise.
Wiring the deep link is a small `MainActivity` change for the
integrator (this tranche deliberately does not touch the 1,986-line
activity).

## Tests written (not run — CI must run them)

- Unit: `ShellSelectionTest` (per-surface completeness, dependent-pick
  clearing, titles, route/module-name stability),
  `ShellSyncStatusMapperTest` (null status never synced, zoom clamp).
- Instrumentation (API 23): `ShellWiringInstrumentedTest` with a fake
  gateway — flag-off finishes, native routes
  marks/attendance/services/learners/reports/sync-centre/conflicts/
  first-sync/settings select, selection defaults populate, parent
  cannot open staff tabs, WebView tab offline resolves
  internet-required.

## Known gaps / risks

- No production launcher: splash/login still go to `MainActivity`;
  provisioning must supply account/role/route extras and flip flags
  per pilot ring.
- Online state is sampled at shell start (or supplied by extra); a
  connectivity change mid-session updates on next entry/resume of
  sync status only. A network callback is a follow-up.
- Marks/attendance sheets reload on every picker change; the gateway
  executor serialises work and stale callbacks are token-guarded, but
  very large classes should be profiled on the Redmi 14C.
- Observed while reading (not changed here): `SyncEngine` bootstrap/
  pull page transactions catch integrity failures inside the page loop
  and record the error on the outcome, which appears to let a partial
  page commit and the cursor advance. Verify/fix in the sync tranche
  before acceptance; the acceptance test's valid pages will not catch
  it.
