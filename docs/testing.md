# Magisk Ul signing and update checks

The [published APK](../download/Magisk-Ul.apk?raw=true) uses a dedicated RSA-4096 signing key. The [public X.509 certificate](../download/Magisk-Ul.pem) is valid until 6 January 2068 UTC. Only the public certificate is distributed. It can be used to check the signer and cannot sign a new APK.

| Identifier | SHA-256 |
| --- | --- |
| APK file | `ea7114069d975ecd5c3522a976bb09bb1baa0d1d09d28c7c19ec59ccc2ed442c` |
| Signing certificate, DER encoding | `da5d803d054ba60b0b5219e265f6f684efa23c94126af18805c63a076977a0c3` |

The digest of the PEM text file in [SHA256SUMS](../download/SHA256SUMS) differs from the fingerprint of the certificate encoded as DER.

## Android update test

Tested on a disposable Android 9 x86 SDK emulator. Android System UI became unresponsive during the initial emulator boot, before testing the app. The launcher recovered. The package name, SDK requirements, requested permissions and public build's internal version code are unchanged.

| Scenario | Observed result |
| --- | --- |
| Install over the previous Android Debug APK | Android rejected the new signer with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. The previous APK, UID and installation timestamps were unchanged. |
| Upgrade a local build signed with the new key | Android accepted the higher package code. The UID and first installation time stayed the same. The APK bytes and last update time changed. |
| Start after updating | The home screen opened. The installed APK matched the published file by SHA-256. No app crash or ANR was recorded during this check. |

The test used a local, non-minified build from the same source with a lower package code. It was not published. The test installation used to check the incompatible signer was removed from the disposable emulator before this separate scenario. This check does not establish a migration path from the old test signer, certify every setting or cover updates on every Android release.

## Package verification

- Android SDK Build Tools verified APK Signature Scheme v2 with one signer. The package is non-debuggable.
- The Rust and C++ release components were built from the published source for ARM, ARM64, x86 and x86-64. The full public certificate in each native core matched the APK signer.
- The APK contained 28 native files across four architectures. The package passed ZIP integrity checks. The 14 64-bit files passed static alignment checks for 16 KiB pages.
- The earlier [application and network test results](https://github.com/andrk774/Magisk-Ul/blob/d285d5ee59f0a64d3983b5a44732a7ce916ed28f/docs/testing.md) refer to the previous APK. They are separate from this signing test.

No physical phone, root access, boot partition changes, banking operations or 24-hour run were part of this update test.
