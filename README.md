# MUKUYU JUNIOR SCHOOL — Android

A native Android application written in Java and XML. It opens the existing Mukuyu JS portal at <https://mukuyujs.vercel.app/> inside a secure Android WebView; it does not replace the website or embed database credentials.

## App details

- Application name: **MUKUYU JUNIOR SCHOOL**
- Package ID: `com.mukuyujuniorschool.portal`
- Minimum Android version: Android 6.0 (API 23)
- Language/UI: Java and Android XML
- Website data and sign-in remain hosted by the existing HTTPS portal.

## Features

- Branded animated splash screen using the school's existing app artwork.
- Persistent mobile/desktop website-view switch. Desktop view requests a desktop browser layout and keeps pinch zoom available.
- Immersive full-screen control and Android back navigation.
- Connectivity error/retry screen; automatically retries when connectivity returns.
- HTTPS-only portal navigation, mixed-content blocking, SSL-error cancellation, and Android Safe Browsing defaults.
- Portal file uploads through Android's document picker.
- HTTPS downloads use Android Download Manager. Client-generated Blob downloads (including many report PDFs) use Android's Save As sheet.
- Built-in page-by-page PDF viewing. Other downloaded document formats open in a compatible installed Android app.
- An **Updates** button opens the official Android Releases page. Because this repository is private, the app cannot anonymously compare release versions; sign in to GitHub in your browser with repository access. Android always asks the user to confirm APK installation.

## Install from GitHub Releases

1. On the Redmi 14C, open the repository's [latest Releases page](https://github.com/ian-tech1/mukuyu-school-android-app/releases/latest).
2. Download **Mukuyu-Junior-School.apk**.
3. Open the downloaded APK. If Android asks, allow your browser or file manager to install apps from this source, then choose **Install**.
4. Open **MUKUYU JUNIOR SCHOOL**. The portal features require an internet connection.

Each successful push to `main` is built as a release-signed APK and published to GitHub Releases. Pull requests and manual debug builds remain available as temporary Actions artifacts.

## Build in Android Studio

1. Open this repository in Android Studio (Hedgehog or newer).
2. Allow the Android SDK Manager to install Android SDK Platform 35 and Build Tools 35.0.0.
3. Sync Gradle and run the `app` configuration on the Redmi 14C or another Android 6+ device.
4. To build an installable debug APK from a terminal, run `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`).
5. The local debug APK is `app/build/outputs/apk/debug/app-debug.apk`.

## Important behavior

This app is a native WebView client, not a copy of the website. It requires an internet connection for the portal's server-side features, sign-in, Neon data, and email delivery; it does not include a local database or phone hotspot/local-network mode. The separate desktop app has persistent local storage and authenticated sync for academic setup, learners and marks, attendance, and term notes. Parent contacts, messaging, and learner-support records are excluded, and deletions are handled as conflicts rather than silently propagated.
