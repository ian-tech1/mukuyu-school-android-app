# Sync integrity / lifecycle findings — 2026-12-22

Base: PR #67 tranche on main 844eb62 / 2.0.310.1. No merge/release/production change.

| # | Classification | Severity | Fix | Regression test |
|---|---|---|---|---|
|1 Pull pageHash optional (`SyncEngine.verifyPullPage` null-return; client optString)|Confirmed source|High|Client rejects absent/blank; engine requires 64-hex and matching hash before apply/cursor|NativeSyncClientContractTest.pullRejectsMissingHashAndInvalidCursor; existing SyncEngineInstrumentedTest bad-hash|
|2 Cursor optLong defaults, fractional/negative/inconsistent accepted|Confirmed|High|Strict required integral nextSeq/highWaterSeq; since exclusive, next=last covered, high=head; changes in (since,next]; hasMore needs progress+headroom|Same unit test; CI instrumentation|
|3 Blank deviceId could enrol/READY|Confirmed|High|Coordinator rejects before commit; ReadinessVerifier trim-nonempty|Source + CI; coordinator instrumented follow-up|
|4 Trusted sign-in retry beats pending route|Confirmed|Medium|Auth-bounce (root/sign-in/login) restores requested route on same host; normal portal exact retry|PortalRoutePolicyTest.retryAfterAuthBounceRestoresPendingRoute|
|5 Empty schoolId persisted; blank scope mismatch ignored|Confirmed source, cross-school exposure unverified|Medium|Persist server schoolId when sent (body/actor); absent = documented single-school token binding, no invented ID; backend must confirm guarantee|Contract follow-up with backend|
|6 Cookie flush UI, Splash destroyed views, NativePortal uncancelled thread|Runtime-dependent risk|Medium|Cookie flush timed/logged >50ms (durability kept); Splash guard+shutdownNow; NativePortal Future cancel onDestroy|Device destroy/recreate + session survival acceptance|
|7 Stale parity docs, upgrade/API35-36 coverage|Confirmed gap|Medium|This doc + parity-matrix-2026-12-22 supersedes stale tables; upgrade/API35 emulator still CI follow-up (API23 retained)|CI|

Login/ANR/desktop/offline parity remain unverified on Redmi 14C. Website login ≠ app login.
