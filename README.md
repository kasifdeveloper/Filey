# Filey

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84.svg)]()
[![Architecture](https://img.shields.io/badge/Build-Pure%20Java%20%C2%B7%20Zero%20Gradle-orange.svg)]()
[![Privacy](https://img.shields.io/badge/Privacy-Zero%20Trackers%20%C2%B7%20No%20Ads-success.svg)]()

**Filey** is a fast, lightweight, privacy-first **Material 3** file manager for Android — built in **100% pure Java with zero Gradle and zero third-party SDK dependencies**.

## Highlights

- **Material 3 Expressive UI & Motion:** Adaptive dynamic accents, silky zero-overshoot transitions, spring-physics sheets, and authentic M3 Expressive loading indicators.
- **Smart Storage & Clean Dashboard:** Instantly spot junk caches, exact duplicates, large files, old screenshots, blurry photos, and unused apps.
- **Fast 2-Phase Apps Manager:** Instant Installed Apps loading with lazy icon caching, live package-removal sync, APK management, and batch uninstall.
- **Built-in Viewers & Media Players:**
  - Full-screen Image & **Live GIF** viewer (with smooth swipe & live grid GIF playback)
  - Cinema Video & Audio player with gesture controls
  - Book-style PDF reader & Archive (ZIP) browser
- **Encrypted Safe Folder:** Keep private photos, videos, and documents securely locked on-device.
- **Built-in GitHub Releases Updater:** Zero-server in-app updater with 24h smart cooldown, Stable/Beta channels, SHA-256 verification, 1-tap install, and full **Obtainium** compatibility.
- **Privacy-First:** Core file management is 100% offline with zero ads, zero analytics, and zero telemetry.

## Building from Source (Zero-Gradle)

Filey compiles directly with the standard Android SDK command-line tools (`aapt2`, `javac`, `d8`, `zipalign`, `apksigner`):

```bash
chmod +x build.sh
./build.sh
```

**Requirements:**
- JDK 11+ (`javac -source 11 -target 11`)
- Android SDK Build-Tools (API 34+) and `android.jar`

### Signing with your own key

The repository does **not** ship any signing key. Generate your own before building:

```bash
keytool -genkeypair -v -keystore keystore/signing.keystore -alias filey \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass android -keypass android -dname "CN=Filey, O=Filey"
```

`build.sh` reads these env vars (defaults in brackets):

| Variable | Meaning |
| :--- | :--- |
| `ANDROID_SDK_ROOT` / `ANDROID_HOME` | Android SDK path |
| `BUILD_TOOLS` | build-tools folder [`$SDK/build-tools/34.0.0`] |
| `ANDROID_JAR` | `android.jar` [`$SDK/platforms/android-34/android.jar`] |
| `D8_JAR` | R8/D8 jar (from `r8` release) [`~/r8.jar`] |
| `KEYSTORE` | keystore path [`keystore/signing.keystore`] |
| `KEY_ALIAS` / `KS_PASS` / `KEY_PASS` | key alias and passwords [`filey` / `android`] |
| `VERSION_CODE` / `VERSION_NAME` | app version [1 / 1] |
| `OUT` | output APK path [`Filey-1.0.apk`] |

The manifest already carries `versionCode` / `versionName`; keep them in sync with the two version env vars.

## Permissions Transparency

| Permission | Purpose |
| :--- | :--- |
| `MANAGE_EXTERNAL_STORAGE` | Browse, organize, copy, move, compress, and clean files across device storage. |
| `PACKAGE_USAGE_STATS` *(optional)* | Calculate accurate per-app storage sizes and detect unused apps. |
| `QUERY_ALL_PACKAGES` | List installed apps in the Apps manager and Unused Apps cleaner. |
| `POST_NOTIFICATIONS` *(optional)* | Show progress notifications for long file operations. |
| `INTERNET` & `ACCESS_NETWORK_STATE` *(optional)* | Check GitHub Releases for app updates (opt-out available in Settings → About). |
| `REQUEST_INSTALL_PACKAGES` *(optional)* | Install local APK files and confirmed in-app Filey updates. |

All permissions are used **strictly on-device**. See [PRIVACY.md](PRIVACY.md) for details.

## Contributing

Contributions, bug reports, and feature ideas are welcome! Please read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.

- **Bug Reports & Feature Requests:** [GitHub Issues](https://github.com/kasifdeveloper/Filey/issues)
- **Changelog:** [CHANGELOG.md](CHANGELOG.md)
- **Security Policy:** [SECURITY.md](SECURITY.md)

## Credits

- **Icons:** Lucide Icons (ISC License) & Material Symbols (Apache 2.0)
- **Typography:** Exo 2 (SIL Open Font License 1.1)

## Developer & Contact

Created and maintained by **Kasif** ([@kasifdeveloper](https://github.com/kasifdeveloper)).
- **Email:** kasifdeveloper@gmail.com
- **Repository:** https://github.com/kasifdeveloper/Filey

## License

Filey is free software licensed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)**. See [LICENSE](LICENSE) for details.
