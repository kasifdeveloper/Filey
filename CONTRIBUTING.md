# Contributing to Filey

Thank you for your interest in contributing to **Filey**!

## Core Principles
1. **Pure Java & Zero Gradle:** Keep the project free of Gradle, AndroidX bloat, and third-party analytics/ad SDKs.
2. **Offline-First & Private:** Never introduce trackers, telemetry, or unnecessary network calls.
3. **Material 3 Polish:** Follow Filey's rounded-card design, `AccentPalette` theming, and smooth zero-overshoot motion curves.

## Verification Before Opening a PR
Verify your changes compile cleanly with zero errors using `aapt2` and `javac -source 11 -target 11` (or `./build.sh`):
- Test both Light and Dark themes.
- Ensure no personal keys, debug APKs, or temporary files are committed.

## Reporting Bugs & Suggesting Features
- Use the [Bug Report](https://github.com/kasifdeveloper/Filey/issues/new?template=bug_report.md) template and include your Filey version + Android version (tap the version pill in **Settings -> About Filey** to copy it instantly).
- Use the [Feature Request](https://github.com/kasifdeveloper/Filey/issues/new?template=feature_request.md) template for new ideas.
