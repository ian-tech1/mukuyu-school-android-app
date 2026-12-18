# Android self-update channel

The updater queries only this repository (`ian-tech1/mukuyu-school-android-app`,
baked in as `BuildConfig.UPDATE_REPOSITORY`). It combines
`GET /repos/ian-tech1/mukuyu-school-android-app/releases/latest` with the
paginated releases list and offers the highest published `android-v*` release
that carries a valid APK and `SHA256SUMS.txt` asset.

An update is offered when the release tag is a newer version name than the
installed app, or when the version code implied by the tag
(`10000 + run * 100 + attempt` for `2.0.<run>.<attempt>`) is higher than the
installed version code. The website commit recorded in the release notes plays
no part in the decision, so Android-only releases built against an unchanged
website commit are still offered.

Checks are conditional (ETag; a 304 response does not count against GitHub's
unauthenticated rate limit), automatic checks reuse a successful check for
15 minutes and share one in-flight request, and a manual check from the
Updates screen always goes to the network. If a check fails, cached release
information is labelled as possibly stale with the error shown; it is never
presented as "up to date". Downloaded APKs are still verified by SHA-256,
package name, higher version code, and matching signing certificate before
the Android installer is opened.

Manual fallback: download `Mukuyu-Junior-School.apk` from the latest
`android-v*` release of `ian-tech1/mukuyu-school-android-app` on GitHub and
open it on the device to install over the existing app (same signing
certificate; app data is kept).

CI re-run note: previous run failed in an early setup step (1m54s, before unit tests could complete); no code change in this commit beyond this note.
