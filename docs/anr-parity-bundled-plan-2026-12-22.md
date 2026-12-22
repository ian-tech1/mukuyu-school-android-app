# ANR / offline parity / desktop — plan first (2026-12-22)

## Plan
1. ANR: WebView lifecycle pause/resume, intercept timeout cut, startup stagger (existing), device proof Redmi.
2. Desktop online: 1280 canvas, pre-parse viewport rewrite, rotation refit (existing PR64), screenshot proof pending.
3. Offline exact: bundled portal is only exact route. Feasible shell+read-only, large editable.
   - Portal is TanStack Start+Vite+Nitro, 1 SPA page 17 views, no index.html currently, SPA mode exists unproven.
   - Bundle ~+1-1.5MB trimmed (exclude PGlite 15MB, videos).
   - 177 serverFns, no CORS, POST bodies unreadable in shouldInterceptRequest -> JS fetch shim + bridge proxy online, adapter offline.
   - Steps: SPA spike (mukuyujs exception, no deploy) -> AssetLoader shell flagged -> online proxy -> offline read-only snapshot -> editable marks/learners/attendance adapter -> CI pipeline pinned web commit.
4. Sync: idempotent outbox existing; field-merge auto-merge is mukuyujs push.ts tryFieldMerge — server exception + Ian approval needed, not changed here.
5. Hardening this tranche: PDF atomic preserve, marks sheet pagination >500, auto-merge requires APPROVED reviewDecision (fail-safe if field absent).

## Parity matrix (offline native vs online)
| Area | State |
|---|---|
| Overview/Learners/Marks/Analysis/Reports/Mark lists | native, closest |
| Textbooks/Timetable/Services/Documents/Feedback/Notifications/Newsletters/Progress/Staff | native partial depth |
| Settings/Staff/Timetable editing, Marks approve, Learners logins/report-code | online-only |
| Mail log | online-only (PII never sync) |
| Report QR | absent pending publicCode decision |
| Fees | does not exist online |
| Exact visual identity | NOT proven; bundled portal required |

## Tests
Unit compile/CI gate; Redmi Gate0/A-E + desktop screenshots pending. No merge/release without Ian.
