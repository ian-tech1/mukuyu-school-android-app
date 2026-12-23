# New offline system — 2026-12-23 tranche

Ian: delete the current offline arrangement, replace with a new one with
the same features/arrangement as the online system; marks entered and
saved offline; improve with new features; reports/analysis/everything
offline PDF viewing. Room/SQLCipher data and the durable outbox are
preserved — nothing is destructively deleted before tests pass.

## This tranche
- Website arrangement: no bottom bar offline (website has none; Back is
  system back, Sync/Updates/Downloads in the drawer), one-row header at
  phone width (Colour + Display both present), 360dp drawer, drawer
  active row + header module now show the tab you came from (was always
  blank), Offline-setup row removed (automatic detection/init).
- Marks offline: only changed cells save — untouched fraction marks
  (42.857… shown 42.9) are no longer rewritten/un-approved/queued;
  import and fill-blanks mark cells changed; inactive learners no
  longer block every sheet save; online native save triggers automatic
  sync immediately with honest status text.
- Reports/analysis PDF/files: CSV/XLSX downloads no longer saved as
  `.pdf`; share intents carry ClipData URI grant; unique-file naming
  keeps the real extension.

## Still not exact / next
Exact visual parity on a phone still needs the bundled portal UI;
native remains an approximation (single column vs desktop canvas).
Next: per-tab drawer icons, inline pill button rows, post-generation
Open/Share/Print for Analysis/Mark-list/Progress, print page ranges,
marks draft persistence, PdfViewer off-main rendering. Device proof
(Redmi airplane marks → restart → sync once, PDF open/share) pending.
