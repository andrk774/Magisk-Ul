# Magisk Ul test record

The [tested APK](../download/Magisk-Ul.apk?raw=true) was installed on a clean Android 9 x86 SDK emulator. Its installed file matched the original APK byte for byte by SHA-256. The package is signed with an Android Debug certificate using APK Signature Scheme v2.

| Identifier | SHA-256 |
| --- | --- |
| APK | `8cf6eca4420d792b647bafd655dfd79e4c7c0a9a02adb74bb3bb54283bbc1dfb` |
| Signing certificate | `1665c97ce74984b7f6dfd97c837eba2c8db7aef385699e79b9e4f18a976f132b` |

Use `apksigner verify --verbose --print-certs download/Magisk-Ul.apk` with Android SDK Build Tools to check the signature and display the certificate digest.

## Build checks

- Kotlin compiler diagnostics went from 10 warnings to zero. One legacy credential API call on Android 7–10 has a narrowly scoped deprecation suppression. The newer API is available on Android 11 and later.
- Debug and release Lint checks for the app and core modules reported zero errors and zero warnings. Gradle still reports deprecated build features.
- APK integrity, the list of 28 native files and the 16 KiB layout of 14 64-bit libraries were checked. These checks do not exercise all native functions.

## Automated tests

All 75 tests passed with no skips. Some tests model Android APIs through Robolectric.

| Test suite | Passed |
| --- | ---: |
| `LiveNewsTest` | 1 |
| `DisplayCompatibilityTest` | 33 |
| `AndroidCompatibilityTest` | 16 |
| `CheckTest` | 12 |
| `LedgerTest` | 3 |
| `ModuleStateTest` | 8 |
| `PolicyItemTest` | 2 |

## Network and startup

The JVM integration test requested public release metadata for Stable and Beta over HTTPS. Both requests returned HTTP 200 over TLS 1.3. The emulator used the cloud environment's proxy and public trust anchor. Certificate validation remained enabled. The APK contains no test proxy configuration.

On first launch, the app displayed upstream news separately from the fork's update status. After a restart offline, the previous response time was retained. It advanced when connectivity returned in the same process. No update was installed. Cache hits are possible.

After one initial launch, the emulator completed 10 cold starts with validated internet before and after each run. The app recorded no crashes, ANRs or timeouts during this series.

| Metric | Median | Slowest |
| --- | ---: | ---: |
| First main screen draw | 15.287 s | 18.687 s |
| Main button layout and queued callback | 18.429 s | 22.103 s |

The emulator ran without hardware acceleration. Android System UI temporarily stopped responding during initial boot before installation. The measurements began after recovery. These figures do not predict physical device performance.

## Limits

No physical device tests, full-day run of this APK, payment transactions, live credential entry, root grants or boot partition changes were performed in this run. Treat this as a test build.
