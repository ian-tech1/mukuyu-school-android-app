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
- A **Sync** action that pairs through a short-lived, one-use Super Admin code, exchanges supported pending mark changes, and downloads the approved offline-sync snapshot over HTTPS. The pairing token, snapshot, and queued mark changes are encrypted with an Android Keystore AES-GCM key and stored in the app-private SQLite database.
- An **Offline** screen that shows cached record totals, download time, age-based refresh warning, and searchable summaries of academic setup (grades, streams, subjects, exams, academic years, terms, term dates, and grading bands), learners, marks, daily attendance, and learner term notes. Those cached groups are read-only except for supported numeric mark entry/editing. Pending mark changes remain local until accepted by the server; conflicts are retained for an explicit user choice. Before saving or applying server data, the Android app validates supported groups, row fields, value types/ranges, and payload limits; malformed data is rejected without replacing the last saved snapshot.
- A five-step illustrated **How syncing works** guide covering pairing, encrypted download, offline reading, Windows refresh, and device security. Its original high-resolution artwork is bundled and shown inside the app.
- The offline screen can delete its local snapshot and pairing token without deleting school records from the website.
- An **Updates** button opens the official Android Releases page. The app opens the public rolling release page; the stable APK URL is `https://github.com/ian-tech1/mukuyu-school-android-app/releases/latest/download/Mukuyu-Junior-School.apk`. Android always asks the user to confirm APK installation.

## Pair and synchronize

1. **Admin creates a code:** while online, the Super Admin signs in to the school portal and opens **Settings → Offline Pairing & Sync → Create device pairing code**. The code is displayed once, can be used once, expires after 10 minutes, and authorizes one device. Create a separate code for every approved phone or laptop; it is not a staff password.
2. **Pair this phone online by QR or code:** connect the phone to Wi-Fi, mobile data, or an internet-enabled hotspot. Scan the pairing QR with the phone's camera/QR reader and open MUKUYU JUNIOR SCHOOL; the app validates the short-lived link and asks you to confirm. If QR opening is unavailable, tap **Sync**, enter the displayed 24-character code, and choose **Pair and sync**. The phone connects to the school service over HTTPS. It does not receive Neon/database credentials and does not pair directly with Windows, another phone, Bluetooth, or a hotspot. If a later sync reports that the phone is unpaired or access was revoked, the app clears only its saved pairing token and keeps the encrypted offline snapshot; pair again with a fresh Super Admin code.
3. **Read or enter marks offline:** after the first successful download, tap **Offline** to view the encrypted snapshot saved on this phone. It includes supported academic setup, learners, marks, daily attendance, and term notes. When an authorized Super Admin-issued phone pairing is present, the screen also allows supported numeric mark changes; each remains pending locally until a later server sync accepts it. Check the **Last downloaded** time before relying on other records that may have changed.
4. **Sync Android:** while online, tap **Sync** to submit queued mark changes and download the latest snapshot. A change is removed from the queue only when the server explicitly reports it as applied. If a conflict is returned, review it in **Offline school data** and explicitly keep the phone value or adopt the website value; unresolved changes are not silently treated as accepted.
5. **Synchronize Windows separately:** pair the laptop with its own Super Admin code. In Windows, **Refresh from school (download only)** downloads server records to its local database; **Sync now (two-way)** is a separate manual transfer of supported laptop changes and server updates. Both devices connect separately to the school HTTPS service. A phone hotspot supplies internet only; it does not copy data between devices.

## Important limitations

- Offline access is a potentially stale copy of supported record groups plus a limited local mark queue; it is not the complete website or a full backup. Portal sign-in, email, messaging, and other server-side features still require internet.
- Offline editing is limited to supported numeric marks. Learner records, attendance, term notes, reports/report cards, merit lists, and other workflows remain read-only or unavailable offline. Local mark entry uses the Super Admin-issued device pairing and accepted changes are attributed to that paired Super Admin; it does not provide per-staff role/scope enforcement or a separate offline user re-authentication flow. Use only on a trusted, Super Admin-controlled phone and do not share the paired device.
- Failed sync attempts leave queued mark changes encrypted on the device, but automatic exponential backoff/background retry is not implemented. Tap **Sync** again after reconnecting; queue persistence does not mean the server accepted the changes.
- The Windows app has its own persistent local database and separate conflict-aware sync. It must be refreshed/synchronized online to receive server changes; Android does not push directly into a laptop over Wi-Fi or hotspot. A Super Admin can revoke a lost device to block future server access, but cannot remotely erase a snapshot already cached while offline.
- This feature reuses the already-existing server sync endpoints and schema; it does not add or modify production Neon tables. No Neon credential is embedded in either app.

## Install from GitHub Releases

1. On the Redmi 14C, open the public latest signed Android release and open the [latest signed Android release](https://github.com/ian-tech1/mukuyu-school-android-app/releases/latest). Choose the latest release titled **MUKUYU JUNIOR SCHOOL Android 2.0…** (tag format `android-v2.0.<run>.<attempt>`).
2. Download **Mukuyu-Junior-School.apk** from that release. The filename remains stable; the Android version code and `2.0…` version name distinguish it from earlier builds and allow an in-place upgrade under the existing package ID.
3. Open the downloaded APK. If Android asks, allow your browser or file manager to install apps from this source, then choose **Install**.
4. Open **MUKUYU JUNIOR SCHOOL**. Portal features require internet; the separate Offline screen becomes useful after the first successful sync.

Each successful push to `main`, website-triggered dispatch, or scheduled website-change detection is built as a release-signed APK and published to GitHub Releases after v1/v2 signature, integrity, Android 6 clean-install, and same-certificate upgrade checks. v3 signing is intentionally disabled because some devices reject otherwise intact APKs with a v3 content-digest error. Website changes are detected every 15 minutes without requiring a cross-repository secret; an optional `ANDROID_REPO_DISPATCH_TOKEN` in the website repository makes the trigger immediate. GitHub Actions assigns a new version code and a `2.0.<run>.<attempt>` version name to each build; pull requests and manual feature-branch builds remain temporary debug artifacts, not the signed release.

## Build in Android Studio

1. Open this repository in Android Studio (Hedgehog or newer).
2. Allow the Android SDK Manager to install Android SDK Platform 35 and Build Tools 35.0.0.
3. Sync Gradle and run the `app` configuration on an Android 6+ device.
4. To build an installable debug APK from a terminal, run `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`).
5. The local debug APK is `app/build/outputs/apk/debug/app-debug.apk`.
