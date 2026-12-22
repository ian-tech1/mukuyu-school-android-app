# MUKUYU JUNIOR SCHOOL — Android

A native Android application written in Java and XML. It opens the existing Mukuyu JS portal at <https://mukuyujs.vercel.app/> inside a secure Android WebView; it does not replace the website or embed Neon/database credentials.

## App details

- Application name: **MUKUYU JUNIOR SCHOOL**
- Package ID: `com.mukuyujuniorschool.portal`
- Minimum Android version: Android 6.0 (API 23)
- Language/UI: Java and Android XML
- Online school data and sign-in remain hosted by the existing HTTPS portal and its backend.

## Features

- Branded animated splash screen using the school's app artwork.
- Permanent desktop website view with native pinch/double-tap zoom, immersive full-screen control, and Android back navigation. The mobile website switch is intentionally unavailable inside the native app.
- HTTPS-only portal navigation, mixed-content blocking, SSL-error cancellation, and Android Safe Browsing defaults.
- Portal file uploads through Android's document picker; HTTPS and client-generated Blob downloads; built-in page-by-page PDF viewing.
- A **Sync** action that uses the authenticated online account's automatic device enrollment, exchanges supported pending mark changes, and downloads the approved offline-sync snapshot over HTTPS. The revocable device token, snapshot, and queued mark changes are encrypted with an Android Keystore AES-GCM key and stored in the app-private Room/SQLite database. The app verifies encrypted cache rows by reading them back before reporting that offline data is ready.
- An **Offline** screen that shows cached record totals, download time, age-based refresh warning, and searchable summaries of academic setup (grades, streams, subjects, exams, academic years, terms, term dates, and grading bands), learners, marks, daily attendance, and learner term notes. Those cached groups are read-only except for supported numeric mark entry/editing. Pending mark changes remain local until accepted by the server; conflicts are retained for an explicit user choice. Before saving or applying server data, the Android app validates supported groups, row fields, value types/ranges, and payload limits; malformed data is rejected without replacing the last saved snapshot.
- A four-step illustrated **How syncing works** guide covering automatic enrollment, encrypted download, offline reading, and device security. Its original high-resolution artwork is bundled and shown inside the app.
- The offline screen can delete its local snapshot and enrollment token without deleting school records from the website.
- An **Updates** button opens the official Android Releases page. The app opens the public rolling release page; the public Android release page is `https://github.com/ian-tech1/mukuyu-school-android-app/releases`; choose the latest `android-v*` release and download `Mukuyu-Junior-School.apk`. Android always asks the user to confirm APK installation.

## Enroll and synchronize

1. **Sign in online:** connect the phone to the internet and sign in through the existing school portal. Automatic enrollment runs only after the authenticated workspace is known and the Android bridge is trusted; no manual code is required.
2. **Wait for the verified cache:** the app validates the account-bound workspace, encrypts it, writes it to Room, reads it back, and then displays **Offline copy ready**. Keep the app online until that message appears.
3. **Read supported records offline:** after the verified download, the native offline surface can show the cached academic setup, learners, marks, supported attendance rows, term notes, analytics, results, communications, School Services, and parent-feedback data where those authorized module responses were saved. Cached records may be stale and unsupported live actions remain unavailable.
4. **Edit supported marks offline:** on an enrolled device with the approved editable snapshot, supported numeric mark changes are encrypted and saved atomically with their durable queue entry. The app reads both the changed snapshot and queue back before showing save success. Conflicts remain visible until explicitly resolved; a mark is not official until the server acknowledges it.
5. **Synchronize Android:** while online, tap **Sync** or allow the scheduled network-constrained worker to submit queued mark changes and download the latest approved snapshot. A change leaves the queue only after the server explicitly reports it as applied. The Android app does not synchronize unsupported generic local-first operations.

## Important limitations

- Offline access is a potentially stale copy of supported record groups plus durable local queues for supported edits (marks, attendance registers, term notes/remarks and other entities in the sync registry); it is not the complete website or a full backup. First sign-in/enrolment, password recovery, mail sending, live QR/public report links, and any module without a verified local model + sync contract still require internet and are labelled as such in the app. See `docs/reliability-audit-2026-12-22.md` for the verified scope and gates.
- Automatic enrollment and server synchronization follow the existing backend contract. Android does not grant offline access to roles or modules for which the server has not issued an authorized enrollment token and sync contract.
- Failed sync attempts leave queued mark changes encrypted on the device. WorkManager retries network failures with backoff, but token revocation and server conflicts require the user to reconnect and resolve the reported state; queue persistence does not mean the server accepted the changes.
- A device credential is required before cached records open while offline. An authorized administrator can revoke an enrolled device to block future server access, but cannot remotely erase a snapshot already cached while offline.
- This feature reuses the already-existing server sync endpoints and schema; it does not add or modify production Neon tables. No Neon credential is embedded in either app.

## Install from GitHub Releases

1. On the Redmi 14C, open the public latest signed Android release and open the [latest signed Android release](https://github.com/ian-tech1/mukuyu-school-android-app/releases/latest). Choose the latest release titled **MUKUYU JUNIOR SCHOOL Android 2.0…** (tag format `android-v2.0.<run>.<attempt>`).
2. Download **Mukuyu-Junior-School.apk** from that release. The filename remains stable; the Android version code and `2.0…` version name distinguish it from earlier builds and allow an in-place upgrade under the existing package ID.
3. Open the downloaded APK. If Android asks, allow your browser or file manager to install apps from this source, then choose **Install**.
4. Open **MUKUYU JUNIOR SCHOOL**. Portal features require internet; the separate Offline screen becomes useful after the first successful sync.

Signed Android releases are published from this dedicated `ian-tech1/mukuyu-school-android-app` repository. Install the APK from the latest `android-v*` GitHub release to preserve the existing package name and signing certificate.

Apps originally installed from the `ian-tech1/mukuyujs` release stream use a different signing certificate and remain on that stream for in-place updates. Android will reject a cross-signed APK, so do not switch an existing installation between the two repositories' APKs; install updates from the same release repository used for that installation.

## Build in Android Studio

The Android project is at this repository root. Open the repository root in Android Studio (Hedgehog or newer).
1. Allow the Android SDK Manager to install Android SDK Platform 36 (compileSdk, required by the SQLCipher AAR metadata) and Build Tools 35.0.0. CI installs platform 36 explicitly.
2. Sync Gradle and run the `app` configuration on an Android 6+ device.
3. To build an installable debug APK from the repository root, run `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`).
4. The local debug APK is `app/build/outputs/apk/debug/app-debug.apk`.
