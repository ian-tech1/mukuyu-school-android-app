# Native shell and design system (A6, tranche 3)

Flag-gated and inert by default (`native_shell_enabled` defaults off;
nothing launches the shell). Existing WebView/native-portal behaviour
is unchanged. No offline-ready claim.

## What exists

- Brand tokens from the web palette (`brand_tokens.xml` +
  `BrandTokens`), retiring Android cyan/gold drift in the shell;
  WCAG contrast helpers with tested text pairs.
- `NativeShellActivity`: bottom navigation + More, role-filtered tabs
  with existing terminology, persistent sync-status header, back
  stack, selected-tab restoration after process death, 48dp targets,
  TalkBack labels. Finishes immediately while the flag is off.
- `TabRouter`: per-tab `native | webview | native_readonly_offline |
  hidden` flags (server-supplied, cached); WebView-only tabs offline
  state internet-required honestly; corrupt cache falls back to
  WebView defaults, never to native.
- `DenseTableView`: desktop-density table, sticky header, horizontal
  scroll, compact/comfortable density, zoom clamped 0.8x–1.6x,
  per-row TalkBack descriptions, no clipped columns.
- `SyncStatusView`/`SyncStatusFormatter`: honest status headline with
  symbol + words (never colour alone), counts, last sync in EAT.
- `ShellLoginView`: full-bleed navy background, centred card, no
  cropping/distortion/overlap; credential callback only (A7 owns auth).
- Splash background fix: full-bleed brand navy, centred bounded brand
  mark, status/progress cannot overlap or push off screen in portrait
  or landscape. This is the one always-visible change; it only
  rearranges the existing splash content.

## Not delivered

Tab content surfaces (module-by-module cutover behind TabRouter),
WebView embedding inside the shell, server flag fetch wiring,
screenshots on Redmi 14C (needs device), Source font bundling, dark
mode. Shell is not launched from splash/login until provisioning (A7)
and pilot flags turn it on.

## Tests

Unit: routing honesty, role filtering, brand contrast, status text
incl. EAT formatting. API 23 instrumentation: flag-off finishes,
flag-on navigation/tab selection.
