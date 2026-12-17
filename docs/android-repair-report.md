# Android repair report

## Changes completed

The Android module now removes the obsolete manual authorization entry points and their manifest, parser, test, and illustration artifacts. Android UI and documentation now describe authenticated automatic enrollment.

Automatic enrollment remains gated by the existing authenticated WebView bridge. The bridge requires a trusted portal page, a per-page nonce, a validated actor identifier, and a server-issued token before it writes enrollment state. A fresh installation therefore cannot open private offline data or synchronize before a normal online sign-in and authorized handoff.

`NativeSessionStore` no longer writes workspace JSON or actor bindings to ordinary `SharedPreferences`. It now only validates transient handoffs. The authorized workspace, token, snapshot, and queued changes remain in the existing account-bound encrypted Room store.

The Keystore read path was repaired. Encryption may create the stable `mukuyu.offline.cache.v1` AES-256-GCM key on first use. Decryption now requires that key to already exist. If the alias is missing or invalid, reads fail with a safe error and preserve the Room database and pending queue. The code no longer creates a replacement key while trying to read old ciphertext. Existing authenticated encryption uses a fresh GCM IV for every encryption operation and verifies the GCM authentication tag during decryption.

Android backup handling is explicit. `allowBackup` remains disabled, and Android 12+ data-extraction rules exclude the database, files, shared preferences, and root data from cloud backup and device transfer. The device-bound Keystore key and its ciphertext therefore cannot be copied to another phone as if they were portable authorization. The existing password-encrypted portable snapshot flow remains the supported deliberate transfer mechanism; it excludes the enrollment token, pending queue, and Keystore key.

Room migrations and existing queued operations were not rewritten or deleted. The established actor checks, transactional queue writes, conflict preservation, WorkManager network constraints, retry policy, periodic refresh, and connectivity-triggered scheduling remain in place. The native offline activity now schedules one-time and periodic WorkManager refreshes when it becomes the first activity after a cold start. One-time sync uses a KEEP policy so connectivity callbacks and local edits do not create overlapping request chains. The native portal also renders the already-validated timetable, staff, mail, and settings collections from the encrypted authenticated workspace instead of discarding those tabs as unsupported; these views remain read-only unless an existing synchronized edit contract is available. I left the current main-thread compatibility flag in place because the Android module still has synchronous UI callers; removing it without converting all callers would introduce a runtime crash. A future asynchronous facade should replace it as a separate change.

## Files changed

- `android-app/app/src/main/AndroidManifest.xml`
- `android-app/app/src/main/res/xml/backup_rules.xml`
- `android-app/app/src/main/res/xml/data_extraction_rules.xml`
- `android-app/app/src/main/java/com/mukuyujuniorschool/portal/MainActivity.java`
- `android-app/app/src/main/java/com/mukuyujuniorschool/portal/NativeSessionStore.java`
- `android-app/app/src/main/java/com/mukuyujuniorschool/portal/OfflineCacheStore.java`
- `android-app/app/src/main/java/com/mukuyujuniorschool/portal/OfflineDataActivity.java`
- `android-app/app/src/main/java/com/mukuyujuniorschool/portal/OfflineHelpActivity.java`
- `android-app/app/src/main/java/com/mukuyujuniorschool/portal/PortableSnapshotBackup.java`
- `android-app/app/src/androidTest/java/com/mukuyujuniorschool/portal/AuthorizedWorkspaceCacheTest.java`
- `android-app/app/src/main/res/layout/activity_offline_data.xml`
- `android-app/app/src/main/res/layout/activity_offline_help.xml`
- `android-app/README.md`
- Removed the obsolete authorization-link parser, test, and illustration artifacts.

No website, Windows, Linux, desktop, or root build-system files were modified.

## Validation results

Static validation passed:

- Android XML parsing passed for the manifest and both backup-rule files.
- Every Java drawable reference resolves to an Android resource.
- `git diff --check` passed.
- No legacy authorization-flow references remain in Android source, resources, or user-facing documentation.
- The final changed-path check reported only `android-app` files.

The following commands were attempted but could not reach compilation because this sandbox has no Android SDK, `ANDROID_HOME`, `ANDROID_SDK_ROOT`, or `adb`:

```text
cd android-app && ./gradlew assembleDebug
cd android-app && ./gradlew test
```

Both stopped with Gradle's `SDK location not found` error. No APK or AAB was produced. No connected Android device was available, so Redmi 14C or Android 16 compatibility was not physically tested. No signed APK download link can be provided from this environment, and no signing-certificate compatibility claim is made.

## Remaining limitations

The Android native offline surface still supports the existing approved cached groups and supported offline mark editing. It is not full parity with every online school module. Modules that do not have an Android cache and transport contract remain online-only or read-only. Expanding every school module into local-first editing requires corresponding authenticated backend APIs and Android persistence contracts; that work cannot be validated by changing Android UI text alone.

The server enrollment and `/api/offline-sync` contracts were not changed in this Android-only pass. Existing server authorization remains the source of truth for which school administrators and data groups may synchronize.

