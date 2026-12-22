# Login / desktop / offline tranche 2026-12-22
Base: main 844eb62 / 2.0.310.1. No merge/release in this tranche.
## Done
- Native login parity with website tour: burgundy panel, MUKUYU JUNIOR SECONDARY SCHOOL, Education For Excellence, secure-access copy, Show/Hide password, forgot/parents guidance, email/password validation, IME Done, autofill hints, double-submit guard.
- Online login card below-fold fix: centre password form once after load.
- Desktop proven by actual innerWidth >=1024; if mobile width despite SW/head/Client-Hints fixes, one cache-clear reload (guarded, no loop, not while loading).
- Offline: existing Room/SQLCipher + outbox remains source; notifications/newsletters whole-audience, marks/attendance/etc queue and auto-sync. Email sending itself requires connection; compose/save queues where registry supports it.
## Still not exact / needs Ian or mukuyujs exception
- Exact offline = bundled portal build in APK (planned spike), native shell is approximation.
- Settings/staff/timetable editing, class/one-person/email-copy compose, logins/report-code/QR, mail log: server push whitelist/API changes in mukuyujs (production deploy) required before queueing safely; do not fake.
- mukuyujs field-merge auto-merge policy: disable for explicit conflict resolution (production).
- Device proof pending: Redmi screenshot login + Overview desktop, innerWidth, airplane PIN/marks/report/sync-once. CI/unit != device proof.
