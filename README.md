# MUKUYU JUNIOR SCHOOL — Android

Native Java Android app linked to the real school website at <https://mukuyujs.vercel.app/>. The portal is **purely online**: the WebView loads the live website with no-cache loading and the website service worker disabled in the app, so website feature updates appear without stale portal pages. An internet connection is required for portal data and sign-in; downloaded documents remain in **Downloads/Mukuyu**.

## Features

- Live linked school website in a secure HTTPS WebView, with Refresh portal, full screen, back/home navigation and in-app updates.
- **Downloads:** HTTPS, Blob and data downloads keep the **same document name as the linked document on the real website** (including punctuation and extension), with no timestamp added. Retry also keeps that name. Only characters Android cannot store in a file name are replaced.
- **Ian Tech AI chat:** the app menu links to Ian Tech AI (Muse) with options to request a document, or report an error for detection and auto-fix of the linked website/app. No AI API key is embedded in the app.
- File uploads through Android's document picker, built-in PDF viewing, and a Downloads screen with open, share, rename, delete and retry.

## Linked website updates and releases

`website-update-trigger.yml` checks the website repository (`ian-tech1/mukuyujs`) every 15 minutes using `git ls-remote`, avoiding unauthenticated GitHub REST API rate limits. If the latest Android release does not already include that website commit and no Android build is active, it starts **one** Android build for that commit. `android-build.yml` resolves the website commit the same way, runs unit tests, builds and verifies the signed APK, and publishes one GitHub release naming the website commit.

## App details

- Application name: **MUKUYU JUNIOR SCHOOL**
- Package ID: `com.mukuyujuniorschool.portal`
- Minimum Android version: Android 6.0 (API 23)
- Latest APK: <https://github.com/ian-tech1/mukuyu-school-android-app/releases>