A missing or invalid Keystore key is now detected without overwriting the database. Recovery requires the user to re-authenticate and obtain fresh authorized enrollment. The old ciphertext is retained for diagnostics or a supported recovery path; it is not silently erased.

## Local-first outbox implementation update

The generic outbox integration is now implemented for the entities already accepted by the current `/api/offline-sync` endpoint: `marks`, `dailyAttendance`, and `learnerTermNotes`. Android validates each encrypted row and translates it into the existing server `changes` schema. Unsupported entities are retained in Room with a blocked status and are never sent as unapproved JSON.

Room version 8 adds a `claimed_at` lease. The worker claims generic rows before sending, returns claims to `pending` after transport or authorization failure, and acknowledges or marks conflicts only after the server response contains a matching entity/key result. Generic status changes are committed with the encrypted snapshot and legacy mark queue result. Explicit retry and discard store APIs are available for a future conflict-review surface. The native portal status now distinguishes generic pending, conflict, and awaiting-transport rows.

Room migration 6→7 now backfills token and snapshot actor hashes from the single existing authorized workspace row when available. This preserves usable encrypted authorization across the actor-binding update without inferring identity from ciphertext or an unverified token.

The current backend does not accept a separate `localFirstOperations` top-level field or an `operationId` field. The Android implementation therefore uses the compatible existing change contract and does not claim server-side operation-ID idempotency beyond the endpoint's entity/key/base-hash behavior. Duplicate generic entity/key rows are serialized so one request cannot contain duplicate records. Full generic operation-ID acknowledgement requires a future server contract change, which was intentionally excluded from this Android-only update.

## Encryption-write investigation update

The reported authorization-write failure had a concrete Android-side race. Workspace caching and token enrollment can arrive through separate JavaScript bridge callbacks. Each callback can create an `OfflineCacheStore`, and the previous Keystore existence check and AES key generation were not serialized. Concurrent first writes could therefore collide while creating the same Android Keystore alias and surface only as a generic encrypted-authorization error.

The repair serializes initialization of the stable Keystore alias, reopens the existing alias if another callback created it during the generation window, and never replaces an existing key or ciphertext. AES-GCM continues to use a fresh randomized IV and a 256-bit Android Keystore key. New records now carry an authenticated crypto-format version header. Existing records using the previous IV-length header remain readable, so an application update does not require database deletion or re-enrollment solely because of the format change.

Workspace-write failures now preserve a safe categorized diagnostic. Keystore generation failures, key-open failures, invalid encrypted records, and rejected workspace validation are reported separately without logging credentials, keys, tokens, or school data. Room writes remain transactional, and failed encryption does not replace the previous authorized workspace or queued edits.

Added Android instrumentation coverage exercises concurrent workspace and token writes from separate store instances and verifies that the encrypted authorization remains readable afterward. GitHub Actions is the required SDK-backed test environment because this sandbox does not contain an Android SDK; local Gradle configuration stops before compilation with `SDK location not found`.

## Second-pass reliability repair

A further audit found two remaining Android-only edge cases. Explicit local-data deletion could delete the Keystore alias concurrently with an in-flight encryption operation because cleanup did not use the same key lock as encryption and decryption. Cleanup now shares the Keystore lock, so a deletion cannot interleave with key use.

The concurrent-key recovery probe could also throw a second Keystore-open exception and mask the original key-generation/provider failure. The probe is now best-effort and preserves the original categorized generation diagnostic. A unit regression test also verifies that a stale Workspace callback after explicit local-data deletion instructs the user to reload the portal and authenticate again rather than presenting an unexplained generic encrypted-write error.

Local static checks and Android XML parsing pass. Local Gradle remains unavailable in this sandbox because no Android SDK is installed (`SDK location not found`); GitHub Actions remains authoritative for Android compilation and instrumentation.

## Third-pass authorization reliability repair

The authorization bridge can execute during Android process startup or device resume, when a Keystore provider load may briefly fail even though the stable alias and database are intact. Keystore reads now use a bounded readiness retry with increasing short delays. The retry does not create a replacement key and still fails closed for a missing or invalid alias.

Diagnostics now distinguish a permanently invalidated key or a locked phone from generic storage failure. These paths preserve the local database and explain that secure reauthentication is required; they do not erase ciphertext or pending edits.

## Local Room and Neon synchronization guarantee

The Android app does not connect directly to Neon and does not contain database credentials. It stores the encrypted local Room database and durable outbox on the phone, then sends authenticated HTTPS requests to `/api/offline-sync`. The server route authenticates the enrolled device and performs the transaction against the configured Neon database. This keeps Neon credentials server-side while providing automatic synchronization.

The one-time connectivity/local-edit worker and the periodic refresh worker use separate WorkManager schedule names so both schedules remain registered. They now share a process-wide execution lock before opening the local outbox and sending a request. Without this lock, the two schedules could select the same due outbox row concurrently and submit duplicate changes to the server-backed Neon transaction. Leased rows remain recoverable after process death, and failed requests preserve encrypted local rows for retry.
