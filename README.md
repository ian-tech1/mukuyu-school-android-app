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
- A **Sync** action that uses the authenticated online account's automatic device enrollment, exchanges supported pending changes, and downloads the approved registry v4 offline-sync data over HTTPS. The revocable device token, snapshot, and queued changes are encrypted with an Android Keystore AES-GCM key and stored in the app-private Room/SQLite database. The app verifies encrypted cache rows by reading them back before reporting that offline data is ready.
- An **Offline** native shell backed by the structured replica of sync registry v4 (34 entities) for the enrolled account/school/role, opened only under a live offline session (online sign-in or PIN unlock). Registry presence means rows can be downloaded and read offline, not that every entity is writable: queued offline writes are marks, subject remarks, daily attendance, term notes, learners and guardian contacts, notification read-state/compose, homework tasks/progress, school events, textbook assignments, parent meeting requests, QR parent feedback replies, and document deletes; the rest (structure, timetable, school profile, pathway scores, term assessments, learner year placements, …) is read-only offline. Settings are qualified: synced school setup is read-only offline, portal settings sections are online-only, and only on-device display/palette preferences change offline. Documents are qualified: metadata syncs read-only, downloaded files open offline, uploads queue separately (category/file-type editing is online-only), and deletes queue in the outbox. Pending changes remain local until accepted by the server; conflicts are retained for an explicit user choice. Before saving or applying server data, the Android app validates supported groups, row fields, value types/ranges, and payload limits; malformed data is rejected without replacing the last saved snapshot.
- A four-step illustrated **How syncing works** guide covering automatic enrollment, encrypted download, offline reading, and device security. Its original high-resolution artwork is bundled and shown inside the app.
- The offline screen can delete its local snapshot and enrollment token without deleting school records from the website.
- An **Updates** button opens the official Android Releases page. The app opens the public rolling release page; the public Android release page is `https://github.com/ian-tech1/mukuyu-school-android-app/releases`; choose the latest `android-v*` release and download `Mukuyu-Junior-School.apk`. Android always asks the user to confirm APK installation.

## Enroll and synchronize

1. **Sign in online:** connect the phone to the internet and sign in through the existing school portal. Automatic enrollment runs only after the authenticated workspace is known and the Android bridge is trusted; no manual code is required.
2. **Wait for the verified cache:** the app validates the account-bound workspace, encrypts it, writes it to Room, reads it back, and then displays **Offline copy ready**. Keep the app online until that message appears.
3. **Read supported records offline:** after the verified download, the native offline surface can show the registry v4 replica (academic setup, learners, marks, attendance, term notes, analytics, results, communications, School Services, documents metadata/cache, and parent-feedback data) for the enrolled account/school/role. Cached records may be stale and unsupported live actions remain unavailable; settings/school setup is read-only offline (portal settings are online-only) and only downloaded document files open offline.
4. **Edit supported records offline:** on an enrolled device, supported edits (marks, subject remarks, attendance, term notes, learners/guardians, notifications, homework, events, textbooks, meeting requests, feedback replies, document deletes; document uploads queue separately) are saved locally with a durable encrypted outbox entry. Conflicts remain visible until explicitly resolved; a change is not official until the server acknowledges it.
5. **Synchronize Android:** while online, tap **Sync** or allow the scheduled network-constrained worker to submit queued changes and download the latest approved data. A change leaves the queue only after the server explicitly reports it as applied. The Android app does not synchronize unsupported generic local-first operations.

## Important limitations

- Offline access is a potentially stale registry v4 (34-entity) replica plus durable local queues for the supported edits listed above — not every registry entity is writable offline (structure, timetable, school profile, pathway scores, term assessments and learner year placements are read-only), settings/school setup is read-only offline with portal settings online-only, and documents are metadata read-only with downloaded-file access, queued uploads and queued deletes. It is not the complete website or a full backup. First sign-in/enrolment, password recovery, mail sending, live QR/public report links, fees (which does not exist online), and any module without a verified local model + sync contract still require internet and are labelled as such in the app. See `docs/reliability-audit-2026-12-22.md` for the verified scope and gates.
- Reliability-audit status (2026-12-22): PR #63 CI run `51048079846` succeeded, but PR #63 is **not merged**, no release has been published from it, follow-up local commits still need their own CI run once pushed, and physical-device acceptance on Ian's Redmi 14C has **not** passed yet.
- Automatic enrollment and server synchronization follow the existing backend contract. Android does not grant offline access to roles or modules for which the server has not issued an authorized enrollment token and sync contract.
- Failed sync attempts leave queued changes encrypted on the device. WorkManager retries network failures with backoff, but token revocation and server conflicts require the user to reconnect and resolve the reported state; queue persistence does not mean the server accepted the changes.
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
1. Allow the Android SDK Manager to install Android SDK Platform 36 (compileSdk, required by the SQLCipher AAR metadata) and Build Tools 35.0.0. CI installs platform 36, build-tools 35.0.0 and platform-tools in one setup-android step (no platform 35: targetSdk 35 is a manifest value, not a compile platform; the Android 6 emulator image is separate).
2. Sync Gradle and run the `app` configuration on an Android 6+ device.
3. To build an installable debug APK from the repository root, run `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`).
4. The local debug APK is `app/build/outputs/apk/debug/app-debug.apk`.
