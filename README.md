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
- Persistent mobile/desktop website-view switch, immersive full-screen control, and Android back navigation.
- HTTPS-only portal navigation, mixed-content blocking, SSL-error cancellation, and Android Safe Browsing defaults.
- Portal file uploads through Android's document picker; HTTPS and client-generated Blob downloads; built-in page-by-page PDF viewing.
- A **Sync** action that pairs through a short-lived, one-use Super Admin code and downloads the existing approved offline-sync snapshot over HTTPS. The pairing token and snapshot are encrypted with an Android Keystore AES-GCM key and stored in the app-private SQLite database.
- An **Offline** screen that can show cached record totals and limited learner, mark, and attendance previews after the first successful sync. The phone's offline snapshot is read-only; it does not queue or upload edits.
- A five-step illustrated **How syncing works** guide covering pairing, encrypted download, offline reading, Windows refresh, and device security. Its original high-resolution artwork is bundled and shown inside the app.
- The offline screen can delete its local snapshot and pairing token without deleting school records from the website.
- An **Updates** button opens the official Android Releases page. Because this repository is private, the app cannot anonymously compare release versions; sign in to GitHub in your browser with repository access. Android always asks the user to confirm APK installation.

## Pair and synchronize

1. While online, a Super Admin signs in to the school website and opens **Settings → Device synchronization** to create a one-use pairing code. It expires after 10 minutes and pairs only one device. Treat it as a credential; do not share it publicly. Each approved phone or laptop needs its own code.
2. On the Android app, tap **Sync**, enter the code, and let the first snapshot download. The endpoint accepts the existing paired-device authorization; the phone does not connect directly to Neon.
3. Tap **Offline** to view the most recently downloaded snapshot without internet. It contains only the shared sync scope: academic setup, learners, marks, daily attendance, and term notes. Parent contact details, messages, learner-support records, and other portal sections are excluded.
4. To refresh Android, tap **Sync** while online. Changes made through the normal online website are handled by its existing backend and Neon database.
5. To copy the current server records into the Windows local database, open the desktop app's sync settings and choose **Refresh from school (download only)** or **Sync now (two-way)** as appropriate. Both devices synchronize through the existing HTTPS backend and Neon; this is not a direct phone-to-laptop hotspot transfer.

## Important limitations

- Offline access is a read-only copy of the supported record groups, not the complete website. Portal sign-in, email, messaging, and other server-side features still require internet.
- Android cannot create offline marks, attendance, or notes and does not upload locally created changes. Offline write queues, role-aware mobile editing, and mobile conflict resolution are not implemented.
- The Windows app has its own persistent local database and separate conflict-aware sync. It must be refreshed/synchronized online to receive server changes; Android does not push directly into a laptop over Wi-Fi or hotspot.
- This feature reuses the already-existing server sync endpoints and schema; it does not add or modify production Neon tables. No Neon credential is embedded in either app.

## Install from GitHub Releases

1. On the Redmi 14C, open the repository's [latest Releases page](https://github.com/ian-tech1/mukuyu-school-android-app/releases/latest).
2. Download **Mukuyu-Junior-School.apk**.
3. Open the downloaded APK. If Android asks, allow your browser or file manager to install apps from this source, then choose **Install**.
4. Open **MUKUYU JUNIOR SCHOOL**. Portal features require internet; the separate Offline screen becomes useful after the first successful sync.

Each successful push to `main` is built as a release-signed APK and published to GitHub Releases. Pull requests and manual debug builds remain available as temporary Actions artifacts.

## Build in Android Studio

1. Open this repository in Android Studio (Hedgehog or newer).
2. Allow the Android SDK Manager to install Android SDK Platform 35 and Build Tools 35.0.0.
3. Sync Gradle and run the `app` configuration on an Android 6+ device.
4. To build an installable debug APK from a terminal, run `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`).
5. The local debug APK is `app/build/outputs/apk/debug/app-debug.apk`.
