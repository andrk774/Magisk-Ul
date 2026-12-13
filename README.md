# Magisk Ul

An unofficial Android fork of [Magisk](https://github.com/topjohnwu/Magisk) with adjustable display settings, local file checks and clearer feedback when an operation stops unexpectedly.

**[Download Magisk-Ul.apk](download/Magisk-Ul.apk?raw=true)** · [SHA-256](download/SHA256SUMS) · [Public certificate](download/Magisk-Ul.pem) · [Test results](docs/testing.md) · [Build guide](docs/build.md)

> [!WARNING]
> The APK now uses a dedicated Magisk Ul signing key. Android rejected an in-place update from the earlier Android Debug build during testing. If Android reports a signature conflict, keep the installed app and its data. Back up your device before making any changes. Modifying a boot image can prevent Android from starting.

<img src="docs/images/magisk-ul-home.png" alt="Home screen of the APK signed with the Magisk Ul release key" width="270" align="right">

## What you can do

- **Check a download.** Compare SHA-256 values, inspect the package name and signing identity, and review a module ZIP before you confirm installation.
- **Manage modules.** Refresh versions and status, spot duplicate IDs and see compatibility warnings. Module updates use each module’s own URL. No central catalog is bundled.
- **Review permissions.** See the current decision, apps sharing the same UID and the last matching log entry when available.
- **Recover after an interruption.** See the last recorded step and the current slot status. The app never automatically repeats a device change.
- **Adjust the display.** Increase contrast, enlarge controls and text, reduce tab animations or select a black background. Optional Android backup covers five display preferences only.
- **View diagnostics.** Search logs and check local NFC and boot slot availability. A local NFC check cannot verify a payment or a bank’s acceptance of a device.

<br clear="right">

## Verify the APK

The SHA-256 fingerprint of the Magisk Ul signing certificate is

```text
da5d803d054ba60b0b5219e265f6f684efa23c94126af18805c63a076977a0c3
```

Save the APK, [public certificate](download/Magisk-Ul.pem) and [checksums](download/SHA256SUMS) in the same directory. On Linux with Android SDK Build Tools and OpenSSL, run the following commands.

```sh
sha256sum -c SHA256SUMS
apksigner verify --verbose --print-certs Magisk-Ul.apk
openssl x509 -in Magisk-Ul.pem -outform DER | sha256sum
```

Compare the SHA-256 digest of the APK signer with the DER certificate digest and a fingerprint you trust. A matching checksum alone cannot establish that a file is safe. See [what was tested](docs/testing.md).

## Updates

Magisk Ul has no public automatic update feed. The home screen labels releases from the original Magisk project as news. They are separate from updates to this fork. An optional custom HTTPS source must provide compatible packages. Android makes the final installation decision.

## Build from source

Use Git with recursive checkout to include all eight pinned dependencies. GitHub’s automatic ZIP omits submodule contents.

```sh
git clone --recurse-submodules https://github.com/andrk774/Magisk-Ul.git
cd Magisk-Ul
```

Follow the [toolchain setup](docs/build.md) before running the build. The included `stability.prop` sets the fork's display name.

```sh
./build.py ndk
./build.py -r -c stability.prop all
```

The release key is kept outside Git. Local builds use your own signing configuration, so they cannot replace this download in place without a compatible signer.

The two public test keys in [tools/keys](tools/keys) are upstream build inputs. They are separate from the Android signing keystore. Keep all personal signing material outside the checkout.

## Tests

From the repository root, run the translation checks and database migration tests.

```sh
scripts/env.py python3 scripts/check_translations.py --strict
scripts/env.py python3 scripts/test_translations.py
scripts/env.py python3 scripts/test_log_migration.py
```

After setting up the build environment and building the project, run the module list, policy display, display settings, and Room migration tests.

```sh
cd app
../scripts/env.py ./gradlew :apk:testDebugUnitTest
```

### Live network check

The ordinary test suite can run offline once its dependencies are available. To check public release metadata over HTTPS from the build machine, run this command inside the app directory.

```sh
UL_LIVE_NEWS=1 ../scripts/env.py ./gradlew :core:testDebugUnitTest --tests '*LiveNewsTest' --rerun-tasks
```

The opt-in test uses the project’s Retrofit interfaces, JSON converters and release selection code for Stable and Beta. It verifies the TLS handshake, HTTP status and parsed fields. It never installs an update. Android connectivity and the on-device UI require a separate device test.

To test boot control selection with local fixtures on Linux, run `scripts/env.py python3 scripts/boot_control_test.py` from the project root.

## Contributing

Report issues with this fork [in this repository](https://github.com/andrk774/Magisk-Ul/issues/new/choose). Include steps to reproduce, your Android release and the expected result. Remove personal data and identifiers from any excerpts.

## Credits and license

Based on [Magisk](https://github.com/topjohnwu/Magisk) by topjohnwu and contributors. This independent fork includes changes to the Android interface, diagnostics, file handling and reliability. It is not an official Magisk release.

See the [GNU General Public License](LICENSE) for distribution terms. Third-party components retain their respective licenses. This software comes without warranty.
